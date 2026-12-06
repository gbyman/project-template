package com.project.template.common.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.io.Resource;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.ResponseEntity;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * 컨벤션 강제: 모든 API 는 {@code ApiResponse<T>} 를 반환한다 (프론트 client.ts 가 이 형식을 전제로 동작).
 *
 * <p>예외로 허용하는 바이너리 응답 (파일/엑셀 다운로드):
 * <ul>
 *   <li>{@code ResponseEntity<Resource | StreamingResponseBody | byte[]>}</li>
 *   <li>{@code void} + {@code HttpServletResponse} 파라미터 (OutputStream 에 직접 쓰는 스트리밍)</li>
 *   <li>{@code SseEmitter} — 스트림 응답 (SseStream.stream(...))</li>
 * </ul>
 * 헤더/상태를 직접 지정해야 하면 {@code ResponseEntity<ApiResponse<T>>} 도 허용.
 */
class ControllerResponseConventionTest {

    private static final String BASE_PACKAGE = "com.project.template";
    private static final Set<Class<?>> BINARY_BODY_TYPES = Set.of(Resource.class, StreamingResponseBody.class, byte[].class);

    private static List<Method> handlerMethods() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        return scanner.findCandidateComponents(BASE_PACKAGE).stream()
                .map(bean -> ClassUtils.resolveClassName(bean.getBeanClassName(), null))
                .flatMap(controller -> Arrays.stream(controller.getDeclaredMethods()))
                .filter(method -> AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class))
                .toList();
    }

    @Test
    void scannerFindsHandlerMethods() {
        // 스캔이 조용히 0건이 되어 아래 검사가 항상 통과하는 것을 방지
        assertThat(handlerMethods()).hasSizeGreaterThan(10);
    }

    @Test
    void everyHandlerReturnsApiResponse() {
        List<String> violations = handlerMethods().stream()
                .filter(method -> !isAllowed(method))
                .map(method -> method.getDeclaringClass().getSimpleName() + "#" + method.getName()
                        + " → " + method.getGenericReturnType().getTypeName())
                .toList();

        assertThat(violations)
                .as("ApiResponse<T> 로 반환하세요: return ok(data); (import static ...ApiResponse.ok)")
                .isEmpty();
    }

    private static boolean isAllowed(Method method) {
        Class<?> returnType = method.getReturnType();
        if (returnType == ApiResponse.class || returnType == SseEmitter.class) {
            return true;
        }
        if (returnType == void.class) {
            return Arrays.asList(method.getParameterTypes()).contains(HttpServletResponse.class);
        }
        if (returnType == ResponseEntity.class) {
            Type body = bodyType(method.getGenericReturnType());
            Class<?> bodyClass = body instanceof ParameterizedType p ? (Class<?>) p.getRawType()
                    : body instanceof Class<?> c ? c : Object.class;
            return bodyClass == ApiResponse.class || BINARY_BODY_TYPES.contains(bodyClass);
        }
        return false;
    }

    private static Type bodyType(Type responseEntityType) {
        return responseEntityType instanceof ParameterizedType p ? p.getActualTypeArguments()[0] : Object.class;
    }
}
