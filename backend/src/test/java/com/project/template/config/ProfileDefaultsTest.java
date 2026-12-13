package com.project.template.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

/**
 * 프로필 없이 실행하면 local(고정 JWT·암호화 키, 샘플 계정)로 뜨면 안 된다 - 필수 설정이 없어 기동이 실패해야 한다.
 * 개발 실행(make be = bootRun)은 SPRING_PROFILES_ACTIVE 가 없으면 local 을 켠다 (build.gradle.kts).
 */
class ProfileDefaultsTest {

    @Test
    void noDefaultProfile() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        assertThat(yaml.getObject()).doesNotContainKey("spring.profiles.default");
    }
}
