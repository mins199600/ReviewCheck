package com.moredr.reviewcheck.interview;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * 면접 세션을 어디에 저장할지 숨기는 인터페이스.
 * InterviewService 는 이 인터페이스만 알고, 실제 구현(메모리 / Redis)은 SessionStoreConfig 가 고른다.
 */
public interface InterviewSessionStore {

    Optional<InterviewSession> find(String id);

    /** 새 세션을 저장하거나, 바뀐 세션을 덮어쓴다. 저장할 때마다 만료 시간이 다시 늘어난다. */
    void save(InterviewSession session);

    /** 지금 살아 있는(만료되지 않은) 세션 수 */
    int activeCount();

    /**
     * 같은 세션에 대한 작업을 한 번에 하나만 실행한다. (답변을 두 번 연달아 제출하는 경우 등)
     * 이미 다른 요청이 처리 중이면 InterviewException 을 던진다.
     */
    <T> T withLock(String id, Supplier<T> work);
}
