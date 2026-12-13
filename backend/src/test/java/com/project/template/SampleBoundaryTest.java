package com.project.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * 샘플 경계: 공통 코드는 샘플(sample 패키지)에 의존하지 않는다.
 * make remove-samples 가 샘플 폴더와 표시 블록(# >>> sample … # <<< sample)만 지우고도 빌드가 되기 위한 전제.
 */
class SampleBoundaryTest {

    private static final Pattern SAMPLE_REFERENCE = Pattern.compile("\\.sample\\.");
    private static final Pattern SAMPLE_CONFIG = Pattern.compile("^\\s*(assistant|notice-archive):|\\.sample\\.");

    private static List<Path> files(String root, String suffix) {
        try (Stream<Path> paths = Files.walk(Path.of(root))) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(suffix))
                    .filter(path -> !path.toString().replace('\\', '/').contains("/sample/"))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> referencing(List<Path> files) {
        return files.stream()
                .filter(path -> SAMPLE_REFERENCE.matcher(read(path)).find())
                .map(Path::toString)
                .toList();
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void commonJavaDoesNotReferenceSamples() {
        List<Path> java = new ArrayList<>(files("src/main/java", ".java"));
        java.addAll(files("src/test/java", ".java"));
        assertThat(java).isNotEmpty();

        assertThat(referencing(java)).as("샘플 밖 코드가 sample 패키지를 참조").isEmpty();
    }

    @Test
    void commonMappersDoNotReferenceSamples() {
        List<Path> mappers = files("src/main/resources/mapper", ".xml");
        assertThat(mappers).isNotEmpty();
        assertThat(referencing(mappers)).isEmpty();
    }

    @Test
    void sampleConfigIsInsideMarkers() {
        List<String> outside = new ArrayList<>();
        for (String yml : List.of("application.yml", "application-local.yml")) {
            boolean inside = false;
            int lineNo = 0;
            for (String line : read(Path.of("src/main/resources", yml)).split("\n", -1)) {
                lineNo++;
                if (line.contains(">>> sample")) {
                    inside = true;
                } else if (line.contains("<<< sample")) {
                    inside = false;
                } else if (!inside && SAMPLE_CONFIG.matcher(line).find()) {
                    outside.add(yml + ":" + lineNo + " " + line.strip());
                }
            }
            assertThat(inside).as(yml + " 에 닫히지 않은 >>> sample 마커가 있음").isFalse();
        }
        assertThat(outside).as("샘플 설정은 # >>> sample … # <<< sample 안에").isEmpty();
    }
}
