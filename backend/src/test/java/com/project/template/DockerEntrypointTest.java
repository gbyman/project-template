package com.project.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * backend/docker-entrypoint.sh 검증. java 대신 받은 인자와 환경변수를 출력하는 가짜 실행 파일을 PATH 에 둔다.
 * <ul>
 *   <li>local 프로필: 빈 JWT_SECRET / AES_KEY 는 미설정으로 → application-local.yml 샘플 키 사용</li>
 *   <li>그 외(prod, 빈 프로필): 건드리지 않음 → 키 누락 시 시작 실패(fail-fast) 유지</li>
 * </ul>
 */
@DisabledOnOs(OS.WINDOWS)
class DockerEntrypointTest {

    private static final Path SCRIPT = Path.of("docker-entrypoint.sh");

    private static final String FAKE_JAVA = """
            #!/bin/sh
            for a in "$@"; do echo "arg:$a"; done
            for v in JWT_SECRET AES_KEY; do
                if eval "[ \\"\\${$v+set}\\" = set ]"; then eval "echo \\"env:$v=\\${$v}\\""; else echo "env:$v=<unset>"; fi
            done
            """;

    @TempDir
    Path bin;

    @Test
    void localProfile_blankSecretsAreUnset() throws Exception {
        List<String> out = run(Map.of("SPRING_PROFILES_ACTIVE", "local", "JWT_SECRET", "", "AES_KEY", ""));

        assertThat(out).contains("env:JWT_SECRET=<unset>", "env:AES_KEY=<unset>");
    }

    @Test
    void localProfile_setSecretsAreKept() throws Exception {
        List<String> out = run(Map.of("SPRING_PROFILES_ACTIVE", "local", "JWT_SECRET", "jwt-key", "AES_KEY", "aes-key"));

        assertThat(out).contains("env:JWT_SECRET=jwt-key", "env:AES_KEY=aes-key");
    }

    @Test
    void prodProfile_blankSecretsStayBlank_soStartupFailsFast() throws Exception {
        List<String> out = run(Map.of("SPRING_PROFILES_ACTIVE", "prod", "JWT_SECRET", "", "AES_KEY", ""));

        assertThat(out).contains("env:JWT_SECRET=", "env:AES_KEY=");
    }

    /** 배포 설정 실수로 프로필까지 비면 default(local) 로 떨어진다 → 샘플 키로 시작하면 안 된다 */
    @Test
    void blankProfile_blankSecretsStayBlank_soLocalSampleKeysAreNotUsed() throws Exception {
        List<String> out = run(Map.of("SPRING_PROFILES_ACTIVE", "", "JWT_SECRET", "", "AES_KEY", ""));

        assertThat(out).contains("env:JWT_SECRET=", "env:AES_KEY=");
    }

    /** 다른 환경변수 값 안의 "JWT_SECRET=" 줄 때문에 설정된 키가 지워지면 안 된다 */
    @Test
    void multilineValueContainingSecretName_doesNotUnsetRealSecret() throws Exception {
        List<String> out = run(Map.of("SPRING_PROFILES_ACTIVE", "local", "JWT_SECRET", "jwt-key", "AES_KEY", "aes-key",
                "SPRING_APPLICATION_JSON", "{\n\"x\": 1}\nJWT_SECRET=\nAES_KEY="));

        assertThat(out).contains("env:JWT_SECRET=jwt-key", "env:AES_KEY=aes-key");
    }

    @Test
    void javaOptsAreSplitIntoArgs_withoutFilenameExpansion() throws Exception {
        Files.createFile(bin.resolve("match-me.txt"));

        List<String> out = run(Map.of("SPRING_PROFILES_ACTIVE", "prod", "JAVA_OPTS", "-Xmx1g *.txt"));

        assertThat(out).containsSubsequence("arg:-Xmx1g", "arg:*.txt", "arg:-jar", "arg:app.jar");
        assertThat(out).doesNotContain("arg:match-me.txt");
    }

    private List<String> run(Map<String, String> env) throws IOException, InterruptedException {
        Path java = bin.resolve("java");
        Files.writeString(java, FAKE_JAVA);
        Files.setPosixFilePermissions(java, PosixFilePermissions.fromString("rwxr-xr-x"));

        ProcessBuilder pb = new ProcessBuilder("sh", SCRIPT.toAbsolutePath().toString())
                .directory(bin.toFile())   // 파일명 확장이 일어나면 이 폴더의 파일과 매칭된다
                .redirectErrorStream(true);
        pb.environment().clear();
        pb.environment().put("PATH", bin + ":/usr/bin:/bin");
        pb.environment().putAll(env);
        Process p = pb.start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(p.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(p.exitValue()).as(output).isZero();
        return output.lines().toList();
    }
}
