package com.moredr.reviewcheck.interview;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.messages.MessageParam;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 세션을 Redis에 JSON 문자열로 저장한다. 서버를 재시작해도, 서버를 여러 대로 늘려도 같은 면접을 이어 갈 수 있다.
 *
 * Redis 키
 * - session:{id}          → 세션 JSON. 저장할 때마다 TTL을 다시 건다 (마지막 활동 기준 만료)
 * - session:{id}:lock     → 같은 세션의 답변을 한 번에 하나만 처리하기 위한 잠금 (SET NX, 짧은 TTL)
 * - session:index         → 살아 있는 세션 목록 (Sorted Set, 점수 = 마지막 활동 시각). 개수 세기용
 *
 * Claude 대화 기록(MessageParam, thinking 블록 포함)은 Anthropic SDK의 ObjectMapper로 그대로 직렬화한다.
 * 직접 필드를 골라 옮기면 thinking 서명 같은 값이 빠져 다음 요청이 거절될 수 있기 때문이다.
 */
public class RedisInterviewSessionStore implements InterviewSessionStore {

    private static final Logger log = LoggerFactory.getLogger(RedisInterviewSessionStore.class);
    private static final String INDEX = "session:index";
    private static final String UNAVAILABLE = "지금은 면접 기록을 불러올 수 없어요. 잠시 후 다시 시도해 주세요.";

    /** 세션 전체를 담는 저장용 모양. Claude 메시지는 SDK가 만든 JSON 문자열로 넣는다. */
    record Snapshot(String id, String repoName, String repoUrl, int filesRead, int readableFiles,
                    int questionCount, String createdAt, int answeredCount, boolean finished,
                    List<InterviewSession.Turn> transcript, List<String> apiMessages) {
    }

    private final StringRedisTemplate redis;
    private final Duration ttl;
    private final Duration lockTtl;
    private final ObjectMapper json = new ObjectMapper();
    private final ObjectMapper sdkJson = ObjectMappers.jsonMapper();

    public RedisInterviewSessionStore(StringRedisTemplate redis, Duration ttl, Duration lockTtl) {
        this.redis = redis;
        this.ttl = ttl;
        this.lockTtl = lockTtl;
    }

    @Override
    public Optional<InterviewSession> find(String id) {
        String value;
        try {
            value = redis.opsForValue().get(key(id));
        } catch (DataAccessException e) {
            log.error("Redis 연결 실패 (세션 조회)", e);
            throw new InterviewException(UNAVAILABLE);
        }
        return value == null ? Optional.empty() : Optional.of(fromJson(value));
    }

    @Override
    public void save(InterviewSession session) {
        String value = toJson(session);
        try {
            redis.opsForValue().set(key(session.getId()), value, ttl);
            redis.opsForZSet().add(INDEX, session.getId(), System.currentTimeMillis());
        } catch (DataAccessException e) {
            log.error("Redis 연결 실패 (세션 저장)", e);
            throw new InterviewException(UNAVAILABLE);
        }
    }

    @Override
    public int activeCount() {
        try {
            // 마지막 활동이 TTL보다 오래된 항목은 키도 이미 만료됐으므로 목록에서 지운다
            long cutoff = System.currentTimeMillis() - ttl.toMillis();
            redis.opsForZSet().removeRangeByScore(INDEX, 0, cutoff);
            Long size = redis.opsForZSet().zCard(INDEX);
            return size == null ? 0 : size.intValue();
        } catch (DataAccessException e) {
            log.error("Redis 연결 실패 (세션 수 확인)", e);
            throw new InterviewException(UNAVAILABLE);
        }
    }

    @Override
    public <T> T withLock(String id, Supplier<T> work) {
        String lockKey = key(id) + ":lock";
        String token = UUID.randomUUID().toString();
        Boolean locked;
        try {
            // 키가 없을 때만 만든다(SET NX). 서버가 죽어도 lockTtl 뒤에는 잠금이 풀린다.
            locked = redis.opsForValue().setIfAbsent(lockKey, token, lockTtl);
        } catch (DataAccessException e) {
            log.error("Redis 연결 실패 (세션 잠금)", e);
            throw new InterviewException(UNAVAILABLE);
        }
        if (!Boolean.TRUE.equals(locked)) {
            throw new InterviewException("이전 답변을 아직 처리하고 있어요. 잠시 후 화면을 새로고침해 주세요.");
        }
        try {
            return work.get();
        } finally {
            try {
                // 내가 건 잠금일 때만 푼다 (TTL이 지나 다른 요청이 새로 건 잠금을 지우지 않도록)
                if (token.equals(redis.opsForValue().get(lockKey))) {
                    redis.delete(lockKey);
                }
            } catch (DataAccessException e) {
                log.error("Redis 연결 실패 (세션 잠금 해제, TTL 후 자동 해제)", e);
            }
        }
    }

    String toJson(InterviewSession s) {
        try {
            List<String> messages = new ArrayList<>();
            for (MessageParam m : s.apiMessages()) {
                messages.add(sdkJson.writeValueAsString(m));
            }
            Snapshot snapshot = new Snapshot(s.getId(), s.getRepoName(), s.getRepoUrl(), s.getFilesRead(),
                    s.getReadableFiles(), s.getQuestionCount(), s.getCreatedAt().toString(),
                    s.getAnsweredCount(), s.isFinished(), new ArrayList<>(s.getTranscript()), messages);
            return json.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("세션을 JSON으로 바꾸지 못했어요: " + s.getId(), e);
        }
    }

    InterviewSession fromJson(String value) {
        try {
            Snapshot snap = json.readValue(value, Snapshot.class);
            InterviewSession s = new InterviewSession(snap.id(), snap.repoName(), snap.repoUrl(), snap.filesRead(),
                    snap.readableFiles(), snap.questionCount(), LocalDateTime.parse(snap.createdAt()));
            for (InterviewSession.Turn turn : Objects.requireNonNullElse(snap.transcript(), List.<InterviewSession.Turn>of())) {
                s.addTurn(turn.speaker(), turn.text());
            }
            for (String m : Objects.requireNonNullElse(snap.apiMessages(), List.<String>of())) {
                s.apiMessages().add(sdkJson.readValue(m, MessageParam.class));
            }
            s.restoreProgress(snap.answeredCount(), snap.finished());
            return s;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("저장된 세션을 읽지 못했어요.", e);
        }
    }

    private static String key(String id) {
        return "session:" + id;
    }
}
