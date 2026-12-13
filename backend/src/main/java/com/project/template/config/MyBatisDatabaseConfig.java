package com.project.template.config;

import com.project.template.common.db.DatabaseVendor;
import java.sql.Connection;
import java.sql.SQLException;
import org.apache.ibatis.mapping.DatabaseIdProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MyBatisDatabaseConfig {

    /** mapper 의 {@code databaseId} = {@link DatabaseVendor#productName()}. 지원하지 않는 DB 는 기동 때 실패한다 */
    @Bean
    DatabaseIdProvider databaseIdProvider() {
        return dataSource -> {
            try (Connection connection = dataSource.getConnection()) {
                return DatabaseVendor.of(connection.getMetaData().getDatabaseProductName()).productName();
            } catch (SQLException e) {
                throw new IllegalStateException("DB 종류를 확인할 수 없습니다", e);
            }
        };
    }
}
