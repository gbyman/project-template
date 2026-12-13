package com.project.template.common.excel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.util.List;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;

class ExcelExporterTest {

    /** 조회가 시작부터 실패하면 오류 JSON 이 xlsx 파일로 내려가지 않도록, 첫 바이트를 쓸 때 다운로드 헤더를 붙인다 */
    @Test
    void attachmentHeadersAreSetOnlyWhenTheFirstByteIsWritten() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        OutputStream out = ExcelExporter.attachment(response, "사용자");

        assertThat(response.getContentType()).isNull();
        assertThat(response.getHeader(HttpHeaders.CONTENT_DISPOSITION)).isNull();

        out.write(new byte[] {1, 2});
        out.flush();

        assertThat(response.getContentType()).isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(response.getHeader(HttpHeaders.CONTENT_DISPOSITION)).startsWith("attachment;").contains(".xlsx");
        assertThat(response.getContentAsByteArray()).containsExactly(1, 2);
    }

    /** 수식 인젝션 문자열은 앞에 작은따옴표를 붙여 텍스트로 고정하고, 일반 문자열과 음수 숫자는 그대로 유지한다 */
    @Test
    void escapesFormulaInjectionStringsWhilePreservingNormalTextAndNumbers() throws Exception {
        record SampleRow(String text, Number amount) {
        }

        List<ExcelColumn<SampleRow>> columns = List.of(
                ExcelColumn.of("내용", SampleRow::text, 30),
                ExcelColumn.of("금액", SampleRow::amount, 15));
        List<SampleRow> rows = List.of(
                new SampleRow("=SUM(A1:A2)", 100),
                new SampleRow("+cmd|'/C calc'!A0", -42),
                new SampleRow("-2+3", 0),
                new SampleRow("@HYPERLINK(\"https://evil.example\")", 1),
                new SampleRow("\t=1+1", 2),
                new SampleRow("  =1+1", 3),
                new SampleRow("일반 공지 제목", -99));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int written = ExcelExporter.write(out, "테스트", columns, rows);
        assertThat(written).isEqualTo(rows.size());

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()))) {
            var sheet = wb.getSheetAt(0);
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("'=SUM(A1:A2)");
            assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).isEqualTo("'+cmd|'/C calc'!A0");
            assertThat(sheet.getRow(2).getCell(1).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(sheet.getRow(2).getCell(1).getNumericCellValue()).isEqualTo(-42.0);
            assertThat(sheet.getRow(3).getCell(0).getStringCellValue()).isEqualTo("'-2+3");
            assertThat(sheet.getRow(4).getCell(0).getStringCellValue()).isEqualTo("'@HYPERLINK(\"https://evil.example\")");
            assertThat(sheet.getRow(5).getCell(0).getStringCellValue()).isEqualTo("'\t=1+1");
            assertThat(sheet.getRow(6).getCell(0).getStringCellValue()).isEqualTo("'  =1+1");
            assertThat(sheet.getRow(7).getCell(0).getStringCellValue()).isEqualTo("일반 공지 제목");
            assertThat(sheet.getRow(7).getCell(1).getNumericCellValue()).isEqualTo(-99.0);
        }
    }

    /** 엑셀 숫자는 double 이라 15자리를 넘는 정수·소수는 값이 바뀐다 - 그런 값은 글자로 쓴다 */
    @Test
    void keepsLargeIntegersAndPreciseDecimalsExact() throws Exception {
        record Amount(Number value) {
        }
        List<ExcelColumn<Amount>> columns = List.of(ExcelColumn.of("값", Amount::value, 30));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ExcelExporter.write(out, "값", columns, List.of(
                new Amount(Long.MAX_VALUE), new Amount(new BigDecimal("12345678901234567.89")), new Amount(123L)));

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()))) {
            var sheet = wb.getSheetAt(0);
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("9223372036854775807");
            assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).isEqualTo("12345678901234567.89");
            assertThat(sheet.getRow(3).getCell(0).getNumericCellValue()).isEqualTo(123.0);
        }
    }

    /** 최대 행 수를 넘으면 잘린 파일을 정상처럼 내려주지 않고 실패한다 (감사 기록 건수도 실제와 달라진다) */
    @Test
    void failsInsteadOfSilentlyTruncating() {
        List<ExcelColumn<Integer>> columns = List.of(ExcelColumn.of("n", n -> n, 10));
        assertThatThrownBy(() -> ExcelExporter.write(new ByteArrayOutputStream(), "n", columns, List.of(1, 2, 3), 2))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_INPUT));
    }
}
