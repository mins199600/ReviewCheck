package com.moredr.reviewcheck.interview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InterviewReplyTest {

    @Test
    void splitsIntroFeedbackAndQuestion() {
        InterviewReply r = InterviewReply.parse("""
                Spring Boot 기반 면접 서비스로 이해했습니다.

                ### [ANSWER_FEEDBACK]
                DEL 결과값을 언급한 점이 좋습니다.

                ### [QUESTION]
                **질문 2**
                UsageGuard는 왜 INCR 후에 판단하나요?
                """);
        assertTrue(r.structured());
        assertEquals("Spring Boot 기반 면접 서비스로 이해했습니다.", r.intro());
        assertEquals("DEL 결과값을 언급한 점이 좋습니다.", r.feedback());
        assertEquals("**질문 2**\nUsageGuard는 왜 INCR 후에 판단하나요?", r.question());
        assertFalse(r.hasSummary());
    }

    @Test
    void readsSummaryAtTheEnd() {
        InterviewReply r = InterviewReply.parse("### [ANSWER_FEEDBACK]\n좋아요\n### [SUMMARY]\n총점 70점");
        assertEquals("", r.intro());
        assertEquals("좋아요", r.feedback());
        assertEquals("총점 70점", r.summary());
        assertFalse(r.hasQuestion());
    }

    @Test
    void ignoresTagWordsInsideSentences() {
        InterviewReply r = InterviewReply.parse("### [QUESTION]\n[QUESTION] 태그를 왜 썼나요?");
        assertEquals("[QUESTION] 태그를 왜 썼나요?", r.question());
    }

    @Test
    void fallsBackToWholeTextWhenThereAreNoTags() {
        InterviewReply r = InterviewReply.parse("**피드백**\n좋아요\n\n**질문 2**\n다음 질문");
        assertFalse(r.structured());
        assertEquals("**피드백**\n좋아요\n\n**질문 2**\n다음 질문", r.intro());
    }
}
