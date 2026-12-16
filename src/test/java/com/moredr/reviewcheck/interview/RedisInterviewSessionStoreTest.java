package com.moredr.reviewcheck.interview;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.messages.MessageParam;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** JSON 변환은 Redis 없이, 저장·잠금은 로컬 Redis로 확인한다 (꺼져 있으면 그 테스트만 건너뜀). */
class RedisInterviewSessionStoreTest {

    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private RedisInterviewSessionStore store;
    private final String id = "test-" + UUID.randomUUID();

    @BeforeEach
    void setUp() {
        factory = new LettuceConnectionFactory("localhost", 6379);
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        store = new RedisInterviewSessionStore(redis, Duration.ofMinutes(5), Duration.ofSeconds(30));
    }

    @AfterEach
    void tearDown() {
        if (redisUp()) {
            redis.delete(List.of("session:" + id, "session:" + id + ":lock"));
            redis.opsForZSet().remove("session:index", id);
        }
        factory.destroy();
    }

    private boolean redisUp() {
        try {
            return "PONG".equals(factory.getConnection().ping());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private InterviewSession sampleSession() {
        InterviewSession s = new InterviewSession(id, "me/repo", "https://github.com/me/repo", 3, 10, 5);
        s.apiMessages().add(MessageParam.ofUser("레포 내용"));
        // thinking 블록(서명 포함)이 그대로 보존돼야 다음 Claude 요청이 거절되지 않는다
        s.apiMessages().add(assistantWithThinking());
        s.addTurn(InterviewSession.Speaker.INTERVIEWER, "### [QUESTION]\n질문 1");
        s.markAnswered();
        return s;
    }

    /** Claude 응답을 대화 기록으로 바꾼 것과 같은 모양 (thinking + text) */
    private static MessageParam assistantWithThinking() {
        try {
            return ObjectMappers.jsonMapper().readValue("""
                    {"role":"assistant","content":[
                      {"type":"thinking","thinking":"생각","signature":"sig-123"},
                      {"type":"text","text":"### [QUESTION]\\n질문 1"}]}
                    """, MessageParam.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void jsonRoundTripKeepsEverything() {
        InterviewSession original = sampleSession();
        InterviewSession copy = store.fromJson(store.toJson(original));

        assertEquals(original.getId(), copy.getId());
        assertEquals(original.getCreatedAt(), copy.getCreatedAt());
        assertEquals(1, copy.getAnsweredCount());
        assertEquals(original.getTranscript(), copy.getTranscript());
        assertEquals(original.apiMessages(), copy.apiMessages());
        assertTrue(store.toJson(copy).contains("sig-123"));
    }

    @Test
    void savesFindsAndCountsInRedis() {
        assumeTrue(redisUp(), "로컬 Redis가 꺼져 있어서 건너뜀");
        store.save(sampleSession());

        InterviewSession found = store.find(id).orElseThrow();
        assertEquals("me/repo", found.getRepoName());
        assertTrue(store.activeCount() >= 1);
        Long ttl = redis.getExpire("session:" + id);
        assertTrue(ttl != null && ttl > 0 && ttl <= 300, "ttl=" + ttl);
    }

    @Test
    void secondConcurrentAnswerIsRejected() {
        assumeTrue(redisUp(), "로컬 Redis가 꺼져 있어서 건너뜀");
        String result = store.withLock(id, () -> {
            assertThrows(InterviewException.class, () -> store.withLock(id, () -> "inner"));
            return "outer";
        });
        assertEquals("outer", result);
        // 끝나면 잠금이 풀려 다음 요청은 통과한다
        assertEquals("again", store.withLock(id, () -> "again"));
    }
}
