package com.moredr.reviewcheck.interview;

import com.anthropic.models.messages.MessageParam;
import com.moredr.reviewcheck.harness.ReplyVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 하네스 루프: AI 응답 → 서버 검증 → (문제가 있으면) 이유를 알려 주고 다시 쓰게 함 → 다시 검증.
 *
 * - 재작성 요청은 이번 호출에만 쓰고 면접 대화 기록에는 남기지 않는다. 기록에는 최종 응답만 들어간다.
 * - 다시 써도 문제가 남으면 문제가 더 적은 쪽을 고른다(같으면 다시 쓴 쪽). 무한 반복하지 않도록 횟수를 제한한다.
 * - 서비스와 평가 실행기가 같은 루프를 쓰도록, AI 호출 방법(caller)은 밖에서 넘겨받는다.
 */
final class HarnessLoop {

    record Result(AiReply reply, ReplyVerifier.Verification first, ReplyVerifier.Verification last, int retries) {
    }

    private HarnessLoop() {
    }

    static Result run(Function<List<MessageParam>, AiReply> caller, List<MessageParam> messages, String corpus,
                      String candidateAnswer, boolean expectFeedback, int maxRetries) {
        AiReply reply = caller.apply(messages);
        ReplyVerifier.Verification first = check(reply.text(), corpus, candidateAnswer, expectFeedback);
        ReplyVerifier.Verification best = first;
        int retries = 0;
        while (!best.ok() && retries < maxRetries) {
            List<MessageParam> retry = new ArrayList<>(messages);
            retry.add(reply.param());
            retry.add(MessageParam.ofUser(best.retryInstruction()));
            AiReply candidate = caller.apply(retry);
            retries++;
            ReplyVerifier.Verification v = check(candidate.text(), corpus, candidateAnswer, expectFeedback);
            if (v.problems().size() <= best.problems().size()) {
                reply = candidate;
                best = v;
            }
        }
        return new Result(reply, first, best, retries);
    }

    private static ReplyVerifier.Verification check(String reply, String corpus, String candidateAnswer,
                                                    boolean expectFeedback) {
        InterviewReply parsed = InterviewReply.parse(reply);
        return ReplyVerifier.verify(reply, parsed.feedback(), corpus, candidateAnswer, expectFeedback);
    }
}
