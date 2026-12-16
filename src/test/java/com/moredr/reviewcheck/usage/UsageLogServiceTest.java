package com.moredr.reviewcheck.usage;

import com.moredr.reviewcheck.interview.InterviewException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** DB 대신 메모리 가짜 매퍼로 이메일별 한도 규칙을 확인한다. */
class UsageLogServiceTest {

    private static final Clock FIXED = Clock.fixed(Instant.parse("2001-01-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

    static class FakeMapper implements UsageLogMapper {
        final List<UsageLog> rows = new ArrayList<>();
        LocalDateTime lastSince;
        boolean down;

        @Override
        public void insert(UsageLog usageLog) {
            if (down) throw new DataAccessResourceFailureException("db down");
            rows.add(usageLog);
        }

        @Override
        public int countSince(String email, String action, LocalDateTime since) {
            if (down) throw new DataAccessResourceFailureException("db down");
            lastSince = since;
            return (int) rows.stream().filter(r -> r.getEmail().equals(email) && r.getAction().equals(action)).count();
        }
    }

    @Test
    void blocksAfterDailyLimitPerEmail() {
        FakeMapper mapper = new FakeMapper();
        UsageLogService service = new UsageLogService(mapper, 2, FIXED);

        service.checkEmailLimit("A@Example.com");
        service.recordInterviewStart("A@Example.com", "1.1.1.1", "https://github.com/a/b");
        service.recordInterviewStart("a@example.com", "1.1.1.1", "https://github.com/a/b");

        assertThrows(InterviewException.class, () -> service.checkEmailLimit("a@example.com"));
        assertDoesNotThrow(() -> service.checkEmailLimit("other@example.com"));
        assertEquals("a@example.com", mapper.rows.get(0).getEmail());
        assertEquals(UsageLog.INTERVIEW_START, mapper.rows.get(0).getAction());
        // 서울 기준 오늘 0시부터 센다
        assertEquals(LocalDateTime.of(2001, 1, 1, 0, 0), mapper.lastSince);
    }

    @Test
    void failsClosedOnCheckButNotOnRecord() {
        FakeMapper mapper = new FakeMapper();
        mapper.down = true;
        UsageLogService service = new UsageLogService(mapper, 5, FIXED);

        assertThrows(InterviewException.class, () -> service.checkEmailLimit("a@example.com"));
        assertDoesNotThrow(() -> service.recordInterviewStart("a@example.com", "1.1.1.1", "x"));
    }
}
