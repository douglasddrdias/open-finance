package org.openfinance.service.parser.xlsx;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openfinance.dto.ImportParseResult;
import org.openfinance.dto.ImportedTransaction;
import org.openfinance.service.parser.ImportParseContext;

@DisplayName("ItauCardXlsxParser")
class ItauCardXlsxParserTest {

    private final ItauCardXlsxParser parser = new ItauCardXlsxParser();

    @Test
    @DisplayName(
            "parses Itaú open credit card XLSX statement with installments, virtual card, and payment line")
    void shouldParseItauCardXlsxStatement() throws Exception {
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Fatura 01-27");

            Row r8 = sheet.createRow(7);
            r8.createCell(1).setCellValue("Fatura Aberta - Janeiro/2027");

            Row r9 = sheet.createRow(8);
            r9.createCell(1).setCellValue("Cartão");
            r9.createCell(6).setCellValue("Valor (parcial)");
            r9.createCell(8).setCellValue("Vencimento");

            Row r10 = sheet.createRow(9);
            r10.createCell(1).setCellValue("Itau Uniclass Black Mastercard - final 4893");
            r10.createCell(6).setCellValue(243.41);
            r10.createCell(8).setCellValue("17/01/2027");

            Row header = sheet.createRow(13);
            header.createCell(1).setCellValue("Data");
            header.createCell(2).setCellValue("Lançamento");
            header.createCell(3).setCellValue("Parcelamento");
            header.createCell(4).setCellValue("Valor");
            header.createCell(6).setCellValue("Titularidade");
            header.createCell(7).setCellValue("Nome");
            header.createCell(8).setCellValue("Tipo do cartão");
            header.createCell(9).setCellValue("Número do cartão");

            Row tx1 = sheet.createRow(14);
            tx1.createCell(1).setCellValue("15/12/2026");
            tx1.createCell(2).setCellValue("Pagamento Com Saldo");
            tx1.createCell(4).setCellValue(-1945.22);
            tx1.createCell(6).setCellValue("Titular");
            tx1.createCell(7).setCellValue("Douglas Dias Rocha");
            tx1.createCell(8).setCellValue("Físico");
            tx1.createCell(9).setCellValue("****4893");

            Row tx2 = sheet.createRow(15);
            tx2.createCell(1).setCellValue("22/12/2026");
            tx2.createCell(2).setCellValue("Ifoodcom Agencia");
            tx2.createCell(4).setCellValue(66.92);
            tx2.createCell(6).setCellValue("Titular");
            tx2.createCell(7).setCellValue("Douglas Dias Rocha");
            tx2.createCell(8).setCellValue("Físico");
            tx2.createCell(9).setCellValue("****4893");

            Row tx3 = sheet.createRow(16);
            tx3.createCell(1).setCellValue("02/12/2026");
            tx3.createCell(2).setCellValue("Santa Cruz Acabamentos");
            tx3.createCell(3).setCellValue("Parcela 2 de 8");
            tx3.createCell(4).setCellValue(176.49);
            tx3.createCell(6).setCellValue("Titular");
            tx3.createCell(7).setCellValue("Douglas Dias Rocha");
            tx3.createCell(8).setCellValue("Virtual temporário");
            tx3.createCell(9).setCellValue("****1705");

            Row subtotal = sheet.createRow(18);
            subtotal.createCell(3).setCellValue("Subtotal");
            subtotal.createCell(4).setCellValue(243.41);

            String fileName = "fatura-aberta-final 4893-janeiro2027.xlsx";
            assertThat(parser.supports(wb, fileName)).isTrue();

            ImportParseResult result = parser.parse(wb, fileName, ImportParseContext.defaults());

            assertThat(result.getCurrency()).isEqualTo("BRL");
            assertThat(result.getStatementMetadata()).isNotNull();
            assertThat(result.getStatementMetadata().getReferenceMonth()).isEqualTo("2027-01");
            assertThat(result.getStatementMetadata().getDueDate())
                    .isEqualTo(LocalDate.of(2027, 1, 17));
            assertThat(result.getStatementMetadata().getDeclaredTotal())
                    .isEqualByComparingTo("243.41");
            assertThat(result.getStatementMetadata().getOpenStatement()).isTrue();

            assertThat(result.getTransactions()).hasSize(3);

            ImportedTransaction payment = result.getTransactions().get(0);
            assertThat(payment.getAmount()).isEqualByComparingTo("1945.22");
            assertThat(payment.getStatementReferenceMonth()).isEqualTo("2027-01");
            assertThat(payment.getReferenceNumber()).startsWith("ITAUXLSX:");

            ImportedTransaction purchase = result.getTransactions().get(1);
            assertThat(purchase.getAmount()).isEqualByComparingTo("-66.92");
            assertThat(purchase.getTags()).contains("cartao-4893");

            ImportedTransaction installment = result.getTransactions().get(2);
            assertThat(installment.getAmount()).isEqualByComparingTo("-176.49");
            assertThat(installment.getInstallmentNumber()).isEqualTo(2);
            assertThat(installment.getInstallmentTotal()).isEqualTo(8);
            assertThat(installment.getTags()).contains("parcelado", "cartao-1705");
        }
    }
}
