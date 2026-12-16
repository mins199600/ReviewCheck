package com.moredr.reviewcheck.interview;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmCallLimiterTest {

    @Test
    void rejectsWhenAllPermitsAreBusy() throws Exception {
        LlmCallLimiter limiter = new LlmCallLimiter(1, 0);
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            pool.submit(() -> limiter.call(() -> {
                inside.countDown();
                await(finish);
                return "first";
            }));
            assertTrue(inside.await(5, TimeUnit.SECONDS));
            // 자리 1개가 사용 중이라 두 번째 호출은 바로 거절된다
            assertThrows(InterviewException.class, () -> limiter.call(() -> "second"));
        } finally {
            finish.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertEquals(1, limiter.availablePermits());
    }

    @Test
    void releasesPermitEvenWhenCallThrows() {
        LlmCallLimiter limiter = new LlmCallLimiter(2, 0);
        assertThrows(IllegalStateException.class, () -> limiter.call(() -> {
            throw new IllegalStateException("Claude 오류");
        }));
        assertEquals(2, limiter.availablePermits());
        assertEquals("ok", limiter.call(() -> "ok"));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
