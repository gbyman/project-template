package com.project.template.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** MySQL: binlog 가 켜진 서버에서 감사 로그 트리거(V6)를 만들 수 없으면 마이그레이션 전에 이유를 밝혀 멈춘다 */
class MySqlMigrationPreflightTest {

    @Test
    void blocksWhenTriggerCannotBeCreated() {
        assertThat(MySqlMigrationPreflight.problem(false, true, false, false))
                .hasValueSatisfying(m -> assertThat(m).contains("log_bin_trust_function_creators"));
    }

    @Test
    void allowsWhenAnyConditionMakesTriggerCreatable() {
        assertThat(MySqlMigrationPreflight.problem(true, true, false, false)).isEmpty();   // 이미 만들어짐
        assertThat(MySqlMigrationPreflight.problem(false, false, false, false)).isEmpty(); // binlog 꺼짐
        assertThat(MySqlMigrationPreflight.problem(false, true, true, false)).isEmpty();   // trust 켜짐
        assertThat(MySqlMigrationPreflight.problem(false, true, false, true)).isEmpty();   // SUPER 권한
    }
}
