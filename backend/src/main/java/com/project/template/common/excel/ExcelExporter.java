package com.project.template.common.excel;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.DateTimeUtils;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.ibatis.cursor.Cursor;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;

/**
 * 대용량 엑셀 다운로드 (Apache POI SXSSF 스트리밍).
 * <p>
 * 메모리에 {@code WINDOW_SIZE} 행만 유지하고 나머지는 임시파일로 flush 하므로 수십만 건도 OOM 없이 생성된다.
 * 데이터는 Iterable 로 받으므로 MyBatis {@code Cursor} 를 그대로 넘기면 DB → 엑셀까지 스트리밍된다.
 *
 * <pre>
 * // 컨트롤러: 응답 헤더(파일명_yyyyMMddHHmmss.xlsx) 설정 후 출력 스트림
 * OutputStream out = ExcelExporter.attachment(response, "주문");
 * // 서비스
 * try (Cursor&lt;OrderRow&gt; cursor = mapper.streamForExcel(cond)) {
 *     int written = ExcelExporter.write(out, "주문", columns, cursor);
 * }
 * </pre>
 * 화면 그리드의 "엑셀 다운로드"는 프론트가 아니라 이 서버 방식으로 처리한다 (조회조건 기준 전체 데이터).
 */
public final class ExcelExporter {

    private static final int WINDOW_SIZE = 500;
    /** 엑셀 시트 최대 행(1,048,576) 보다 여유 있게 제한 */
    private static final int MAX_ROWS = 1_000_000;
    /** double 이 정확히 담는 정수 한계(2^53 - 1)와 엑셀이 보여 주는 유효 자릿수 */
    private static final long MAX_EXACT_INTEGER = (1L << 53) - 1;
    private static final int MAX_EXACT_DIGITS = 15;
    private static final String CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private ExcelExporter() {
    }

    /** xlsx 다운로드 응답 헤더 (파일명 "{baseName}_yyyyMMddHHmmss.xlsx", UTF-8) 를 설정하고 출력 스트림을 돌려준다 */
    public static OutputStream attachment(HttpServletResponse response, String baseName) throws IOException {
        String filename = baseName + "_" + DateTimeUtils.now().format(DateTimeUtils.DATE_TIME_COMPACT) + ".xlsx";
        String disposition = ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString();
        // 다운로드 헤더는 첫 바이트를 쓸 때 붙인다 - 조회가 시작부터 실패하면 오류 JSON 이 xlsx 파일로 내려가지 않게
        return new OutputStream() {
            private OutputStream target;

            private OutputStream target() throws IOException {
                if (target == null) {
                    response.setContentType(CONTENT_TYPE);
                    response.setHeader(HttpHeaders.CONTENT_DISPOSITION, disposition);
                    target = response.getOutputStream();
                }
                return target;
            }

            @Override
            public void write(int b) throws IOException {
                target().write(b);
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                target().write(b, off, len);
            }

            @Override
            public void flush() throws IOException {
                if (target != null) {
                    target.flush();
                }
            }

            @Override
            public void close() throws IOException {
                if (target != null) {
                    target.close();
                }
            }
        };
    }

    /** DB Cursor 를 끝까지 쓰고 닫는다 (닫기 실패도 FILE_IO_ERROR). @return 쓴 데이터 행 수 */
    /** 행마다 onRow 도 부른다 - 개인정보 다운로드의 감사 대상(아이디)을 쓰는 김에 모을 때 */
    public static <T> int write(OutputStream out, String sheetName, List<ExcelColumn<T>> columns, Cursor<T> rows,
                                Consumer<? super T> onRow) {
        try (rows) {
            Iterable<T> peeking = () -> {
                Iterator<T> it = rows.iterator();
                return new Iterator<>() {
                    @Override
                    public boolean hasNext() {
                        return it.hasNext();
                    }

                    @Override
                    public T next() {
                        T row = it.next();
                        onRow.accept(row);
                        return row;
                    }
                };
            };
            return write(out, sheetName, columns, peeking);
        } catch (IOException e) {
            throw new BusinessException(CommonErrorCode.FILE_IO_ERROR, e);
        }
    }

    public static <T> int write(OutputStream out, String sheetName, List<ExcelColumn<T>> columns, Cursor<T> rows) {
        try (rows) {
            return write(out, sheetName, columns, (Iterable<T>) rows);
        } catch (IOException e) {
            throw new BusinessException(CommonErrorCode.FILE_IO_ERROR, e);
        }
    }

    /** @return 쓴 데이터 행 수 (머리글 제외). {@value #MAX_ROWS}행을 넘으면 잘라 내리지 않고 400 (검색 조건을 좁히도록) */
    public static <T> int write(OutputStream out, String sheetName, List<ExcelColumn<T>> columns, Iterable<T> rows) {
        return write(out, sheetName, columns, rows, MAX_ROWS);
    }

    static <T> int write(OutputStream out, String sheetName, List<ExcelColumn<T>> columns, Iterable<T> rows, int maxRows) {
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(WINDOW_SIZE)) {
            workbook.setCompressTempFiles(true);
            Sheet sheet = workbook.createSheet(sheetName);
            Styles styles = new Styles(workbook);

            Row header = sheet.createRow(0);
            for (int i = 0; i < columns.size(); i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(sanitizeFormula(columns.get(i).header()));
                cell.setCellStyle(styles.header);
                sheet.setColumnWidth(i, Math.min(columns.get(i).width() * 256, 255 * 256));
            }
            sheet.createFreezePane(0, 1);

            int rowIdx = 1;
            for (T item : rows) {
                if (rowIdx > maxRows) {
                    throw new BusinessException(CommonErrorCode.INVALID_INPUT,
                            "엑셀은 %,d행까지 내려받을 수 있습니다. 검색 조건을 좁혀 주세요.".formatted(maxRows));
                }
                Row row = sheet.createRow(rowIdx++);
                for (int i = 0; i < columns.size(); i++) {
                    setValue(row.createCell(i), columns.get(i).extractor().apply(item), styles);
                }
            }
            workbook.write(out);
            out.flush();
            return rowIdx - 1;
        } catch (IOException e) {
            throw new BusinessException(CommonErrorCode.FILE_IO_ERROR, e);
        }
    }

    private static void setValue(Cell cell, Object value, Styles styles) {
        cell.setCellStyle(styles.body);
        switch (value) {
            case null -> cell.setBlank();
            case Number n when fitsInDouble(n) -> cell.setCellValue(n.doubleValue());
            case Number n -> cell.setCellValue(n instanceof BigDecimal d ? d.toPlainString() : n.toString());
            case Boolean b -> cell.setCellValue(b ? "Y" : "N");
            case LocalDateTime dt -> {
                cell.setCellValue(dt);
                cell.setCellStyle(styles.dateTime);
            }
            case LocalDate d -> {
                cell.setCellValue(d);
                cell.setCellStyle(styles.date);
            }
            case Enum<?> e -> cell.setCellValue(e.name());
            default -> cell.setCellValue(sanitizeFormula(value.toString()));
        }
    }

    /** 엑셀 숫자(double)로 바꿔도 값이 그대로인가 - 15자리를 넘는 정수·소수는 글자로 쓴다 */
    private static boolean fitsInDouble(Number n) {
        return switch (n) {
            case Long l -> Math.abs(l) <= MAX_EXACT_INTEGER;
            case BigInteger i -> i.abs().compareTo(BigInteger.valueOf(MAX_EXACT_INTEGER)) <= 0;
            case BigDecimal d -> d.stripTrailingZeros().precision() <= MAX_EXACT_DIGITS;
            default -> true;   // Integer·Short·Byte·Double·Float 는 그대로 double
        };
    }

    /**
     * 엑셀 수식 인젝션(OWASP CSV/Formula Injection) 방어.
     * 문자열이 {@code = + - @ \t \r} 로 시작하거나 앞 공백·제어문자 뒤에 수식 기호가 오면
     * 앞에 {@code '} 를 붙여 엑셀이 수식으로 실행하지 않고 일반 텍스트로 표시하게 한다.
     */
    static String sanitizeFormula(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        char first = text.charAt(0);
        if (isFormulaTrigger(first) || first == '\t' || first == '\r') {
            return "'" + text;
        }
        int idx = 0;
        while (idx < text.length() && (Character.isWhitespace(text.charAt(idx)) || Character.isISOControl(text.charAt(idx)))) {
            idx++;
        }
        if (idx > 0 && idx < text.length() && isFormulaTrigger(text.charAt(idx))) {
            return "'" + text;
        }
        return text;
    }

    private static boolean isFormulaTrigger(char c) {
        return c == '=' || c == '+' || c == '-' || c == '@';
    }

    private static final class Styles {
        final CellStyle header;
        final CellStyle body;
        final CellStyle date;
        final CellStyle dateTime;

        Styles(SXSSFWorkbook wb) {
            Font bold = wb.createFont();
            bold.setBold(true);

            header = wb.createCellStyle();
            header.setFont(bold);
            header.setAlignment(HorizontalAlignment.CENTER);
            header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            border(header);

            body = wb.createCellStyle();
            border(body);

            short dateFormat = wb.getCreationHelper().createDataFormat().getFormat("yyyy-mm-dd");
            short dateTimeFormat = wb.getCreationHelper().createDataFormat().getFormat("yyyy-mm-dd hh:mm:ss");
            date = wb.createCellStyle();
            date.cloneStyleFrom(body);
            date.setDataFormat(dateFormat);
            dateTime = wb.createCellStyle();
            dateTime.cloneStyleFrom(body);
            dateTime.setDataFormat(dateTimeFormat);
        }

        private static void border(CellStyle style) {
            style.setBorderTop(BorderStyle.THIN);
            style.setBorderBottom(BorderStyle.THIN);
            style.setBorderLeft(BorderStyle.THIN);
            style.setBorderRight(BorderStyle.THIN);
        }
    }
}
