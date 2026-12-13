package com.project.template.common.convention;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.project.template.config.properties.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

/**
 * 컨벤션 강제 (CLAUDE.md): 설정값은 {@code AppProperties}({@code app.*}) 한곳에 모은다.
 * 샘플(remove-samples 로 지우는 코드)은 공통 코드가 샘플에 의존하지 않도록 자기 설정 클래스를 둘 수 있다.
 */
class ConfigurationPropertiesConventionTest {

    @Test
    void onlyAppPropertiesBindsConfiguration() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(ConfigurationProperties.class));
        List<String> found = scanner.findCandidateComponents("com.project.template").stream()
                .map(bean -> bean.getBeanClassName())
                .toList();
        assertThat(found).contains(AppProperties.class.getName());
        List<String> others = found.stream()
                .filter(name -> !name.equals(AppProperties.class.getName()))
                .filter(name -> !List.of(name.split("\\.")).contains("sample"))   // 샘플 패키지 (remove-samples 대상)
                .toList();
        assertThat(others).as("AppProperties 밖의 @ConfigurationProperties").isEmpty();
    }
}
