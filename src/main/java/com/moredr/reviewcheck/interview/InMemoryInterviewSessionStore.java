package com.moredr.reviewcheck.interview;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 기존 방식: 세션을 서버 메모리(ConcurrentHashMap)에 둔다.
 * 서버를 재시작하면 사라지고, 서버를 여러 대로 늘리면 다른 서버의 세션을 볼 수 없다.
 * Redis 없이 로컬에서 돌려 볼 때 interview.session-store=memory 로 쓴다.
 */
public class InMemoryInterviewSessionStore implements InterviewSessionStore {

    private final Map<String, InterviewSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();
    private final Duration ttl;

    public InMemoryInterviewSessionStore(Duration ttl) {
        this.ttl = ttl;
    }

    @Override
    public Optional<InterviewSession> find(String id) {
        removeExpired();
        return Optional.ofNullable(sessions.get(id));
    }

    @Override
    public void save(InterviewSession session) {
        sessions.put(session.getId(), session);
    }

    @Override
    public int activeCount() {
        removeExpired();
        return sessions.size();
    }

    @Override
    public <T> T withLock(String id, Supplier<T> work) {
        Object lock = locks.computeIfAbsent(id, k -> new Object());
        synchronized (lock) {
            return work.get();
        }
    }

    /** 오래된 면접을 메모리에서 지워서, 면접이 무한히 쌓이지 않게 한다 */
    private void removeExpired() {
        LocalDateTime cutoff = LocalDateTime.now().minus(ttl);
        sessions.values().removeIf(s -> {
            boolean expired = s.getCreatedAt().isBefore(cutoff);
            if (expired) {
                locks.remove(s.getId());
            }
            return expired;
        });
    }
}
