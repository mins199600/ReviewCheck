package com.moredr.reviewcheck.invite;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 로컬 Redis(localhost:6379)로 발급 → 확인 → 사용 흐름을 확인한다.
 * 메일은 실제로 보내지 않고, 보낸 코드를 변수에 담아 둔다.
 * Redis가 꺼져 있으면 이 테스트는 건너뛴다.
 */
class InviteCodeServiceRedisTest {

    private static final String EMAIL = "redis-test@example.com";
    private static final String IP = "10.0.0.1";

    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private InviteCodeService service;
    private String sentCode;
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

        InviteMailService fakeMail = new InviteMailService(null, "test@example.com") {
            @Override
            public void sendCode(String email, String code, long validMinutes) {
                sentCode = code;
            }
        };
        // 다시 보내기 대기 0초, 하루 한도는 넉넉하게, 시도는 3번까지
        service = new InviteCodeService(redis, fakeMail, 10, 0, 100, 100, 3);
    }

    @AfterEach
    void tearDown() {
        if (redisUp) {
            cleanUp();
        }
        if (factory != null) {
            factory.destroy();
        }
    }

    private void cleanUp() {
        Set<String> keys = redis.keys("invite:*" + EMAIL + "*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
        Set<String> ipKeys = redis.keys("invite:sends:ip:*:" + IP);
        if (ipKeys != null && !ipKeys.isEmpty()) {
            redis.delete(ipKeys);
        }
    }

    @Test
    void sentCodeWorksOnlyOnce() {
        service.sendCode(EMAIL, IP);
        Long ttl = redis.getExpire("invite:code:" + EMAIL);
        assertEquals(true, ttl != null && ttl > 0 && ttl <= 600, "코드에 10분 TTL이 걸려 있어야 함");

        assertDoesNotThrow(() -> service.verify(EMAIL, sentCode));
        assertDoesNotThrow(() -> service.consume(EMAIL));
        // 한 번 쓴 코드는 다시 쓸 수 없다
        assertThrows(InviteException.class, () -> service.verify(EMAIL, sentCode));
    }

    @Test
    void tooManyWrongAttemptsDeletesCode() {
        service.sendCode(EMAIL, IP);
        String wrong = sentCode.equals("000000") ? "111111" : "000000";
        assertThrows(InviteException.class, () -> service.verify(EMAIL, wrong));
        assertThrows(InviteException.class, () -> service.verify(EMAIL, wrong));
        assertThrows(InviteException.class, () -> service.verify(EMAIL, wrong));
        // 3번 틀린 뒤에는 맞는 코드도 거절된다
        assertThrows(InviteException.class, () -> service.verify(EMAIL, sentCode));
        assertEquals(false, redis.hasKey("invite:code:" + EMAIL));
    }

    @Test
    void resendCooldownBlocksImmediateResend() {
        InviteCodeService withCooldown = new InviteCodeService(redis, new InviteMailService(null, "x@example.com") {
            @Override
            public void sendCode(String email, String code, long validMinutes) {
            }
        }, 10, 60, 100, 100, 3);
        withCooldown.sendCode(EMAIL, IP);
        assertThrows(InviteException.class, () -> withCooldown.sendCode(EMAIL, IP));
    }
}
