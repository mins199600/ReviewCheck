package com.moredr.reviewcheck.interview;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Claude API 비용이 새지 않도록 면접 시작 횟수를 제한하는 문지기.
 * (누가 시작할 수 있는지는 이메일 인증 코드로 확인한다: InviteCodeService)
 *
 * 카운터는 Redis에 둔다. 서버를 재시작해도 오늘 쓴 횟수가 유지된다.
 * - interview:starts:all:{yyyyMMdd}       → 오늘 서비스 전체 면접 시작 수
 * - interview:starts:ip:{yyyyMMdd}:{IP}   → 오늘 이 IP의 면접 시작 수
 * 두 키 모두 처음 만들어질 때 "오늘 자정(서울)"까지 TTL을 건다.
 *
 * 순서: INCR(원자적으로 1 올림) → 한도를 넘었으면 DECR로 되돌리고 거절.
 * "조회 후 증가"로 나누면 그 사이에 다른 요청이 끼어들 수 있어서, 먼저 올리고 결과로 판단한다.
 * Redis에 연결할 수 없으면 유료 API를 부르지 않도록 요청을 거절한다 (Fail-Closed).
 */
@Component
public class UsageGuard {

    private static final Logger log = LoggerFactory.getLogger(UsageGuard.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE; // yyyyMMdd
    static final String UNAVAILABLE = "지금은 면접을 시작할 수 없어요. 잠시 후 다시 시도해 주세요.";

    private final StringRedisTemplate redis;
    private final int maxStartsPerIpPerDay;
    private final int maxStartsPerDay;
    private final Clock clock;

    @Autowired
    public UsageGuard(StringRedisTemplate redis,
                      @Value("${interview.max-starts-per-ip-per-day:3}") int maxStartsPerIpPerDay,
                      @Value("${interview.max-starts-per-day:20}") int maxStartsPerDay) {
        this(redis, maxStartsPerIpPerDay, maxStartsPerDay, Clock.system(SEOUL));
    }

    /** 테스트에서 날짜를 바꿔 볼 수 있게 시계를 받는다. */
    UsageGuard(StringRedisTemplate redis, int maxStartsPerIpPerDay, int maxStartsPerDay, Clock clock) {
        this.redis = redis;
        this.maxStartsPerIpPerDay = maxStartsPerIpPerDay;
        this.maxStartsPerDay = maxStartsPerDay;
        this.clock = clock;
    }

    /** 면접을 시작해도 되는지 확인하고, 되면 사용 횟수를 1 올린다. */
    public void checkAndCountStart(String clientIp) {
        String allKey = allKey();
        String ipKey = ipKey(clientIp);
        try {
            long all = countUp(allKey);
            if (all > maxStartsPerDay) {
                redis.opsForValue().decrement(allKey);
                log.warn("하루 전체 면접 한도 도달: {}", maxStartsPerDay);
                throw new InterviewException("오늘 진행할 수 있는 면접 수를 모두 사용했어요. 내일 다시 시도해 주세요.");
            }
            long byIp = countUp(ipKey);
            if (byIp > maxStartsPerIpPerDay) {
                redis.opsForValue().decrement(ipKey);
                redis.opsForValue().decrement(allKey);
                log.warn("IP별 하루 면접 한도 도달: ip={}", clientIp);
                throw new InterviewException("오늘은 면접을 " + maxStartsPerIpPerDay + "번까지 볼 수 있어요. 내일 다시 시도해 주세요.");
            }
            log.info("면접 시작 허용: ip={}, 오늘 전체={}/{}", clientIp, all, maxStartsPerDay);
        } catch (DataAccessException e) {
            log.error("Redis 연결 실패 (면접 시작 한도)", e);
            throw new InterviewException(UNAVAILABLE);
        }
    }

    /**
     * 한도는 통과했지만 면접이 시작되지 못했을 때(예: 인증 코드를 동시에 두 번 써서 한쪽이 실패) 올린 횟수를 되돌린다.
     * 되돌리기에 실패해도 사용자에게는 원래 오류를 보여 주기 위해 예외를 던지지 않는다.
     */
    public void refund(String clientIp) {
        try {
            redis.opsForValue().decrement(ipKey(clientIp));
            redis.opsForValue().decrement(allKey());
        } catch (DataAccessException e) {
            log.error("Redis 연결 실패 (면접 시작 한도 되돌리기)", e);
        }
    }

    private long countUp(String key) {
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1) {
            redis.expire(key, untilMidnight());
        }
        return count == null ? 0 : count;
    }

    /** 지금부터 서울 기준 다음 자정까지 남은 시간. 키가 다음 날로 넘어가지 않게 한다. */
    Duration untilMidnight() {
        ZonedDateTime now = ZonedDateTime.now(clock);
        ZonedDateTime midnight = now.toLocalDate().plusDays(1).atStartOfDay(SEOUL);
        return Duration.between(now, midnight).plusSeconds(1);
    }

    private String today() {
        return LocalDate.now(clock).format(DAY);
    }

    String allKey() {
        return "interview:starts:all:" + today();
    }

    String ipKey(String clientIp) {
        return "interview:starts:ip:" + today() + ":" + clientIp;
    }
}
