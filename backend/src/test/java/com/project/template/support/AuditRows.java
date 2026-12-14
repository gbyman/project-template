package com.project.template.support;

import java.util.List;
import java.util.Map;

import com.project.template.common.util.SqlLike;
import org.springframework.jdbc.core.JdbcTemplate;

/** 감사 로그 테스트 조회 - 테스트끼리 DB 를 공유하므로 행위 + 행위자/대상으로 가장 최근 행을 찾는다 */
public final class AuditRows {

    private AuditRows() {
    }

    /** 행위 + 행위자의 가장 최근 행 (없으면 null) */
    public static Map<String, Object> latest(JdbcTemplate jdbc, String action, String actorLoginId) {
        return first(jdbc.queryForList(
"SELECT * FROM audit_log WHERE action = ? AND actor_login_id = ? ORDER BY id DESC " + firstRowClause(),
                action, actorLoginId));
    }

    /** 행위 + 대상의 가장 최근 행 (없으면 null) */
    public static Map<String, Object> latestByTarget(JdbcTemplate jdbc, String action, String targetIds) {
        return first(jdbc.queryForList(
                "SELECT * FROM audit_log WHERE action = ? AND target_ids LIKE ? ESCAPE '!' ORDER BY id DESC " + firstRowClause(),
                action, SqlLike.escape(targetIds)));
    }

    public static long count(JdbcTemplate jdbc) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Long.class);
        return count == null ? 0 : count;
    }

    private static String firstRowClause() {
        return Boolean.getBoolean("test.oracle") ? "FETCH FIRST 1 ROWS ONLY" : "LIMIT 1";
    }

    private static Map<String, Object> first(List<Map<String, Object>> rows) {
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
