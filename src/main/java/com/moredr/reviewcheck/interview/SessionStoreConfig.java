package com.moredr.reviewcheck.interview;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

/**
 * 어떤 세션 저장소를 쓸지 정한다.
 * - interview.session-store=redis  (기본값) → RedisInterviewSessionStore
 * - interview.session-store=memory           → InMemoryInterviewSessionStore (Redis 없이 로컬 확인용)
 */
@Configuration
public class SessionStoreConfig {

    @Bean
    @ConditionalOnProperty(name = "interview.session-store", havingValue = "redis", matchIfMissing = true)
    public InterviewSessionStore redisInterviewSessionStore(
            StringRedisTemplate redis,
            @Value("${interview.session-ttl-minutes:120}") long ttlMinutes,
            @Value("${interview.session-lock-seconds:180}") long lockSeconds) {
        return new RedisInterviewSessionStore(redis, Duration.ofMinutes(ttlMinutes), Duration.ofSeconds(lockSeconds));
    }

    @Bean
    @ConditionalOnProperty(name = "interview.session-store", havingValue = "memory")
    public InterviewSessionStore inMemoryInterviewSessionStore(
            @Value("${interview.session-ttl-minutes:120}") long ttlMinutes) {
        return new InMemoryInterviewSessionStore(Duration.ofMinutes(ttlMinutes));
    }
}
