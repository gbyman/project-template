package com.project.template.common.convention;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.MethodMetadata;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.core.type.classreading.MetadataReader;

/**
 * 컨벤션 강제: {@code @SchedulerLock} 에는 {@code lockAtLeastFor} 를 둔다.
 * 할 일이 없어 몇 ms 만에 끝나면 잠금이 바로 풀려, 같은 시각에 조금 늦게 깨어난 다른 인스턴스가 한 번 더 실행한다.
 * <p>컴포넌트 스캐너는 {@code @ConditionalOnProperty} 를 평가해 꺼진 스케줄러를 빼므로, 클래스 파일 메타데이터를 직접 읽는다.
 */
class SchedulerLockConventionTest {

    @Test
    void everySchedulerLockHoldsAtLeastForAWhile() throws IOException {
        var resolver = new PathMatchingResourcePatternResolver();
        var readers = new CachingMetadataReaderFactory(resolver);
        List<String> locked = new ArrayList<>();
        for (Resource resource : resolver.getResources("classpath*:com/project/template/**/*.class")) {
            MetadataReader reader = readers.getMetadataReader(resource);
            for (MethodMetadata method : reader.getAnnotationMetadata().getAnnotatedMethods(SchedulerLock.class.getName())) {
                Object atLeast = method.getAnnotationAttributes(SchedulerLock.class.getName()).get("lockAtLeastFor");
                locked.add(method.getDeclaringClassName() + "#" + method.getMethodName() + "=" + atLeast);
            }
        }

        assertThat(locked).as("@SchedulerLock 메서드").hasSizeGreaterThanOrEqualTo(2);
        assertThat(locked).as("lockAtLeastFor 가 빈 @SchedulerLock").noneMatch(entry -> entry.endsWith("="));
    }
}
