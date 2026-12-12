package com.project.template.common.convention;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ClassUtils;

/**
 * 컨벤션 강제 (CLAUDE.md): 트랜잭션을 쓰는 서비스는 클래스에 {@code @Transactional(readOnly = true)} 를 기본으로 두고
 * 쓰기 메서드에만 {@code @Transactional} 을 붙인다 - 나중에 추가한 조회 메서드가 조용히 읽기·쓰기 트랜잭션을 열지 않게.
 */
class ServiceTransactionConventionTest {

    private static List<Class<?>> services() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Service.class));
        return scanner.findCandidateComponents("com.project.template").stream()
                .<Class<?>>map(bean -> ClassUtils.resolveClassName(bean.getBeanClassName(), null))
                .toList();
    }

    private static boolean usesTransactions(Class<?> service) {
        return AnnotatedElementUtils.hasAnnotation(service, Transactional.class)
                || Arrays.stream(service.getDeclaredMethods())
                        .anyMatch(m -> AnnotatedElementUtils.hasAnnotation(m, Transactional.class));
    }

    @Test
    void scannerFindsServices() {
        assertThat(services()).hasSizeGreaterThan(5);
    }

    @Test
    void transactionalServicesDefaultToReadOnly() {
        List<String> violations = services().stream()
                .filter(ServiceTransactionConventionTest::usesTransactions)
                .filter(service -> {
                    Transactional classLevel = AnnotatedElementUtils.findMergedAnnotation(service, Transactional.class);
                    return classLevel == null || !classLevel.readOnly();
                })
                .map(Class::getName)
                .toList();
        assertThat(violations).as("클래스에 @Transactional(readOnly = true) 가 없는 서비스").isEmpty();
    }
}
