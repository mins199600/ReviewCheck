package com.moredr.reviewcheck.harness;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyVerifierTest {

    private static final String CORPUS = """
            public class LlmCallLimiter {
                private final Semaphore permits;
                acquired = permits.tryAcquire(waitSeconds, TimeUnit.SECONDS);
            }
            """;

    @Test
    void passesFeedbackWithVerdictAndRealCitation() {
        String fb = "판정: 부분 정확\n`tryAcquire`는 30초가 아니라 10초만 기다립니다.";
        ReplyVerifier.Verification v = ReplyVerifier.verify(fb, fb, CORPUS, "30초 기다립니다", true);
        assertTrue(v.ok(), v.problems().toString());
        assertEquals("부분 정확", v.verdict());
    }

    @Test
    void acceptsBoldVerdict() {
        String fb = "판정: **오답**\n`Semaphore`를 씁니다.";
        assertEquals("오답", ReplyVerifier.verify(fb, fb, CORPUS, "", true).verdict());
    }

    @Test
    void flagsMissingVerdictAndMissingCitation() {
        String fb = "답변이 코드와 다릅니다.";
        ReplyVerifier.Verification v = ReplyVerifier.verify(fb, fb, CORPUS, "", true);
        assertFalse(v.ok());
        assertEquals(2, v.problems().size());
        assertTrue(v.retryInstruction().contains("판정"));
        assertTrue(v.retryInstruction().contains("인용"));
    }

    @Test
    void citationOfOnlyFakeNamesDoesNotCount() {
        String fb = "판정: 오답\n`RateLimiterRegistry`로 제한합니다.";
        ReplyVerifier.Verification v = ReplyVerifier.verify(fb, fb, CORPUS, "", true);
        assertEquals(List.of("RateLimiterRegistry"), v.grounding().ungrounded());
        assertEquals(2, v.problems().size()); // 지어낸 이름 + 실제 인용 없음
    }

    @Test
    void quotingCandidatesWrongNameIsAllowed() {
        String fb = "판정: 오답\n`HttpSession`은 쓰지 않고 `Semaphore`...";
        assertTrue(ReplyVerifier.verify(fb, fb, CORPUS, "HttpSession에 저장합니다", true).ok());
    }

    @Test
    void firstQuestionNeedsNoVerdict() {
        String reply = "### [QUESTION]\n**질문 1**\n`LlmCallLimiter`는 왜 `Semaphore`를 쓰나요?";
        assertTrue(ReplyVerifier.verify(reply, "", CORPUS, "", false).ok());
    }
}
