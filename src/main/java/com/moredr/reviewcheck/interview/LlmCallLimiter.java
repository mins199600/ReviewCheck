package com.moredr.reviewcheck.interview;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 서버 안에서 동시에 진행되는 Claude 호출 수를 제한한다.
 *
 * 자리(permit)가 maxConcurrent 개인 Semaphore를 두고, 호출 전에 자리를 얻고 끝나면 반드시 돌려준다.
 * 자리가 없으면 waitSeconds 동안 기다리고, 그래도 없으면 "서버가 바쁘다"고 거절한다.
 * 이렇게 하면 요청이 몰려도 Claude 요청 한도(429)에 덜 걸리고, 서버 스레드가 Claude 응답만 기다리며 모두 묶이지 않는다.
 */
@Component
public class LlmCallLimiter {

    private static final Logger log = LoggerFactory.getLogger(LlmCallLimiter.class);

    private final Semaphore permits;
    private final long waitSeconds;

    public LlmCallLimiter(@Value("${interview.max-concurrent-llm-calls:3}") int maxConcurrent,
                          @Value("${interview.llm-wait-seconds:10}") long waitSeconds) {
        // fair=true: 먼저 기다린 요청이 먼저 자리를 얻는다
        this.permits = new Semaphore(maxConcurrent, true);
        this.waitSeconds = waitSeconds;
    }

    /** 자리를 얻은 뒤 call 을 실행하고, 성공·실패·예외와 상관없이 자리를 돌려준다. */
    public <T> T call(Supplier<T> call) {
        boolean acquired;
        try {
            acquired = permits.tryAcquire(waitSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterviewException("요청이 취소됐어요. 다시 시도해 주세요.");
        }
        if (!acquired) {
            log.warn("동시 Claude 호출 한도 초과로 거절 ({}초 대기)", waitSeconds);
            throw new InterviewException("지금 면접관이 다른 답변을 검토하느라 바빠요. 잠시 후 다시 시도해 주세요.");
        }
        try {
            return call.get();
        } finally {
            // 자리를 얻은 경우에만 여기로 오므로, 얻지 못한 자리를 돌려주는 실수가 없다
            permits.release();
        }
    }

    /** 지금 남은 자리 수 (테스트, 모니터링용) */
    int availablePermits() {
        return permits.availablePermits();
    }
}
