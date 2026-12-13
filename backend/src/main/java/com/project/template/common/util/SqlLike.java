package com.project.template.common.util;

/**
 * LIKE 검색어 이스케이프 - 입력은 글자 그대로 부분 일치 (\ % _ 를 와일드카드로 쓰지 않는다).
 * SQL 에서는 {@code ESCAPE '!'} 와 짝. MyBatis 매퍼에서는 bind 로 쓴다:
 * <pre>
 * &lt;bind name="keywordPattern" value="@com.project.template.common.util.SqlLike@escape(cond.keyword())"/&gt;
 * AND LOWER(n.title) LIKE CONCAT('%', LOWER(#{keywordPattern}), '%') ESCAPE '!'
 * </pre>
 */
public final class SqlLike {

    private SqlLike() {
    }

    public static String escape(String value) {
        return value == null ? null : value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
