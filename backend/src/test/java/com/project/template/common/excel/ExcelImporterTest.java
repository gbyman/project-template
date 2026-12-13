package com.project.template.common.excel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.project.template.common.excel.ExcelImporter.ImportResult;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Positive;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class ExcelImporterTest {

    record OrderRow(String code, @Positive BigDecimal amount, LocalDate orderDate) {
    }

    private static byte[] buildWorkbook(List<List<Object>> rows) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("data");
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r);
                List<Object> values = rows.get(r);
                for (int c = 0; c < values.size(); c++) {
                    Object v = values.get(c);
                    if (v instanceof Number n) {
                        row.createCell(c).setCellValue(n.doubleValue());
                    } else if (v != null) {
                        row.createCell(c).setCellValue(v.toString());
                    }
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void readsValidRowsSkipsBlankRowsAndCollectsRowAndValidationErrors() throws Exception {
        byte[] xlsx = buildWorkbook(List.of(
                List.of("주문번호", "금액", "주문일"),
                List.of("ORD-1", 15000, "2026-12-01"),
                List.of("", "", ""),                                // 빈 행 스킵
                List.of("ORD-2", "not-a-number", "2026-12-02"),     // 4행: 숫자 형식 오류
                List.of("ORD-3", -500, "2026-12-03"),               // 5행: Bean Validation (@Positive) 오류
                List.of("ORD-4", "20,000", "2026-12-04")));         // 6행: 콤마 숫자 정상

        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            ImportResult<OrderRow> result = ExcelImporter.readAndValidate(
                    new ByteArrayInputStream(xlsx),
                    List.of("주문번호", "금액", "주문일"),
                    row -> new OrderRow(
                            row.requiredString(0, "주문번호"),
                            row.decimal(1, "금액"),
                            row.localDate(2, "주문일")),
                    validator);

            assertThat(result.rows()).hasSize(2);
            assertThat(result.rows().get(0)).isEqualTo(
                    new OrderRow("ORD-1", BigDecimal.valueOf(15000.0), LocalDate.of(2026, 12, 1)));
            assertThat(result.rows().get(1)).isEqualTo(
                    new OrderRow("ORD-4", new BigDecimal("20000"), LocalDate.of(2026, 12, 4)));

            assertThat(result.hasErrors()).isTrue();
            assertThat(result.errors()).hasSize(2);
            assertThat(result.errors().get(0).rowNumber()).isEqualTo(4);
            assertThat(result.errors().get(0).column()).isEqualTo("금액");
            assertThat(result.errors().get(1).rowNumber()).isEqualTo(5);
            assertThat(result.errors().get(1).column()).isEqualTo("amount");
        }
    }

    @Test
    void rejectsWrongHeadersAndRowLimitOverflow() throws Exception {
        byte[] wrongHeader = buildWorkbook(List.of(List.of("잘못된헤더", "금액", "주문일")));
        assertThatThrownBy(() -> ExcelImporter.read(
                new ByteArrayInputStream(wrongHeader), List.of("주문번호", "금액", "주문일"), r -> r.string(0)))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_INPUT));

        byte[] tooMany = buildWorkbook(List.of(
                List.of("코드"),
                List.of("A"),
                List.of("B"),
                List.of("C")));
        assertThatThrownBy(() -> ExcelImporter.read(
                new ByteArrayInputStream(tooMany), List.of("코드"), r -> r.string(0), null, 2))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_INPUT));
    }

    /** 워크북 전체를 메모리에 올리므로 가져올 수 있는 파일 크기를 제한한다 */
    @Test
    void rejectsFilesLargerThanTheImportLimit() {
        byte[] tooLarge = new byte[(int) ExcelImporter.MAX_FILE_BYTES + 1];
        assertThatThrownBy(() -> ExcelImporter.read(new ByteArrayInputStream(tooLarge), List.of("a"), row -> row))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_INPUT));
    }
}
