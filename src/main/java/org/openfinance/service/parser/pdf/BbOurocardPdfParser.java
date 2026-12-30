package org.openfinance.service.parser.pdf;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.openfinance.dto.ImportParseResult;
import org.openfinance.dto.ImportedTransaction;
import org.openfinance.service.parser.ImportParseContext;
import org.springframework.stereotype.Component;

/**
 * Parser for Banco do Brasil Ourocard (Platinum Visa and compatible layouts) PDF statements.
 *
 * <p>Conventions applied:
 *
 * <ul>
 *   <li>Statement amounts are inverted to Open-Finance conventions: purchases ({@code R$ 150,00})
 *       become negative expenses ({@code -150.00}), while credits, refunds, and previous-bill
 *       payments ({@code R$ -27,89}, {@code R$ -1.000,00}) become positive credits ({@code 27.89},
 *       {@code 1000.00}).
 *   <li>Primary and additional cards are consolidated under the same credit-card account and
 *       identified via {@code cartao-XXXX} tags and memo annotations.
 *   <li>Installment purchases ({@code PARC XX/YY}) retain the statement line date ({@code dd/MM})
 *       with year inferred from the statement reference month/year, and receive {@code parcelado}
 *       tags plus memo metadata.
 *   <li>Deterministic SHA-256 reference IDs ({@code BBPDF:...}) enable reliable duplicate detection
 *       while preserving legitimate identical purchases in the same statement via an occurrence
 *       counter.
 * </ul>
 */
@Component
@Slf4j
public class BbOurocardPdfParser implements PdfStatementParser {

    public static final String PROVIDER_ID = "bb-ourocard";
    private static final String INSTITUTION_NAME = "Banco do Brasil";
    private static final String SUGGESTED_ACCOUNT = "Ourocard Platinum Visa";
    private static final String CURRENCY_BRL = "BRL";

    private static final Pattern CARD_HEADER_PATTERN =
            Pattern.compile(
                    "^(.+?)\\s*\\(\\s*Cart[aã]o\\s+(\\d{4})\\s*\\)\\s*$", Pattern.CASE_INSENSITIVE);

    private static final Pattern TRANSACTION_LINE_PATTERN =
            Pattern.compile(
                    "^(\\d{2}/\\d{2})\\s+(.+?)\\s+(BR|[A-Z]{2})\\s+(?:(-?)\\s*R\\$\\s*(-?)\\s*([\\d.]+,\\d{2}))\\s*$");

    private static final Pattern SUBTOTAL_PATTERN =
            Pattern.compile(
                    "^Subtotal\\b.*?(?:(-?)\\s*R\\$\\s*(-?)\\s*([\\d.]+,\\d{2}))\\s*$",
                    Pattern.CASE_INSENSITIVE);

    private static final Pattern TOTAL_FATURA_PATTERN =
            Pattern.compile(
                    "^Total\\s+da\\s+Fatura\\b.*?(?:(-?)\\s*R\\$\\s*(-?)\\s*([\\d.]+,\\d{2}))\\s*$",
                    Pattern.CASE_INSENSITIVE);

    private static final Pattern FULL_DATE_PATTERN =
            Pattern.compile("\\b(\\d{2})/(\\d{2})/(20\\d{2})\\b");

    private static final Pattern STATEMENT_REF_DATE_PATTERN =
            Pattern.compile(
                    "(?:Vencimento|Fechamento|Data\\s+de\\s+vencimento|Data\\s+de\\s+fechamento)\\s*:?\\s*(\\d{2})/(\\d{2})/(20\\d{2})",
                    Pattern.CASE_INSENSITIVE);

    private static final Pattern MONTH_NAME_YEAR_PATTERN =
            Pattern.compile(
                    "\\b(janeiro|fevereiro|marco|abril|maio|junho|julho|agosto|setembro|outubro|novembro|dezembro)\\s*(?:/|de)?\\s*(20\\d{2})\\b",
                    Pattern.CASE_INSENSITIVE);

    private static final Pattern INSTALLMENT_PATTERN =
            Pattern.compile(
                    "\\bPARC\\s+(\\d{1,2})\\s*/\\s*(\\d{1,2})\\b", Pattern.CASE_INSENSITIVE);

    private static final Map<String, Integer> PT_MONTHS =
            Map.ofEntries(
                    Map.entry("janeiro", 1),
                    Map.entry("fevereiro", 2),
                    Map.entry("marco", 3),
                    Map.entry("abril", 4),
                    Map.entry("maio", 5),
                    Map.entry("junho", 6),
                    Map.entry("julho", 7),
                    Map.entry("agosto", 8),
                    Map.entry("setembro", 9),
                    Map.entry("outubro", 10),
                    Map.entry("novembro", 11),
                    Map.entry("dezembro", 12));

    /**
     * Normalized BB statement section headers -> Open-Finance standard category (null =
     * generic/unmapped).
     */
    private static final Map<String, String> SECTION_TO_CATEGORY = new HashMap<>();

    static {
        SECTION_TO_CATEGORY.put("lazer", "Entertainment");
        SECTION_TO_CATEGORY.put("restaurantes", "Restaurants");
        SECTION_TO_CATEGORY.put("saude", "Healthcare");
        SECTION_TO_CATEGORY.put("supermercados", "Groceries");
        SECTION_TO_CATEGORY.put("vestuario", "Shopping");
        SECTION_TO_CATEGORY.put("viagens", "Travel");
        SECTION_TO_CATEGORY.put("servicos", null);
        SECTION_TO_CATEGORY.put("outros lancamentos", null);
        SECTION_TO_CATEGORY.put("compras parceladas", null);
        SECTION_TO_CATEGORY.put("pagamentos/creditos", null);
        SECTION_TO_CATEGORY.put("pagamentos / creditos", null);
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public boolean supports(PdfDocumentText document) {
        if (document == null || !document.hasText()) {
            return false;
        }
        String normalized = normalize(document.fullText());
        boolean hasBrand =
                normalized.contains("ourocard")
                        || normalized.contains("banco do brasil")
                        || normalized.contains("lancamentos nesta fatura");
        boolean hasCardSection =
                CARD_HEADER_PATTERN.matcher(document.fullText()).find()
                        || normalized.contains("(cartao ");
        boolean hasTransactionLine =
                document.pages().stream()
                        .flatMap(page -> page.lines())
                        .map(String::trim)
                        .anyMatch(line -> TRANSACTION_LINE_PATTERN.matcher(line).matches());
        return (hasBrand && (hasCardSection || hasTransactionLine))
                || (hasCardSection && hasTransactionLine);
    }

    @Override
    public ImportParseResult parse(PdfDocumentText document, ImportParseContext context) {
        YearMonth referenceMonth = detectReferenceMonth(document);
        List<ImportedTransaction> transactions = new ArrayList<>();
        Map<String, Integer> occurrenceCounter = new HashMap<>();

        String currentCardLastFour = null;
        String currentCardHolder = null;
        String currentSection = null;
        boolean inTransactionsArea = false;
        boolean reachedStatementEnd = false;
        BigDecimal totalFatura = null;

        List<ImportedTransaction> currentCardRows = new ArrayList<>();
        BigDecimal currentCardAllSum = BigDecimal.ZERO;
        BigDecimal currentCardPurchaseSum = BigDecimal.ZERO;

        int globalLineNumber = 0;

        for (int pageIndex = 0;
                pageIndex < document.pages().size() && !reachedStatementEnd;
                pageIndex++) {
            String pageText = document.pages().get(pageIndex);
            if (pageText == null || pageText.isBlank()) {
                continue;
            }
            if (inTransactionsArea && isPromotionalPage(pageText)) {
                break;
            }

            for (String rawLine : pageText.split("\\R")) {
                globalLineNumber++;
                String line = rawLine.trim().replaceAll("\\s{2,}", " ");
                if (line.isEmpty()) {
                    continue;
                }

                String normalizedLine = normalize(line);

                if (normalizedLine.contains("lancamentos nesta fatura")) {
                    inTransactionsArea = true;
                    continue;
                }

                Matcher cardMatcher = CARD_HEADER_PATTERN.matcher(line);
                if (cardMatcher.matches()) {
                    inTransactionsArea = true;
                    currentCardHolder = cardMatcher.group(1).trim();
                    currentCardLastFour = cardMatcher.group(2).trim();
                    currentSection = null;
                    currentCardRows = new ArrayList<>();
                    currentCardAllSum = BigDecimal.ZERO;
                    currentCardPurchaseSum = BigDecimal.ZERO;
                    continue;
                }

                if (!inTransactionsArea) {
                    continue;
                }

                Matcher totalMatcher = TOTAL_FATURA_PATTERN.matcher(line);
                if (totalMatcher.matches()) {
                    totalFatura =
                            parseSignedBrl(
                                    totalMatcher.group(1),
                                    totalMatcher.group(2),
                                    totalMatcher.group(3));
                    reachedStatementEnd = true;
                    break;
                }

                if (isPromotionalMarker(normalizedLine)) {
                    reachedStatementEnd = true;
                    break;
                }

                if (isControlOrHeaderLine(normalizedLine)) {
                    continue;
                }

                Matcher subtotalMatcher = SUBTOTAL_PATTERN.matcher(line);
                if (subtotalMatcher.matches()) {
                    BigDecimal declaredSubtotal =
                            parseSignedBrl(
                                    subtotalMatcher.group(1),
                                    subtotalMatcher.group(2),
                                    subtotalMatcher.group(3));
                    validateCardSubtotal(
                            currentCardLastFour,
                            declaredSubtotal,
                            currentCardAllSum,
                            currentCardPurchaseSum,
                            currentCardRows);
                    continue;
                }

                if (SECTION_TO_CATEGORY.containsKey(normalizedLine)) {
                    currentSection = normalizedLine;
                    continue;
                }

                Matcher txMatcher = TRANSACTION_LINE_PATTERN.matcher(line);
                if (txMatcher.matches()) {
                    String dayMonth = txMatcher.group(1);
                    String rawDescription = txMatcher.group(2).trim();
                    String countryCode = txMatcher.group(3).trim().toUpperCase(Locale.ROOT);
                    BigDecimal statementAmount =
                            parseSignedBrl(
                                    txMatcher.group(4), txMatcher.group(5), txMatcher.group(6));

                    // Invert sign: BB purchase (+150.00) -> Open-Finance expense (-150.00);
                    // BB refund/payment (-27.89 / -1000.00) -> Open-Finance credit (+27.89 /
                    // +1000.00).
                    BigDecimal signedAmount = statementAmount.negate();
                    LocalDate txDate = resolveDate(dayMonth, referenceMonth);

                    boolean isPaymentLine =
                            isPaymentOrCreditLine(currentSection, rawDescription, statementAmount);
                    currentCardAllSum = currentCardAllSum.add(statementAmount);
                    if (!isPaymentLine) {
                        currentCardPurchaseSum = currentCardPurchaseSum.add(statementAmount);
                    }

                    List<String> tags = new ArrayList<>();
                    List<String> memoParts = new ArrayList<>();

                    if (currentCardLastFour != null) {
                        tags.add("cartao-" + currentCardLastFour);
                        memoParts.add(
                                currentCardHolder != null && !currentCardHolder.isBlank()
                                        ? "Cartão "
                                                + currentCardLastFour
                                                + " ("
                                                + currentCardHolder
                                                + ")"
                                        : "Cartão " + currentCardLastFour);
                    }

                    Integer currentParcel = null;
                    Integer totalParcels = null;
                    Matcher installmentMatcher = INSTALLMENT_PATTERN.matcher(rawDescription);
                    if (installmentMatcher.find()) {
                        currentParcel = Integer.parseInt(installmentMatcher.group(1));
                        totalParcels = Integer.parseInt(installmentMatcher.group(2));
                        tags.add("parcelado");
                        memoParts.add("Parcela " + currentParcel + "/" + totalParcels);
                    }

                    if (!"BR".equals(countryCode)) {
                        tags.add("internacional");
                        memoParts.add("País: " + countryCode);
                    }

                    if (currentSection != null) {
                        memoParts.add("Fatura BB: " + formatSectionDisplay(currentSection));
                    }

                    String mappedCategory =
                            currentSection != null ? SECTION_TO_CATEGORY.get(currentSection) : null;
                    String referenceNumber =
                            buildReferenceHash(
                                    referenceMonth,
                                    txDate,
                                    rawDescription,
                                    signedAmount,
                                    currentCardLastFour,
                                    occurrenceCounter);

                    ImportedTransaction tx =
                            ImportedTransaction.builder()
                                    .transactionDate(txDate)
                                    .payee(rawDescription)
                                    .originalPayee(rawDescription)
                                    .description(rawDescription)
                                    .amount(signedAmount)
                                    .currency(CURRENCY_BRL)
                                    .category(mappedCategory)
                                    .memo(String.join(" · ", memoParts))
                                    .tags(tags)
                                    .referenceNumber(referenceNumber)
                                    .authoritativeReference(true)
                                    .accountName(SUGGESTED_ACCOUNT)
                                    .qifAccountType("CCard")
                                    .institutionName(INSTITUTION_NAME)
                                    .paymentMethod("CREDIT_CARD")
                                    .statementReferenceMonth(
                                            referenceMonth != null
                                                    ? referenceMonth.toString()
                                                    : null)
                                    .installmentNumber(currentParcel)
                                    .installmentTotal(totalParcels)
                                    .lineNumber(globalLineNumber)
                                    .rawData(line)
                                    .sourceFileName(document.fileName())
                                    .build();

                    transactions.add(tx);
                    currentCardRows.add(tx);
                }
            }
        }

        LocalDate dueDate = detectDueDate(document);
        ImportParseResult.StatementMetadata statementMetadata =
                ImportParseResult.StatementMetadata.builder()
                        .referenceMonth(referenceMonth != null ? referenceMonth.toString() : null)
                        .dueDate(dueDate)
                        .declaredTotal(totalFatura != null ? totalFatura.abs() : null)
                        .openStatement(Boolean.FALSE)
                        .build();

        return ImportParseResult.builder()
                .transactions(transactions)
                .currency(CURRENCY_BRL)
                .ledgerBalance(totalFatura != null ? totalFatura.negate() : null)
                .statementMetadata(statementMetadata)
                .build();
    }

    private LocalDate detectDueDate(PdfDocumentText document) {
        if (document == null || document.fullText() == null) {
            return null;
        }
        Matcher refMatcher = STATEMENT_REF_DATE_PATTERN.matcher(document.fullText());
        while (refMatcher.find()) {
            String matched = refMatcher.group(0).toLowerCase(Locale.ROOT);
            if (matched.contains("vencimento")) {
                int day = Integer.parseInt(refMatcher.group(1));
                int month = Integer.parseInt(refMatcher.group(2));
                int year = Integer.parseInt(refMatcher.group(3));
                try {
                    return LocalDate.of(year, month, day);
                } catch (Exception ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private void validateCardSubtotal(
            String cardLastFour,
            BigDecimal declaredSubtotal,
            BigDecimal allSum,
            BigDecimal purchaseSum,
            List<ImportedTransaction> cardRows) {
        if (declaredSubtotal == null || cardRows.isEmpty()) {
            return;
        }
        boolean matchesAll = allSum.compareTo(declaredSubtotal) == 0;
        boolean matchesPurchases = purchaseSum.compareTo(declaredSubtotal) == 0;
        if (!matchesAll && !matchesPurchases) {
            String cardLabel = cardLastFour != null ? cardLastFour : "desconhecido";
            log.warn(
                    "BB Ourocard subtotal mismatch for card {}: declared={}, extractedAll={}, extractedPurchases={}",
                    cardLabel,
                    declaredSubtotal,
                    allSum,
                    purchaseSum);
            cardRows.getFirst()
                    .addValidationError(
                            String.format(
                                    Locale.ROOT,
                                    "STATEMENT_RECONCILIATION: Card %s subtotal mismatch (statement %s vs parsed %s)",
                                    cardLabel,
                                    declaredSubtotal.toPlainString(),
                                    purchaseSum.toPlainString()));
        }
    }

    private boolean isPaymentOrCreditLine(
            String currentSection, String rawDescription, BigDecimal statementAmount) {
        if ("pagamentos/creditos".equals(currentSection)
                || "pagamentos / creditos".equals(currentSection)) {
            return true;
        }
        String norm = normalize(rawDescription);
        return statementAmount.signum() < 0
                && (norm.startsWith("pgto")
                        || norm.contains("pagamento")
                        || norm.contains("debito conta"));
    }

    private YearMonth detectReferenceMonth(PdfDocumentText document) {
        int pagesToScan = Math.min(2, document.pages().size());
        for (int i = 0; i < pagesToScan; i++) {
            String page = document.pages().get(i);
            if (page == null) continue;
            Matcher labeled = STATEMENT_REF_DATE_PATTERN.matcher(page);
            if (labeled.find()) {
                return YearMonth.of(
                        Integer.parseInt(labeled.group(3)), Integer.parseInt(labeled.group(2)));
            }
            Matcher monthName = MONTH_NAME_YEAR_PATTERN.matcher(normalize(page));
            if (monthName.find()) {
                Integer month = PT_MONTHS.get(monthName.group(1).toLowerCase(Locale.ROOT));
                if (month != null) {
                    return YearMonth.of(Integer.parseInt(monthName.group(2)), month);
                }
            }
            Matcher anyDate = FULL_DATE_PATTERN.matcher(page);
            if (anyDate.find()) {
                return YearMonth.of(
                        Integer.parseInt(anyDate.group(3)), Integer.parseInt(anyDate.group(2)));
            }
        }
        return YearMonth.now();
    }

    private LocalDate resolveDate(String dayMonth, YearMonth referenceMonth) {
        String[] parts = dayMonth.split("/");
        int day = Integer.parseInt(parts[0]);
        int month = Integer.parseInt(parts[1]);
        int year = referenceMonth.getYear();
        if (month > referenceMonth.getMonthValue()) {
            year -= 1;
        }
        int maxDay = YearMonth.of(year, month).lengthOfMonth();
        return LocalDate.of(year, month, Math.min(day, maxDay));
    }

    private BigDecimal parseSignedBrl(String signBefore, String signAfter, String numericPart) {
        boolean negative =
                (signBefore != null && signBefore.contains("-"))
                        || (signAfter != null && signAfter.contains("-"));
        String normalized = numericPart.replace(".", "").replace(",", ".").trim();
        BigDecimal value = new BigDecimal(normalized);
        return negative ? value.negate() : value;
    }

    private String buildReferenceHash(
            YearMonth referenceMonth,
            LocalDate date,
            String description,
            BigDecimal signedAmount,
            String cardLastFour,
            Map<String, Integer> occurrenceCounter) {
        String baseKey =
                referenceMonth
                        + "|"
                        + date
                        + "|"
                        + normalize(description)
                        + "|"
                        + signedAmount.stripTrailingZeros().toPlainString()
                        + "|"
                        + (cardLastFour == null ? "" : cardLastFour);
        int occurrence = occurrenceCounter.merge(baseKey, 1, Integer::sum);
        String payload = baseKey + "|" + occurrence;
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(payload.getBytes(StandardCharsets.UTF_8));
            return "BBPDF:" + HexFormat.of().formatHex(digest, 0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private boolean isPromotionalPage(String pageText) {
        String norm = normalize(pageText);
        if (CARD_HEADER_PATTERN.matcher(pageText).find()) {
            return false;
        }
        boolean hasAnyTx =
                pageText.lines()
                        .map(String::trim)
                        .anyMatch(l -> TRANSACTION_LINE_PATTERN.matcher(l).matches());
        if (hasAnyTx) {
            return false;
        }
        return norm.contains("canais de atendimento")
                || norm.contains("beneficios ourocard")
                || norm.contains("central de relacionamento")
                || norm.contains("ouvidoria bb");
    }

    private boolean isPromotionalMarker(String normalizedLine) {
        return normalizedLine.startsWith("beneficios ourocard")
                || normalizedLine.startsWith("canais de atendimento")
                || normalizedLine.startsWith("ouvidoria bb");
    }

    private boolean isControlOrHeaderLine(String normalizedLine) {
        return normalizedLine.startsWith("saldo fatura anterior")
                || (normalizedLine.startsWith("data ")
                        && normalizedLine.contains("descricao")
                        && normalizedLine.contains("valor"))
                || normalizedLine.startsWith("pagina ");
    }

    private String formatSectionDisplay(String normalizedSection) {
        return switch (normalizedSection) {
            case "lazer" -> "Lazer";
            case "restaurantes" -> "Restaurantes";
            case "saude" -> "Saúde";
            case "servicos" -> "Serviços";
            case "supermercados" -> "Supermercados";
            case "vestuario" -> "Vestuário";
            case "viagens" -> "Viagens";
            case "outros lancamentos" -> "Outros lançamentos";
            case "compras parceladas" -> "Compras parceladas";
            case "pagamentos/creditos", "pagamentos / creditos" -> "Pagamentos/Créditos";
            default -> normalizedSection;
        };
    }

    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .trim();
    }
}
