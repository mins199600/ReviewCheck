package com.moredr.reviewcheck.usage;

import com.moredr.reviewcheck.interview.InterviewException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;

/**
 * MariaDB usage_log 로 이메일별 하루 면접 시작 횟수를 제한하고, 사용 기록을 남긴다.
 *
 * - 확인(checkEmailLimit): 오늘 이 이메일로 시작한 면접 수가 한도 이상이면 거절. DB를 읽을 수 없으면 거절 (Fail-Closed).
 * - 기록(record): 면접 시작이 승인된 뒤에 한 줄 저장. 저장에 실패해도 이미 승인된 면접은 막지 않고 로그만 남긴다.
 *
 * 같은 이메일의 동시 요청은 이 클래스가 아니라 인증 코드가 막는다.
 * 이메일당 코드는 하나뿐이고 Redis DEL 결과로 한 요청만 사용할 수 있어서, "조회 → 기록" 사이에 같은 이메일 요청이 끼어들 수 없다.
 */
@Service
public class UsageLogService {

    private static final Logger log = LoggerFactory.getLogger(UsageLogService.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final UsageLogMapper mapper;
    private final int maxStartsPerEmailPerDay;
    private final Clock clock;

    @Autowired
    public UsageLogService(UsageLogMapper mapper,
                           @Value("${interview.max-starts-per-email-per-day:5}") int maxStartsPerEmailPerDay) {
        this(mapper, maxStartsPerEmailPerDay, Clock.system(SEOUL));
    }

    UsageLogService(UsageLogMapper mapper, int maxStartsPerEmailPerDay, Clock clock) {
        this.mapper = mapper;
        this.maxStartsPerEmailPerDay = maxStartsPerEmailPerDay;
        this.clock = clock;
    }

    /** 오늘(서울 기준 0시 이후) 이 이메일로 시작한 면접 수가 한도에 닿았으면 거절한다. */
    public void checkEmailLimit(String rawEmail) {
        String email = normalize(rawEmail);
        LocalDateTime startOfToday = LocalDate.now(clock).atStartOfDay();
        int used;
        try {
            used = mapper.countSince(email, UsageLog.INTERVIEW_START, startOfToday);
        } catch (DataAccessException e) {
            log.error("DB 연결 실패 (이메일별 면접 한도 확인)", e);
            throw new InterviewException("지금은 면접을 시작할 수 없어요. 잠시 후 다시 시도해 주세요.");
        }
        if (used >= maxStartsPerEmailPerDay) {
            log.warn("이메일별 하루 면접 한도 도달: used={}", used);
            throw new InterviewException("이 이메일로는 오늘 면접을 " + maxStartsPerEmailPerDay + "번까지 볼 수 있어요. 내일 다시 시도해 주세요.");
        }
    }

    /** 면접 시작이 승인된 뒤 사용 기록을 남긴다. 실패해도 면접은 계속 진행한다. */
    public void recordInterviewStart(String rawEmail, String clientIp, String repoUrl) {
        try {
            mapper.insert(new UsageLog(normalize(rawEmail), clientIp, UsageLog.INTERVIEW_START, repoUrl));
        } catch (DataAccessException e) {
            log.error("사용 기록 저장 실패 (면접은 계속 진행)", e);
        }
    }

    private static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
