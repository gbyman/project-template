package com.project.template.common.backup;

import java.io.IOException;
import java.io.OutputStream;

import com.project.template.common.audit.AuditLogQueryService;
import com.project.template.common.crypto.AesGcmCipher;
import com.project.template.common.file.FileStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class BackupCheckService {

    private final JdbcTemplate jdbc;
    private final FileStorage fileStorage;
    private final AesGcmCipher cipher;
    private final AuditLogQueryService auditLogs;

    @Transactional(readOnly = true)
    public Result verify() {
        long attachments = scan("SELECT id, storage_key, size_bytes FROM attachment", row -> {
            long id = row.getLong("id");
            long size = row.getLong("size_bytes");
            try (var stream = fileStorage.load(row.getString("storage_key")).getInputStream()) {
                if (stream.transferTo(OutputStream.nullOutputStream()) == size) {
                    return;
                }
            } catch (IOException | RuntimeException e) {
                throw new VerificationException("첨부파일을 읽을 수 없습니다 (id=" + id + ")");
            }
            throw new VerificationException("첨부파일 크기가 메타데이터와 다릅니다 (id=" + id + ")");
        });
        long encryptedValues = scan("SELECT id, phone FROM users WHERE phone IS NOT NULL", row -> {
            try {
                cipher.decrypt(row.getString("phone"));
            } catch (RuntimeException e) {
                throw new VerificationException("사용자 암호화 컬럼 복호화 실패 (id=" + row.getLong("id") + ")");
            }
        });
        var audit = auditLogs.verifyAll();
        if (!audit.valid()) {
            throw new VerificationException("감사 로그 HMAC 검증 실패 (id=" + audit.firstBrokenId() + ")");
        }
        return new Result(attachments, encryptedValues, audit.checked());
    }

    private long scan(String sql, RowCallbackHandler check) {
        return jdbc.query(connection -> {
            var statement = connection.prepareStatement(sql);
            statement.setFetchSize(500);
            return statement;
        }, rows -> {
            long count = 0;
            while (rows.next()) {
                check.processRow(rows);
                count++;
            }
            return count;
        });
    }

    record Result(long attachments, long encryptedValues, long auditRows) {
    }

    static final class VerificationException extends RuntimeException {
        VerificationException(String message) {
            super(message);
        }
    }
}
