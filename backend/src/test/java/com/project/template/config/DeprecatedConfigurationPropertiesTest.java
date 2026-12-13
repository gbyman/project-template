package com.project.template.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * application*.yml 이 사용 중단된 Spring 설정 키를 쓰지 않는지 검사한다.
 * 사용 중단 키는 경고만 남기거나(제거 예정) 아예 적용되지 않으므로(level=error) 설정이 조용히 무시될 수 있다.
 * 기준은 classpath 의 jar 에 들어 있는 설정 메타데이터 - 의존성을 올리면 새로 사용 중단된 키도 여기서 걸린다.
 */
class DeprecatedConfigurationPropertiesTest {

    private final PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();

    @Test
    void applicationYamlUsesNoDeprecatedProperties() throws IOException {
        Map<String, String> deprecated = deprecatedProperties();
        assertThat(deprecated).as("설정 메타데이터를 읽지 못함").isNotEmpty();

        List<String> found = new ArrayList<>();
        for (Resource yml : resolver.getResources("classpath*:application*.yml")) {
            YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
            yaml.setResources(yml);
            Properties props = yaml.getObject();
            for (String key : props.stringPropertyNames()) {
                String name = canonical(key);
                if (deprecated.containsKey(name)) {
                    found.add("%s: %s -> %s".formatted(yml.getFilename(), key, deprecated.get(name)));
                }
            }
        }
        assertThat(found).as("사용 중단 설정 키 (-> 대체 키)").isEmpty();
    }

    /** 사용 중단 키 이름 -> 대체 키 (없으면 "(대체 없음)") */
    private Map<String, String> deprecatedProperties() throws IOException {
        JsonMapper json = JsonMapper.builder().build();
        Map<String, String> deprecated = new HashMap<>();
        for (Resource metadata : resolver.getResources("classpath*:META-INF/*spring-configuration-metadata.json")) {
            try (InputStream in = metadata.getInputStream()) {
                for (JsonNode property : json.readTree(in).path("properties")) {
                    if (property.has("deprecation") || property.path("deprecated").asBoolean(false)) {
                        String replacement = property.path("deprecation").path("replacement").asString("");
                        deprecated.put(property.path("name").asString(""), replacement.isEmpty() ? "(대체 없음)" : replacement);
                    }
                }
            }
        }
        return deprecated;
    }

    /** relaxed binding 표기(camelCase, 목록 index)를 메타데이터의 kebab-case 이름으로 맞춘다 */
    private static String canonical(String key) {
        return key.replaceAll("\\[\\d+]", "").replaceAll("([a-z0-9])([A-Z])", "$1-$2").toLowerCase();
    }
}
