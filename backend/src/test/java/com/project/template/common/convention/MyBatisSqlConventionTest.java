package com.project.template.common.convention;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * 쿼리 보안 컨벤션 강제 (MyBatis XML):
 * <ul>
 *   <li>{@code ${}} 치환은 화이트리스트 검증된 정렬 컬럼({@code ${sortColumn}})만 허용한다 (SQL Injection 방지)</li>
 *   <li>모든 {@code LIKE} / {@code ILIKE} 조건은 {@code ESCAPE '\'} 를 명시한다 (와일드카드 주입 방지)</li>
 *   <li>{@code SELECT *} 를 금지하고 컬럼을 명시한다 (민감 컬럼 의도치 않은 노출 · 매핑 불일치 방지)</li>
 * </ul>
 */
class MyBatisSqlConventionTest {

    private static final Set<String> ALLOWED_DOLLAR_EXPRESSIONS = Set.of("sortColumn");
    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern DOLLAR_EXPR = Pattern.compile("\\$\\{([^}]*)\\}");
    private static final Pattern LIKE_LINE = Pattern.compile("\\bI?LIKE\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ESCAPE_CLAUSE = Pattern.compile("\\bESCAPE\\s+'\\\\'", Pattern.CASE_INSENSITIVE);
    private static final Pattern SELECT_STAR = Pattern.compile("\\bSELECT\\s+\\*", Pattern.CASE_INSENSITIVE);

    @Test
    void myBatisMappersFollowSqlSecurityConventions() throws IOException {
        var resolver = new PathMatchingResourcePatternResolver();
        Resource[] resources = resolver.getResources("classpath*:mapper/**/*.xml");
        assertThat(resources).as("MyBatis 매퍼 XML").hasSizeGreaterThanOrEqualTo(3);

        List<String> disallowedDollars = new ArrayList<>();
        List<String> unescapedLikes = new ArrayList<>();
        List<String> selectStars = new ArrayList<>();

        for (Resource resource : resources) {
            String name = resource.getFilename();
            String raw = resource.getContentAsString(StandardCharsets.UTF_8);
            String stripped = XML_COMMENT.matcher(raw).replaceAll("");

            Matcher dollar = DOLLAR_EXPR.matcher(stripped);
            while (dollar.find()) {
                String expr = dollar.group(1).trim();
                if (!ALLOWED_DOLLAR_EXPRESSIONS.contains(expr)) {
                    disallowedDollars.add(name + ": ${" + expr + "}");
                }
            }

            String[] lines = stripped.split("\\R");
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                if (LIKE_LINE.matcher(line).find() && !ESCAPE_CLAUSE.matcher(line).find()) {
                    unescapedLikes.add(name + ":" + (i + 1) + " -> " + line.trim());
                }
            }

            if (SELECT_STAR.matcher(stripped).find()) {
                selectStars.add(name);
            }
        }

        assertThat(disallowedDollars)
                .as("허용되지 않은 MyBatis ${} 치환 (정렬 컬럼 ${sortColumn} 외에는 #{} 를 사용해야 합니다)")
                .isEmpty();
        assertThat(unescapedLikes)
                .as("ESCAPE '\\' 가 누락된 LIKE/ILIKE 조건 (SqlLike.escape 와 함께 사용해야 합니다)")
                .isEmpty();
        assertThat(selectStars)
                .as("SELECT * 사용 금지 (컬럼을 명시해야 합니다)")
                .isEmpty();
    }
}
