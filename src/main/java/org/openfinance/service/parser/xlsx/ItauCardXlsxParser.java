package org.openfinance.service.parser.xlsx;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.openfinance.dto.ImportParseResult;
import org.openfinance.dto.ImportedTransaction;
import org.openfinance.service.parser.ImportParseContext;
import org.springframework.stereotype.Component;

/**
 * Parser for Itaú credit card statement spreadsheets (.xlsx), supporting both open ("Fatura
 * Aberta") and closed ("Fatura Fechada") exports.
 */
@Component
@Slf4j
public class ItauCardXlsxParser implements XlsxStatementParser {

    public static final String PROVIDER_ID = "itau-card-xlsx";
    private static final String INSTITUTION_NAME = "Itaú";
    private static final String DEFAULT_ACCOUNT_NAME = "Cartão Itaú";
    private static final String CURRENCY_BRL = "BRL";
    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final Pattern STATEMENT_TITLE_PATTERN =
            Pattern.compile(
                    "fatura\\s+(aberta|fechada)\\s*-\\s*([a-z]+)\\s*/\\s*(\\d{4})",
                    Pattern.CASE_INSENSITIVE);

    private static final Pattern CARD_FINAL_PATTERN =
            Pattern.compile("final\\s+(\\d{4})", Pattern.CASE_INSENSITIVE);

    private static final Pattern INSTALLMENT_DE_PATTERN =
            Pattern.compile("parcela\\s+(\\d{1,2})\\s+de\\s+(\\d{1,2})", Pattern.CASE_INSENSITIVE);

    private static final Pattern INSTALLMENT_SLASH_PATTERN =
            Pattern.compile("(\\d{1,2})\\s*/\\s*(\\d{1,2})");

    private static final Pattern DIGITS_4_PATTERN = Pattern.compile("(\\d{4})\\s*$");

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

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public boolean supports(Workbook workbook, String fileName) {
        if (workbook == null || workbook.getNumberOfSheets() == 0) {
            return false;
        }
        Sheet sheet = workbook.getSheetAt(0);
        DataFormatter formatter = new DataFormatter(Locale.US);
        boolean hasFaturaHeader = false;
        boolean hasColumns = false;
        int maxRow = Math.min(sheet.getLastRowNum(), 25);
        for (int r = 0; r <= maxRow; r++) {
            Row row = sheet.getRow(r);
            if (row == null) continue;
            boolean rowHasData = false;
            boolean rowHasLancamento = false;
            boolean rowHasValor = false;
            for (Cell cell : row) {
                String text = normalize(formatter.formatCellValue(cell));
                if (text.contains("fatura aberta") || text.contains("fatura fechada")) {
                    hasFaturaHeader = true;
                }
                if (text.equals("data")) rowHasData = true;
                if (text.equals("lancamento")) rowHasLancamento = true;
                if (text.equals("valor")) rowHasValor = true;
            }
            if (rowHasData && rowHasLancamento && rowHasValor) {
                hasColumns = true;
            }
        }
        return hasColumns
                && (hasFaturaHeader
                        || normalize(sheet.getSheetName()).startsWith("fatura")
                        || normalize(fileName).contains("fatura"));
    }

    @Override
    public ImportParseResult parse(
            Workbook workbook, String fileName, ImportParseContext context) {
        Sheet sheet = workbook.getSheetAt(0);
        DataFormatter formatter = new DataFormatter(Locale.US);

        Boolean openStatement = null;
        YearMonth referenceMonth = null;
        String cardName = DEFAULT_ACCOUNT_NAME;
        String primaryCardLastFour = null;
        BigDecimal declaredTotal = null;
        LocalDate dueDate = null;

        int headerRowIdx = -1;
        Map<String, Integer> colIdx = new HashMap<>();

        int lastRow = sheet.getLastRowNum();
        for (int r = 0; r <= Math.min(lastRow, 25); r++) {
            Row row = sheet.getRow(r);
            if (row == null) continue;

            Map<String, Integer> candidateCols = new HashMap<>();
            for (Cell cell : row) {
                String raw = formatter.formatCellValue(cell).trim();
                String norm = normalize(raw);
                if (norm.isEmpty()) continue;

                Matcher titleMatcher = STATEMENT_TITLE_PATTERN.matcher(norm);
                if (titleMatcher.find()) {
                    openStatement = "aberta".equalsIgnoreCase(titleMatcher.group(1));
                    Integer month = PT_MONTHS.get(titleMatcher.group(2));
                    int year = Integer.parseInt(titleMatcher.group(3));
                    if (month != null) {
                        referenceMonth = YearMonth.of(year, month);
                    }
                }

                Matcher finalMatcher = CARD_FINAL_PATTERN.matcher(raw);
                if (finalMatcher.find()) {
                    cardName = raw;
                    primaryCardLastFour = finalMatcher.group(1);
                    // Extract total and due date from the same row
                    for (Cell sibling : row) {
                        if (sibling.getColumnIndex() <= cell.getColumnIndex()) continue;
                        LocalDate maybeDate = readLocalDate(sibling, formatter);
                        if (maybeDate != null) {
                            dueDate = maybeDate;
                        } else {
                            BigDecimal maybeAmount = readAmount(sibling, formatter);
                            if (maybeAmount != null && declaredTotal == null) {
                                declaredTotal = maybeAmount;
                            }
                        }
                    }
                }

                if (norm.equals("data")) candidateCols.put("data", cell.getColumnIndex());
                if (norm.equals("lancamento"))
                    candidateCols.put("lancamento", cell.getColumnIndex());
                if (norm.equals("parcelamento"))
                    candidateCols.put("parcelamento", cell.getColumnIndex());
                if (norm.equals("valor")) candidateCols.put("valor", cell.getColumnIndex());
                if (norm.equals("titularidade"))
                    candidateCols.put("titularidade", cell.getColumnIndex());
                if (norm.equals("nome")) candidateCols.put("nome", cell.getColumnIndex());
                if (norm.equals("tipo do cartao"))
                    candidateCols.put("tipo", cell.getColumnIndex());
                if (norm.equals("numero do cartao"))
                    candidateCols.put("numero", cell.getColumnIndex());
            }

            if (candidateCols.containsKey("data")
                    && candidateCols.containsKey("lancamento")
                    && candidateCols.containsKey("valor")) {
                headerRowIdx = r;
                colIdx = candidateCols;
                break;
            }
        }

        if (headerRowIdx < 0) {
            throw new IllegalArgumentException(
                    "Could not find Itaú statement transaction table header in " + fileName);
        }

        if (referenceMonth == null && dueDate != null) {
            referenceMonth = YearMonth.from(dueDate);
        }

        List<ImportedTransaction> transactions = new ArrayList<>();
        Map<String, Integer> occurrenceCounter = new HashMap<>();
        BigDecimal subtotalFromSheet = null;
        BigDecimal sumAll = BigDecimal.ZERO;
        BigDecimal sumPurchases = BigDecimal.ZERO;

        int dataCol = colIdx.get("data");
        int descCol = colIdx.get("lancamento");
        int parcelCol = colIdx.getOrDefault("parcelamento", -1);
        int valorCol = colIdx.get("valor");
        int titularCol = colIdx.getOrDefault("titularidade", -1);
        int nomeCol = colIdx.getOrDefault("nome", -1);
        int tipoCol = colIdx.getOrDefault("tipo", -1);
        int numCol = colIdx.getOrDefault("numero", -1);

        for (int r = headerRowIdx + 1; r <= lastRow; r++) {
            Row row = sheet.getRow(r);
            if (row == null) continue;

            if (rowContainsMarker(row, formatter, "importante saber")) {
                break;
            }
            if (rowContainsMarker(row, formatter, "subtotal")) {
                BigDecimal sub = readAmount(row.getCell(valorCol), formatter);
                if (sub != null) {
                    subtotalFromSheet = sub;
                }
                continue;
            }

            LocalDate txDate = readLocalDate(row.getCell(dataCol), formatter);
            String description = readText(row.getCell(descCol), formatter);
            BigDecimal statementAmount = readAmount(row.getCell(valorCol), formatter);

            if (txDate == null || description.isBlank() || statementAmount == null) {
                continue;
            }

            BigDecimal signedAmount = statementAmount.negate();
            boolean isPaymentLine = isPaymentLine(description, statementAmount);
            sumAll = sumAll.add(statementAmount);
            if (!isPaymentLine) {
                sumPurchases = sumPurchases.add(statementAmount);
            }

            String parcelText = parcelCol >= 0 ? readText(row.getCell(parcelCol), formatter) : "";
            Integer installmentNumber = null;
            Integer installmentTotal = null;
            List<String> tags = new ArrayList<>();
            List<String> memoParts = new ArrayList<>();

            int[] parsedInstallment = parseInstallment(parcelText);
            if (parsedInstallment != null) {
                installmentNumber = parsedInstallment[0];
                installmentTotal = parsedInstallment[1];
                tags.add("parcelado");
                memoParts.add("Parcela " + installmentNumber + "/" + installmentTotal);
            }

            String cardNumText = numCol >= 0 ? readText(row.getCell(numCol), formatter) : "";
            String cardLastFour = extractLastFour(cardNumText);
            if (cardLastFour == null) {
                cardLastFour = primaryCardLastFour;
            }
            String holderName = nomeCol >= 0 ? readText(row.getCell(nomeCol), formatter) : "";
            String cardType = tipoCol >= 0 ? readText(row.getCell(tipoCol), formatter) : "";
            String ownership = titularCol >= 0 ? readText(row.getCell(titularCol), formatter) : "";

            if (cardLastFour != null) {
                tags.add("cartao-" + cardLastFour);
                StringBuilder cardInfo = new StringBuilder("Cartão ").append(cardLastFour);
                if (!cardType.isBlank()) {
                    cardInfo.append(" (").append(cardType).append(")");
                }
                memoParts.add(cardInfo.toString());
            }
            if (!ownership.isBlank() && !holderName.isBlank()) {
                memoParts.add(ownership + ": " + holderName);
            } else if (!holderName.isBlank()) {
                memoParts.add(holderName);
            }

            String refMonthStr = referenceMonth != null ? referenceMonth.toString() : null;
            String referenceNumber =
                    buildReferenceHash(
                            refMonthStr,
                            txDate,
                            description,
                            signedAmount,
                            cardLastFour,
                            installmentNumber,
                            installmentTotal,
                            occurrenceCounter);

            ImportedTransaction tx =
                    ImportedTransaction.builder()
                            .transactionDate(txDate)
                            .payee(description)
                            .originalPayee(description)
                            .description(description)
                            .amount(signedAmount)
                            .currency(CURRENCY_BRL)
                            .memo(String.join(" · ", memoParts))
                            .tags(tags)
                            .referenceNumber(referenceNumber)
                            .authoritativeReference(true)
                            .accountName(cardName)
                            .accountNumber(primaryCardLastFour)
                            .qifAccountType("CCard")
                            .institutionName(INSTITUTION_NAME)
                            .paymentMethod("CREDIT_CARD")
                            .statementReferenceMonth(refMonthStr)
                            .installmentNumber(installmentNumber)
                            .installmentTotal(installmentTotal)
                            .lineNumber(r + 1)
                            .sourceFileName(fileName)
                            .build();

            transactions.add(tx);
        }

        BigDecimal effectiveTotal = declaredTotal != null ? declaredTotal : subtotalFromSheet;
        if (effectiveTotal != null
                && !transactions.isEmpty()
                && sumAll.compareTo(effectiveTotal) != 0
                && sumPurchases.compareTo(effectiveTotal) != 0) {
            log.warn(
                    "Itaú XLSX statement total mismatch: declared={}, sumAll={}, sumPurchases={}",
                    effectiveTotal,
                    sumAll,
                    sumPurchases);
        }

        ImportParseResult.StatementMetadata metadata =
                ImportParseResult.StatementMetadata.builder()
                        .referenceMonth(referenceMonth != null ? referenceMonth.toString() : null)
                        .dueDate(dueDate)
                        .declaredTotal(effectiveTotal != null ? effectiveTotal.abs() : null)
                        .openStatement(openStatement)
                        .build();

        return ImportParseResult.builder()
                .transactions(transactions)
                .currency(CURRENCY_BRL)
                .ledgerBalance(effectiveTotal != null ? effectiveTotal.negate() : null)
                .statementMetadata(metadata)
                .build();
    }

    private boolean rowContainsMarker(Row row, DataFormatter formatter, String normalizedMarker) {
        for (Cell cell : row) {
            if (normalize(formatter.formatCellValue(cell)).contains(normalizedMarker)) {
                return true;
            }
        }
        return false;
    }

    private String readText(Cell cell, DataFormatter formatter) {
        if (cell == null) return "";
        return formatter.formatCellValue(cell).trim();
    }

    private LocalDate readLocalDate(Cell cell, DataFormatter formatter) {
        if (cell == null) return null;
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            Date date = cell.getDateCellValue();
            return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        }
        String text = formatter.formatCellValue(cell).trim();
        if (text.matches("\\d{2}/\\d{2}/\\d{4}")) {
            try {
                return LocalDate.parse(text, BR_DATE);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private BigDecimal readAmount(Cell cell, DataFormatter formatter) {
        if (cell == null) return null;
        if (cell.getCellType() == CellType.NUMERIC && !DateUtil.isCellDateFormatted(cell)) {
            return BigDecimal.valueOf(cell.getNumericCellValue()).setScale(2, RoundingMode.HALF_UP);
        }
        if (cell.getCellType() == CellType.FORMULA) {
            try {
                return BigDecimal.valueOf(cell.getNumericCellValue())
                        .setScale(2, RoundingMode.HALF_UP);
            } catch (Exception ignored) {
                // fallback to formatted text
            }
        }
        String text = formatter.formatCellValue(cell).trim();
        if (text.isEmpty()) return null;
        return parseCurrencyString(text);
    }

    static BigDecimal parseCurrencyString(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String cleaned = raw.replace("R$", "").replaceAll("\\s+", "").trim();
        if (cleaned.isEmpty()) return null;
        boolean negative = cleaned.startsWith("-") || cleaned.contains("-R$");
        cleaned = cleaned.replace("+", "").replace("-", "");
        if (!cleaned.matches("[\\d.,]+")) return null;

        int lastDot = cleaned.lastIndexOf('.');
        int lastComma = cleaned.lastIndexOf(',');
        String normalized;
        if (lastComma > lastDot) {
            // Brazilian format: 1.234,56
            normalized = cleaned.replace(".", "").replace(",", ".");
        } else if (lastDot > lastComma) {
            // US format (used by Itaú Excel number format): 2,053.34
            normalized = cleaned.replace(",", "");
        } else {
            normalized = cleaned;
        }
        try {
            BigDecimal value = new BigDecimal(normalized).setScale(2, RoundingMode.HALF_UP);
            return negative ? value.negate() : value;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private int[] parseInstallment(String parcelText) {
        if (parcelText == null || parcelText.isBlank()) return null;
        Matcher deMatcher = INSTALLMENT_DE_PATTERN.matcher(parcelText);
        if (deMatcher.find()) {
            return new int[] {
                Integer.parseInt(deMatcher.group(1)), Integer.parseInt(deMatcher.group(2))
            };
        }
        Matcher slashMatcher = INSTALLMENT_SLASH_PATTERN.matcher(parcelText);
        if (slashMatcher.find()) {
            return new int[] {
                Integer.parseInt(slashMatcher.group(1)), Integer.parseInt(slashMatcher.group(2))
            };
        }
        return null;
    }

    private String extractLastFour(String raw) {
        if (raw == null || raw.isBlank()) return null;
        Matcher m = DIGITS_4_PATTERN.matcher(raw.trim());
        return m.find() ? m.group(1) : null;
    }

    private boolean isPaymentLine(String description, BigDecimal statementAmount) {
        if (statementAmount == null || statementAmount.signum() >= 0) {
            return false;
        }
        String norm = normalize(description);
        return norm.contains("pagamento") || norm.contains("pgto");
    }

    private String buildReferenceHash(
            String referenceMonth,
            LocalDate date,
            String description,
            BigDecimal signedAmount,
            String cardLastFour,
            Integer installmentNumber,
            Integer installmentTotal,
            Map<String, Integer> occurrenceCounter) {
        String baseKey =
                String.join(
                        "|",
                        referenceMonth != null ? referenceMonth : "",
                        date != null ? date.toString() : "",
                        normalize(description),
                        signedAmount.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        cardLastFour != null ? cardLastFour : "",
                        installmentNumber != null ? installmentNumber.toString() : "",
                        installmentTotal != null ? installmentTotal.toString() : "");
        int occurrence = occurrenceCounter.merge(baseKey, 1, Integer::sum);
        String payload = baseKey + "#" + occurrence;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(payload.getBytes(StandardCharsets.UTF_8));
            return "ITAUXLSX:" + HexFormat.of().formatHex(digest).substring(0, 32);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String normalize(String input) {
        if (input == null) return "";
        return Normalizer.normalize(input, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .trim();
    }
}
