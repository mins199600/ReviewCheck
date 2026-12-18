package com.moredr.reviewcheck.interview;

import com.anthropic.models.messages.MessageParam;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HarnessLoopTest {

    private static final String CORPUS = "class LlmCallLimiter { Semaphore permits; void tryAcquire() {} }";
    private static final String GOOD = "### [ANSWER_FEEDBACK]\n판정: 부분 정확\n`tryAcquire`는 10초만 기다립니다.\n### [QUESTION]\n**질문 2**\n다음";
    private static final String FAKE = "### [ANSWER_FEEDBACK]\n판정: 오답\n`RateLimiterRegistry`로 제한합니다.\n### [QUESTION]\n**질문 2**\n다음";

    /** 미리 정한 응답을 차례로 돌려주는 가짜 AI. 받은 요청도 기록한다. */
    private static Function<List<MessageParam>, AiReply> fakeAi(List<List<MessageParam>> calls, String... replies) {
        Iterator<String> it = List.of(replies).iterator();
        return msgs -> {
            calls.add(msgs);
            String t = it.next();
            return new AiReply(t, MessageParam.ofAssistant(t));
        };
    }

    private static List<MessageParam> conversation() {
        return List.of(MessageParam.ofUser("repo"), MessageParam.ofAssistant("q1"), MessageParam.ofUser("answer"));
    }

    @Test
    void goodReplyIsUsedWithoutRetry() {
        List<List<MessageParam>> calls = new ArrayList<>();
        HarnessLoop.Result r = HarnessLoop.run(fakeAi(calls, GOOD), conversation(), CORPUS, "30초", true, 1);
        assertEquals(1, calls.size());
        assertEquals(0, r.retries());
        assertEquals(GOOD, r.reply().text());
    }

    @Test
    void badReplyIsRewrittenWithReasons() {
        List<List<MessageParam>> calls = new ArrayList<>();
        HarnessLoop.Result r = HarnessLoop.run(fakeAi(calls, FAKE, GOOD), conversation(), CORPUS, "", true, 1);
        assertEquals(2, calls.size());
        assertEquals(1, r.retries());
        assertFalse(r.first().ok());
        assertTrue(r.last().ok());
        assertEquals(GOOD, r.reply().text());
        // 재작성 요청 = 원래 대화 + 나쁜 응답 + 서버 검증 결과
        List<MessageParam> retry = calls.get(1);
        assertEquals(5, retry.size());
        assertTrue(retry.get(4).content().string().orElse("").contains("RateLimiterRegistry"));
    }

    @Test
    void stopsAfterMaxRetriesAndKeepsBetterReply() {
        List<List<MessageParam>> calls = new ArrayList<>();
        String worse = "판정 없음, 인용 없음, `FooBarBaz`";
        HarnessLoop.Result r = HarnessLoop.run(fakeAi(calls, FAKE, worse), conversation(), CORPUS, "", true, 1);
        assertEquals(2, calls.size());
        assertEquals(FAKE, r.reply().text()); // 다시 쓴 쪽이 더 나빠서 처음 응답 유지
    }

    @Test
    void disabledRetriesCallOnce() {
        List<List<MessageParam>> calls = new ArrayList<>();
        HarnessLoop.run(fakeAi(calls, FAKE), conversation(), CORPUS, "", true, 0);
        assertEquals(1, calls.size());
    }
}
