package com.project.template.config;

import org.apache.ibatis.mapping.DatabaseIdProvider;
import org.apache.ibatis.mapping.VendorDatabaseIdProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MyBatisDatabaseConfig {
    @Bean
    DatabaseIdProvider databaseIdProvider() {
        return new VendorDatabaseIdProvider();
    }
}
