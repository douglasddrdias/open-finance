package org.openfinance.service.parser.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openfinance.config.LocalizationConfig;
import org.openfinance.dto.ImportParseResult;
import org.openfinance.dto.ImportedTransaction;
import org.openfinance.service.parser.ImportParseContext;
import org.springframework.context.MessageSource;

class BbOurocardPdfParserTest {

    private final BbOurocardPdfParser parser = new BbOurocardPdfParser();
    private final MessageSource messageSource = new LocalizationConfig().messageSource();
    private final PdfTextExtractor textExtractor = new PdfTextExtractor(messageSource);
    private final PdfStatementParserService parserService =
            new PdfStatementParserService(textExtractor, List.of(parser), messageSource);

    @Test
    @DisplayName(
            "Extracts purchases, refunds, payments, installments, card switches, and ignores promo page")
    void parsesFullMaskedStatement() {
        String page1 =
                """
                Banco do Brasil — Ourocard Platinum Visa
                Resumo da Fatura
                Vencimento: 10/12/2025
                Valor Total: R$ 452,90
                Pagamento Mínimo: R$ 68,00
                """;
        String page2 =
                """
                Lançamentos nesta fatura
                SALDO FATURA ANTERIOR R$ 1.000,00
                Titular Exemplo (Cartão 0001)
                Data Descrição País Valor
                Saúde
                06/11 ACADEMIA EXEMPLO LTDA BR R$ 150,00
                Pagamentos/Créditos
                10/11 PGTO DEBITO CONTA 0000 000000000 000 BR R$ -1.000,00
                Compras parceladas
                15/09 LOJA EXEMPLO PARC 03/10 BELO HORIZON BR R$ 200,00
                Subtotal R$ 350,00

                Adicional Exemplo (Cartão 0002)
                Outros lançamentos
                18/11 ECOMMERCE EXEMPLO SAO PAULO BR R$ -27,89
                Compras parceladas
                02/10 MARKETPLACE* PARC 02/03 OSASCO US R$ 130,79
                Subtotal R$ 102,90
                Total da Fatura R$ 452,90
                """;
        String page6Promo =
                """
                Benefícios Ourocard
                Canais de atendimento: 4004 0001
                01/12 OFERTA PROMOCIONAL NAO IMPORTAR BR R$ 999,99
                """;

        PdfDocumentText doc =
                new PdfDocumentText("fatura-bb.pdf", List.of(page1, page2, page6Promo));
        assertThat(parser.supports(doc)).isTrue();

        ImportParseResult result = parser.parse(doc, ImportParseContext.defaults());
        assertThat(result.getCurrency()).isEqualTo("BRL");
        assertThat(result.getLedgerBalance()).isEqualByComparingTo(new BigDecimal("-452.90"));

        List<ImportedTransaction> txs = result.getTransactions();
        assertThat(txs).hasSize(5);

        // 1. Purchase on primary card -> negative expense, Healthcare category, cartao-0001 tag
        ImportedTransaction tx1 = txs.get(0);
        assertThat(tx1.getTransactionDate()).isEqualTo(LocalDate.of(2025, 11, 6));
        assertThat(tx1.getPayee()).isEqualTo("ACADEMIA EXEMPLO LTDA");
        assertThat(tx1.getAmount()).isEqualByComparingTo(new BigDecimal("-150.00"));
        assertThat(tx1.getCategory()).isEqualTo("Healthcare");
        assertThat(tx1.getTags()).contains("cartao-0001");
        assertThat(tx1.hasErrors()).isFalse();

        // 2. Previous bill payment -> positive credit (+1000.00)
        ImportedTransaction tx2 = txs.get(1);
        assertThat(tx2.getTransactionDate()).isEqualTo(LocalDate.of(2025, 11, 10));
        assertThat(tx2.getAmount()).isEqualByComparingTo(new BigDecimal("1000.00"));
        assertThat(tx2.getCategory()).isNull();
        assertThat(tx2.getTags()).contains("cartao-0001");

        // 3. Installment purchase -> parcelado tag + memo detail + line date preserved
        ImportedTransaction tx3 = txs.get(2);
        assertThat(tx3.getTransactionDate()).isEqualTo(LocalDate.of(2025, 9, 15));
        assertThat(tx3.getAmount()).isEqualByComparingTo(new BigDecimal("-200.00"));
        assertThat(tx3.getTags()).contains("cartao-0001", "parcelado");
        assertThat(tx3.getMemo()).contains("Parcela 3/10");

        // 4. Refund on additional card -> positive credit (+27.89), cartao-0002 tag
        ImportedTransaction tx4 = txs.get(3);
        assertThat(tx4.getTransactionDate()).isEqualTo(LocalDate.of(2025, 11, 18));
        assertThat(tx4.getAmount()).isEqualByComparingTo(new BigDecimal("27.89"));
        assertThat(tx4.getTags()).contains("cartao-0002");
        assertThat(tx4.getCategory()).isNull();

        // 5. International installment on additional card -> internacional + parcelado +
        // cartao-0002
        ImportedTransaction tx5 = txs.get(4);
        assertThat(tx5.getTransactionDate()).isEqualTo(LocalDate.of(2025, 10, 2));
        assertThat(tx5.getAmount()).isEqualByComparingTo(new BigDecimal("-130.79"));
        assertThat(tx5.getTags()).contains("cartao-0002", "parcelado", "internacional");
        assertThat(tx5.getMemo()).contains("Parcela 2/3", "País: US");

        // Subtotals matched -> no reconciliation warning
        assertThat(txs)
                .allSatisfy(
                        tx ->
                                assertThat(tx.getValidationErrors())
                                        .noneMatch(e -> e.startsWith("STATEMENT_RECONCILIATION:")));
    }

    @Test
    @DisplayName("Infers previous year across December -> January boundary")
    void handlesYearRollover() {
        String page1 = "Banco do Brasil Ourocard\nVencimento: 10/01/2026\n";
        String page2 =
                """
                Lançamentos nesta fatura
                Titular Exemplo (Cartão 0001)
                Restaurantes
                28/12 RESTAURANTE VIRADA BR R$ 89,50
                03/01 CAFE ANO NOVO BR R$ 15,00
                Subtotal R$ 104,50
                """;
        ImportParseResult result =
                parser.parse(
                        new PdfDocumentText("jan-2026.pdf", List.of(page1, page2)),
                        ImportParseContext.defaults());

        assertThat(result.getTransactions()).hasSize(2);
        assertThat(result.getTransactions().get(0).getTransactionDate())
                .isEqualTo(LocalDate.of(2025, 12, 28));
        assertThat(result.getTransactions().get(0).getCategory()).isEqualTo("Restaurants");
        assertThat(result.getTransactions().get(1).getTransactionDate())
                .isEqualTo(LocalDate.of(2026, 1, 3));
    }

    @Test
    @DisplayName(
            "Deduplication hash distinguishes identical same-day purchases and repeats cleanly")
    void generatesDeterministicUniqueReferenceHashes() {
        String statement =
                """
                Banco do Brasil Ourocard
                Vencimento: 10/11/2025
                Lançamentos nesta fatura
                Titular Exemplo (Cartão 0001)
                Supermercados
                05/11 PADARIA CENTRAL BR R$ 12,50
                05/11 PADARIA CENTRAL BR R$ 12,50
                Subtotal R$ 25,00
                """;
        PdfDocumentText doc = new PdfDocumentText("nov.pdf", List.of(statement));
        List<ImportedTransaction> firstPass =
                parser.parse(doc, ImportParseContext.defaults()).getTransactions();
        List<ImportedTransaction> secondPass =
                parser.parse(doc, ImportParseContext.defaults()).getTransactions();

        assertThat(firstPass).hasSize(2);
        assertThat(firstPass.get(0).getReferenceNumber()).startsWith("BBPDF:");
        assertThat(firstPass.get(0).getReferenceNumber())
                .isNotEqualTo(firstPass.get(1).getReferenceNumber());
        assertThat(firstPass.get(0).getReferenceNumber())
                .isEqualTo(secondPass.get(0).getReferenceNumber());
        assertThat(firstPass.get(1).getReferenceNumber())
                .isEqualTo(secondPass.get(1).getReferenceNumber());
    }

    @Test
    @DisplayName(
            "Flags non-blocking reconciliation warning when subtotal disagrees with extracted sum")
    void flagsSubtotalMismatchAsNonBlockingWarning() {
        String statement =
                """
                Banco do Brasil Ourocard
                Vencimento: 10/11/2025
                Lançamentos nesta fatura
                Titular Exemplo (Cartão 0001)
                05/11 DROGARIA ARAUJO BR R$ 50,00
                Subtotal R$ 99,00
                """;
        List<ImportedTransaction> txs =
                parser.parse(
                                new PdfDocumentText("mismatch.pdf", List.of(statement)),
                                ImportParseContext.defaults())
                        .getTransactions();

        assertThat(txs).hasSize(1);
        assertThat(txs.getFirst().hasErrors()).isFalse();
        assertThat(txs.getFirst().getValidationErrors())
                .anyMatch(msg -> msg.startsWith("STATEMENT_RECONCILIATION:"));
    }

    @Test
    @DisplayName("End-to-end PDFBox extraction parses a real generated PDF stream")
    void parsesRealGeneratedPdfViaPdfBox() throws IOException {
        byte[] pdfBytes =
                createPdf(
                        List.of(
                                "Banco do Brasil Ourocard Platinum Visa",
                                "Vencimento: 10/12/2025",
                                "Lancamentos nesta fatura",
                                "Titular Exemplo (Cartao 0001)",
                                "Supermercados",
                                "06/11 SUPERMERCADO BH BR R$ 210,40",
                                "Subtotal R$ 210,40"),
                        null);

        ImportParseResult result =
                parserService.parseFile(
                        new ByteArrayInputStream(pdfBytes),
                        "bb-real.pdf",
                        ImportParseContext.defaults());

        assertThat(result.getCurrency()).isEqualTo("BRL");
        assertThat(result.getTransactions()).hasSize(1);
        assertThat(result.getTransactions().getFirst().getPayee()).isEqualTo("SUPERMERCADO BH");
        assertThat(result.getTransactions().getFirst().getAmount())
                .isEqualByComparingTo(new BigDecimal("-210.40"));
        assertThat(result.getTransactions().getFirst().getCategory()).isEqualTo("Groceries");
    }

    @Test
    @DisplayName("Rejects password-protected, scanned (empty text), and unsupported PDFs cleanly")
    void rejectsEncryptedEmptyAndUnsupportedPdfs() throws IOException {
        ImportParseContext englishContext = new ImportParseContext(java.util.Locale.ENGLISH, false);
        ImportParseContext portugueseContext =
                new ImportParseContext(LocalizationConfig.PORTUGUESE, true);

        byte[] encrypted = createPdf(List.of("Banco do Brasil"), "secret");
        assertThatThrownBy(
                        () ->
                                parserService.parseFile(
                                        new ByteArrayInputStream(encrypted),
                                        "locked.pdf",
                                        englishContext))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Password-protected");
        assertThatThrownBy(
                        () ->
                                parserService.parseFile(
                                        new ByteArrayInputStream(encrypted),
                                        "locked.pdf",
                                        portugueseContext))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("protegidos por senha");

        byte[] blank = createPdf(List.of(), null);
        assertThatThrownBy(
                        () ->
                                parserService.parseFile(
                                        new ByteArrayInputStream(blank),
                                        "scan.pdf",
                                        englishContext))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("selectable text");

        byte[] unknown = createPdf(List.of("Some unrelated invoice", "Total 10.00"), null);
        assertThatThrownBy(
                        () ->
                                parserService.parseFile(
                                        new ByteArrayInputStream(unknown),
                                        "other.pdf",
                                        englishContext))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported PDF statement");
    }

    private byte[] createPdf(List<String> lines, String ownerPassword) throws IOException {
        try (PDDocument document = new PDDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            if (!lines.isEmpty()) {
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                    content.setLeading(14f);
                    content.newLineAtOffset(40, 720);
                    for (String line : lines) {
                        content.showText(line);
                        content.newLine();
                    }
                    content.endText();
                }
            }
            if (ownerPassword != null) {
                StandardProtectionPolicy policy =
                        new StandardProtectionPolicy(
                                ownerPassword, ownerPassword, new AccessPermission());
                policy.setEncryptionKeyLength(128);
                document.protect(policy);
            }
            document.save(out);
            return out.toByteArray();
        }
    }
}
