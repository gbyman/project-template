package com.project.template.common.audit.archive;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import com.project.template.common.audit.AuditChain;
import com.project.template.common.audit.AuditLogEntry;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.SerializationFeature;

/** 파일 첫 줄은 범위와 마지막 해시, 이어지는 줄은 원본 감사 로그 행이다. */
final class DirectoryAuditArchiveStore implements AuditArchiveStore {

    private static final Pattern ARCHIVE_FILE = Pattern.compile("audit-[0-9]{19}-[0-9]{19}\\.jsonl");

    private final Path directory;
    private final Linker linker;
    private final AuditChain chain;
    private final ObjectReader rangeReader;
    private final ObjectReader rowReader;
    private final ObjectWriter jsonLine;

    DirectoryAuditArchiveStore(Path directory, ObjectMapper mapper, AuditChain chain) throws IOException {
        this(directory, mapper, chain, Files::createLink);
    }

    /** linker: 완성된 임시 파일을 대상 이름으로 노출 (기본 하드 링크). 테스트에서 하드 링크 없는 저장소를 흉내 낸다 */
    DirectoryAuditArchiveStore(Path directory, ObjectMapper mapper, AuditChain chain, Linker linker) throws IOException {
        this.linker = linker;
        this.directory = Files.createDirectories(directory);
        this.chain = chain;
        this.rangeReader = mapper.readerFor(Range.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.rowReader = mapper.readerFor(AuditLogEntry.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.jsonLine = mapper.writer().without(SerializationFeature.INDENT_OUTPUT);
    }

    @Override
    public Optional<Range> latest() throws IOException {
        Path latest;
        try (var paths = Files.list(directory)) {
            // 정상 실행에서는 먼저 게시된 범위가 나중 범위의 첫 id보다 항상 작다.
            latest = paths.filter(path -> ARCHIVE_FILE.matcher(path.getFileName().toString()).matches())
                    .max(Comparator.comparing(path -> path.getFileName().toString())).orElse(null);
        }
        if (latest == null) {
            return Optional.empty();
        }
        if (!Files.isRegularFile(latest, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("감사 로그 보관 파일이 일반 파일이 아닙니다: " + latest.getFileName());
        }
        try (var reader = Files.newBufferedReader(latest, StandardCharsets.UTF_8)) {
            String metadata = reader.readLine();
            if (metadata == null) {
                throw new IOException("감사 로그 보관 파일에 범위 정보가 없습니다: " + latest.getFileName());
            }
            Range range = rangeReader.readValue(metadata);
            if (range == null || !fileName(range).equals(latest.getFileName().toString())) {
                throw new IOException("감사 로그 보관 파일 이름과 범위가 일치하지 않습니다: " + latest.getFileName());
            }
            verifyBody(reader, range, latest);
            return Optional.of(range);
        } catch (JacksonException e) {
            // JSON 파싱 오류에 감사 로그 본문이 노출되지 않게 파일명만 기록한다.
            throw new IOException("감사 로그 보관 파일의 JSONL 형식이 올바르지 않습니다: " + latest.getFileName());
        }
    }

    private void verifyBody(BufferedReader reader, Range range, Path file) throws IOException {
        long lastId = 0;
        String lastHash = null;
        String line;
        while ((line = reader.readLine()) != null) {
            AuditLogEntry row = rowReader.readValue(line);
            // 롤백 등으로 ID에 빈 번호가 생길 수 있으므로 누락은 ID 범위와 HMAC 연결로 검사한다.
            if (row == null || row.id() == null || row.id() <= lastId || row.id() > range.lastId()
                    || (lastId == 0 && row.id() != range.firstId())
                    || (lastHash != null && !lastHash.equals(row.prevHash()))
                    || !chain.hash(row).equals(row.hash())) {
                throw invalidBody(file);
            }
            lastId = row.id();
            lastHash = row.hash();
        }
        if (lastId != range.lastId() || !range.lastHash().equals(lastHash)) {
            throw invalidBody(file);
        }
    }

    private static IOException invalidBody(Path file) {
        return new IOException("감사 로그 보관 파일의 본문 범위 또는 HMAC 체인이 일치하지 않습니다: " + file.getFileName());
    }

    @Override
    public void publish(Range range, List<AuditLogEntry> rows) throws IOException {
        Path target = directory.resolve(fileName(range));
        Path temporary = Files.createTempFile(directory, ".audit-", ".tmp");
        try {
            try (var out = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                out.write(jsonLine.writeValueAsString(range));
                out.write('\n');
                for (AuditLogEntry row : rows) {
                    out.write(jsonLine.writeValueAsString(row));
                    out.write('\n');
                }
            }
            try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            try {
                expose(target, temporary);
            } catch (FileAlreadyExistsException e) {
                if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || Files.mismatch(target, temporary) != -1) {
                    throw new IOException("이미 게시된 감사 로그 파일과 내용이 다릅니다: " + target.getFileName());
                }
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * 같은 디렉터리에서 완성된 파일만 노출하며 기존 파일을 덮어쓰지 않는다. 하드 링크가 원자적이라 먼저 쓰고,
     * 하드 링크를 지원하지 않는 저장소(SMB·일부 NAS)에서는 덮어쓰지 않는 이동(rename)으로 대신한다.
     */
    private void expose(Path target, Path temporary) throws IOException {
        try {
            linker.link(target, temporary);
        } catch (FileAlreadyExistsException e) {
            throw e;
        } catch (UnsupportedOperationException | FileSystemException e) {
            Files.move(temporary, target);   // 대상이 있으면 FileAlreadyExistsException
        }
    }

    @FunctionalInterface
    interface Linker {
        void link(Path target, Path existing) throws IOException;
    }

    private static String fileName(Range range) {
        return String.format(Locale.ROOT, "audit-%019d-%019d.jsonl", range.firstId(), range.lastId());
    }
}
