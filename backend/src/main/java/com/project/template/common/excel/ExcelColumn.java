package com.project.template.common.excel;

import java.util.function.Function;

/**
 * 엑셀 컬럼 정의.
 * <pre>
 * List.of(
 *   ExcelColumn.of("번호", OrderRow::id, 10),
 *   ExcelColumn.of("제목", OrderRow::title, 50),
 *   ExcelColumn.of("작성일", OrderRow::createdAt, 20))
 * </pre>
 * @param width 컬럼 너비(글자 수 기준)
 */
public record ExcelColumn<T>(String header, Function<T, Object> extractor, int width) {

    public static <T> ExcelColumn<T> of(String header, Function<T, Object> extractor, int width) {
        return new ExcelColumn<>(header, extractor, width);
    }

    public static <T> ExcelColumn<T> of(String header, Function<T, Object> extractor) {
        return new ExcelColumn<>(header, extractor, 15);
    }
}
