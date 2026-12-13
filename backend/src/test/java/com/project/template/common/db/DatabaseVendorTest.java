package com.project.template.common.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DatabaseVendorTest {

    @Test
    void recognizesSupportedProducts() {
        assertThat(DatabaseVendor.of("PostgreSQL")).isEqualTo(DatabaseVendor.POSTGRESQL);
        assertThat(DatabaseVendor.of("MySQL")).isEqualTo(DatabaseVendor.MYSQL);
    }

    /** 다른 DB 를 PostgreSQL 로 취급하면 pg_* 함수 오류로 늦게 실패한다 - 기동 때 이름을 밝혀 실패 */
    @Test
    void rejectsUnsupportedProductByName() {
        assertThatThrownBy(() -> DatabaseVendor.of("MariaDB"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MariaDB");
    }
}
