package com.project.template.common.audit;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

import com.project.template.common.api.PageQuery;
import com.project.template.common.api.PageResponse;
import com.project.template.common.audit.dto.AuditLogDtos.AuditLogQuery;
import com.project.template.common.audit.dto.AuditLogDtos.AuditLogRow;
import com.project.template.common.audit.dto.AuditLogDtos.AuditLogSearch;
import com.project.template.common.audit.dto.AuditLogDtos.AuditVerifyResult;
import com.project.template.common.audit.mapper.AuditLogMapper;
import com.project.template.common.audit.mapper.AuditLogMapper.IdRange;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.DateTimeUtils;
import com.project.template.common.util.SqlLike;
import com.project.template.common.util.Texts;
import com.project.template.security.ActiveAdminGuard;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.cursor.Cursor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 감사 로그 조회 · 무결성 확인 (MyBatis) */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditLogQueryService {

    static final int DEFAULT_DAYS = 7;
    static final int MAX_VERIFY_DAYS = 31;

    private final AuditLogMapper mapper;
    private final AuditChain chain;
    private final ActiveAdminGuard activeAdminGuard;

    public PageResponse<AuditLogRow> search(AuditLogSearch cond, PageQuery page) {
        activeAdminGuard.require();   // 접속기록에는 아이디·IP 가 있다 - 강등·사용 중지된 관리자의 남은 토큰 거부
        AuditLogQuery query = new AuditLogQuery(
                DateTimeUtils.startOfDay(fromOrDefault(cond.from())), DateTimeUtils.startOfDay(toOrDefault(cond.toExclusive())),
                Texts.stripToNull(cond.actor()), Texts.stripToNull(cond.action()),
                cond.result() == null ? null : cond.result().name(), likePattern(cond.target()));
        List<AuditLogRow> rows = mapper.search(query, page.offset(), page.size());
        return PageResponse.of(rows, page, () -> mapper.count(query));
    }

    /**
     * 기간 안 행을 id 순으로 다시 계산해 대조한다. 첫 행의 prev_hash 는 바로 앞 행(기간 밖)의 hash 와 대조하므로
     * 기간 경계 앞의 삭제도 드러난다. 기간은 1~31일.
     */
    public AuditVerifyResult verify(LocalDate from, LocalDate toExclusive) {
        LocalDate start = fromOrDefault(from);
        LocalDate end = toOrDefault(toExclusive);
        long days = DateTimeUtils.daysBetween(start, end);
        if (days <= 0) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, "toExclusive",
                    "무결성 확인 기간은 최소 하루여야 합니다. 시작일과 종료일을 확인하세요.");
        }
        if (days > MAX_VERIFY_DAYS) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, "toExclusive",
                    "무결성 확인 기간은 %d일 이내여야 합니다.".formatted(MAX_VERIFY_DAYS));
        }
        return verifyRange(mapper.idRange(DateTimeUtils.startOfDay(start), DateTimeUtils.startOfDay(end)));
    }

    /** 격리된 복원 DB의 전체 체인 확인. 화면 조회의 31일 제한과 별도로 사용한다. */
    public AuditVerifyResult verifyAll() {
        return verifyRange(mapper.allIdRange());
    }

    private AuditVerifyResult verifyRange(IdRange range) {
        if (range == null || range.minId() == null) {
            return new AuditVerifyResult(0, true, null);
        }
        String before = mapper.hashBefore(range.minId());
        String expectedPrev = before == null ? AuditChain.GENESIS : before;
        long checked = 0;
        try (Cursor<AuditLogEntry> rows = mapper.streamRange(range.minId(), range.maxId())) {
            for (AuditLogEntry row : rows) {
                checked++;
                if (!expectedPrev.equals(row.prevHash()) || !chain.hash(row).equals(row.hash())) {
                    return new AuditVerifyResult(checked, false, row.id());
                }
                expectedPrev = row.hash();
            }
        } catch (IOException e) {
            throw new BusinessException(CommonErrorCode.INTERNAL_ERROR, e);
        }
        return new AuditVerifyResult(checked, true, null);
    }

    private static LocalDate fromOrDefault(LocalDate from) {
        return from != null ? from : DateTimeUtils.today().minusDays(DEFAULT_DAYS - 1L);
    }

    private static LocalDate toOrDefault(LocalDate toExclusive) {
        return toExclusive != null ? toExclusive : DateTimeUtils.today().plusDays(1);
    }

    /** LIKE 특수문자(\ % _)를 이스케이프 - 입력은 글자 그대로 부분 일치 */
    static String likePattern(String target) {
        String value = Texts.stripToNull(target);
        if (value == null) {
            return null;
        }
        return SqlLike.escape(value);
    }
}
