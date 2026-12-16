package com.moredr.reviewcheck.interview;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 면접 시작 한도를 로컬 Redis(localhost:6379)로 확인한다. Redis가 꺼져 있으면 건너뛴다.
 * 실제 날짜와 겹치지 않게 2001-01-01(서울) 시계를 쓴다.
 */
class UsageGuardTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Clock FIXED = Clock.fixed(Instant.parse("2001-01-01T03:00:00Z"), SEOUL); // 서울 12:00

    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private boolean redisUp;

    @BeforeEach
    void setUp() {
        factory = new LettuceConnectionFactory("localhost", 6379);
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        try {
            redisUp = "PONG".equals(factory.getConnection().ping());
        } catch (RuntimeException e) {
            redisUp = false;
        }
        assumeTrue(redisUp, "로컬 Redis가 꺼져 있어서 건너뜀");
        cleanUp();
    }

    @AfterEach
    void tearDown() {
        if (redisUp) {
            cleanUp();
        }
        factory.destroy();
    }

    private void cleanUp() {
        var keys = redis.keys("interview:starts:*:20010101*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    @Test
    void limitsStartsPerIp() {
        UsageGuard guard = new UsageGuard(redis, 2, 20, FIXED);
        guard.checkAndCountStart("1.1.1.1");
        guard.checkAndCountStart("1.1.1.1");
        assertThrows(InterviewException.class, () -> guard.checkAndCountStart("1.1.1.1"));
        assertDoesNotThrow(() -> guard.checkAndCountStart("2.2.2.2"));
        // 거절된 요청은 횟수를 남기지 않는다
        assertEquals("2", redis.opsForValue().get(guard.ipKey("1.1.1.1")));
    }

    @Test
    void limitsStartsPerDayAcrossAllIps() {
        UsageGuard guard = new UsageGuard(redis, 5, 2, FIXED);
        guard.checkAndCountStart("1.1.1.1");
        guard.checkAndCountStart("2.2.2.2");
        assertThrows(InterviewException.class, () -> guard.checkAndCountStart("3.3.3.3"));
        assertEquals("2", redis.opsForValue().get(guard.allKey()));
    }

    @Test
    void countersSurviveANewGuardInstance() {
        // 서버 재시작 = 새 객체. 카운터는 Redis에 있으므로 이어진다
        new UsageGuard(redis, 1, 20, FIXED).checkAndCountStart("1.1.1.1");
        UsageGuard afterRestart = new UsageGuard(redis, 1, 20, FIXED);
        assertThrows(InterviewException.class, () -> afterRestart.checkAndCountStart("1.1.1.1"));
    }

    @Test
    void refundGivesTheStartBack() {
        UsageGuard guard = new UsageGuard(redis, 1, 20, FIXED);
        guard.checkAndCountStart("1.1.1.1");
        guard.refund("1.1.1.1");
        assertDoesNotThrow(() -> guard.checkAndCountStart("1.1.1.1"));
    }

    @Test
    void keysExpireAtSeoulMidnight() {
        UsageGuard guard = new UsageGuard(redis, 3, 20, FIXED);
        guard.checkAndCountStart("1.1.1.1");
        Long ttl = redis.getExpire(guard.ipKey("1.1.1.1"));
        // 서울 12:00 기준 자정까지 12시간(+1초)
        assertTrue(ttl != null && Math.abs(ttl - Duration.ofHours(12).toSeconds()) <= 5, "ttl=" + ttl);
    }

    @Test
    void failsClosedWhenRedisIsDown() {
        LettuceConnectionFactory dead = new LettuceConnectionFactory("localhost", 1);
        dead.afterPropertiesSet();
        try {
            UsageGuard guard = new UsageGuard(new StringRedisTemplate(dead), 3, 20, FIXED);
            InterviewException e = assertThrows(InterviewException.class, () -> guard.checkAndCountStart("1.1.1.1"));
            assertEquals(UsageGuard.UNAVAILABLE, e.getMessage());
        } finally {
            dead.destroy();
        }
    }
}
