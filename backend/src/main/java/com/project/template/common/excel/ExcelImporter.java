package com.project.template.common.excel;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * 엑셀 일괄 업로드 파서 (Apache POI).
 * <ul>
 *   <li>Zip Bomb 방어({@link ZipSecureFile}) + 최대 행 수 제한({@value #DEFAULT_MAX_ROWS}행)</li>
 *   <li>첫 행 헤더 일치 검증, 빈 행 자동 스킵</li>
 *   <li>행별 파싱 오류와 Bean Validation 위반을 모두 모아 {@link ImportResult} 로 반환 (1-based 엑셀 행 번호)</li>
 * </ul>
 * <pre>
 * ImportResult&lt;OrderRow&gt; result = ExcelImporter.read(in, List.of("주문번호", "금액", "주문일"), row -&gt;
 *     new OrderRow(row.requiredString(0, "주문번호"), row.decimal(1, "금액"), row.localDate(2, "주문일")));
 * </pre>
 */
public final class ExcelImporter {

    public static final int DEFAULT_MAX_ROWS = 50_000;
    /** 가져올 수 있는 파일 크기 - 워크북 전체를 메모리에 올리므로 (압축 해제 후 수십 배) */
    public static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    private static final long MAX_UNCOMPRESSED_ENTRY_BYTES = 50L * 1024 * 1024;

    static {
        // Zip Bomb 방어: 압축 해제 비율이 비정상적으로 크거나 단일 엔트리가 50MB 를 넘으면 차단
        ZipSecureFile.setMinInflateRatio(0.01);
        ZipSecureFile.setMaxEntrySize(MAX_UNCOMPRESSED_ENTRY_BYTES);
    }

    private ExcelImporter() {
    }

    public record RowError(int rowNumber, String column, String message) {
    }

    public record ImportResult<T>(List<T> rows, List<RowError> errors) {
        public boolean hasErrors() {
            return !errors.isEmpty();
        }
    }

    public static <T> ImportResult<T> read(InputStream in, List<String> expectedHeaders, Function<RowReader, T> mapper) {
        return read(in, expectedHeaders, mapper, null, DEFAULT_MAX_ROWS);
    }

    public static <T> ImportResult<T> readAndValidate(InputStream in, List<String> expectedHeaders,
                                                      Function<RowReader, T> mapper, Validator validator) {
        return read(in, expectedHeaders, mapper, validator, DEFAULT_MAX_ROWS);
    }

    public static <T> ImportResult<T> read(InputStream in, List<String> expectedHeaders,
                                           Function<RowReader, T> mapper, Validator validator, int maxRows) {
        DataFormatter formatter = new DataFormatter();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(readLimited(in)))) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new BusinessException(CommonErrorCode.INVALID_INPUT, "file", "엑셀 시트가 비어 있습니다.");
            }
            Sheet sheet = workbook.getSheetAt(0);
            validateHeaders(sheet.getRow(0), expectedHeaders, formatter);

            List<T> rows = new ArrayList<>();
            List<RowError> errors = new ArrayList<>();
            int dataCount = 0;

            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (isBlankRow(row, expectedHeaders.size(), formatter)) {
                    continue;
                }
                dataCount++;
                if (dataCount > maxRows) {
                    throw new BusinessException(CommonErrorCode.INVALID_INPUT, "file",
                            "한 번에 최대 %d건까지 업로드할 수 있습니다.".formatted(maxRows));
                }
                int excelRowNumber = r + 1;   // 사용자에게 보이는 1-based 행 번호
                try {
                    T item = mapper.apply(new RowReader(row, formatter));
                    if (validator != null && item != null) {
                        Set<ConstraintViolation<T>> violations = validator.validate(item);
                        if (!violations.isEmpty()) {
                            for (ConstraintViolation<T> v : violations) {
                                errors.add(new RowError(excelRowNumber, v.getPropertyPath().toString(), v.getMessage()));
                            }
                            continue;
                        }
                    }
                    rows.add(item);
                } catch (RowParseException e) {
                    errors.add(new RowError(excelRowNumber, e.column, e.getMessage()));
                } catch (IllegalArgumentException e) {
                    errors.add(new RowError(excelRowNumber, "", e.getMessage()));
                }
            }
            return new ImportResult<>(List.copyOf(rows), List.copyOf(errors));
        } catch (BusinessException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, "file", "엑셀 파일을 읽을 수 없습니다.");
        }
    }

    private static void validateHeaders(Row headerRow, List<String> expected, DataFormatter formatter) {
        if (headerRow == null) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, "file", "엑셀 헤더 행이 없습니다.");
        }
        for (int i = 0; i < expected.size(); i++) {
            String actual = cellText(headerRow.getCell(i), formatter);
            if (!expected.get(i).equals(actual)) {
                throw new BusinessException(CommonErrorCode.INVALID_INPUT, "file",
                        "엑셀 헤더가 양식과 다릅니다 (%d열: 기대 '%s', 실제 '%s').".formatted(i + 1, expected.get(i), actual));
            }
        }
    }

    private static boolean isBlankRow(Row row, int colCount, DataFormatter formatter) {
        if (row == null) {
            return true;
        }
        for (int i = 0; i < colCount; i++) {
            if (!cellText(row.getCell(i), formatter).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static String cellText(Cell cell, DataFormatter formatter) {
        if (cell == null) {
            return "";
        }
        // 수식 셀은 평가 대신 캐시된 결과 타입만 안전하게 읽는다
        if (cell.getCellType() == CellType.FORMULA) {
            return switch (cell.getCachedFormulaResultType()) {
                case STRING -> cell.getStringCellValue().trim();
                case NUMERIC -> BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
                case BOOLEAN -> Boolean.toString(cell.getBooleanCellValue());
                default -> "";
            };
        }
        return formatter.formatCellValue(cell).trim();
    }

    /** 행의 각 셀을 타입별로 안전하게 읽는 헬퍼. 형식이 틀리면 행 단위 오류로 수집된다. */
    private static byte[] readLimited(InputStream in) throws IOException {
        byte[] bytes = in.readNBytes((int) MAX_FILE_BYTES + 1);
        if (bytes.length > MAX_FILE_BYTES) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT,
                    "엑셀 파일은 %dMB까지 가져올 수 있습니다.".formatted(MAX_FILE_BYTES / 1024 / 1024));
        }
        return bytes;
    }

    public static final class RowReader {

        private final Row row;
        private final DataFormatter formatter;

        RowReader(Row row, DataFormatter formatter) {
            this.row = row;
            this.formatter = formatter;
        }

        public String string(int col) {
            String text = cellText(row.getCell(col), formatter);
            return text.isEmpty() ? null : text;
        }

        public String requiredString(int col, String label) {
            String text = string(col);
            if (text == null) {
                throw new RowParseException(label, label + "은(는) 필수입니다.");
            }
            return text;
        }

        public Integer integer(int col, String label) {
            BigDecimal dec = decimal(col, label);
            if (dec == null) {
                return null;
            }
            try {
                return dec.intValueExact();
            } catch (ArithmeticException e) {
                throw new RowParseException(label, label + "은(는) 정수여야 합니다.");
            }
        }

        public Long longVal(int col, String label) {
            BigDecimal dec = decimal(col, label);
            if (dec == null) {
                return null;
            }
            try {
                return dec.longValueExact();
            } catch (ArithmeticException e) {
                throw new RowParseException(label, label + "은(는) 정수여야 합니다.");
            }
        }

        public BigDecimal decimal(int col, String label) {
            Cell cell = row.getCell(col);
            if (cell == null || cell.getCellType() == CellType.BLANK) {
                return null;
            }
            if (cell.getCellType() == CellType.NUMERIC && !DateUtil.isCellDateFormatted(cell)) {
                return BigDecimal.valueOf(cell.getNumericCellValue());
            }
            String text = string(col);
            if (text == null) {
                return null;
            }
            try {
                return new BigDecimal(text.replace(",", ""));
            } catch (NumberFormatException e) {
                throw new RowParseException(label, label + "은(는) 숫자 형식이어야 합니다.");
            }
        }

        public LocalDate localDate(int col, String label) {
            Cell cell = row.getCell(col);
            if (cell == null || cell.getCellType() == CellType.BLANK) {
                return null;
            }
            if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
                return cell.getLocalDateTimeCellValue().toLocalDate();
            }
            String text = string(col);
            if (text == null) {
                return null;
            }
            try {
                return LocalDate.parse(text);
            } catch (DateTimeParseException e) {
                throw new RowParseException(label, label + "은(는) yyyy-MM-dd 형식이어야 합니다.");
            }
        }
    }

    private static final class RowParseException extends RuntimeException {
        private final String column;

        RowParseException(String column, String message) {
            super(message);
            this.column = column;
        }
    }
}
