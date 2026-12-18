package com.moredr.reviewcheck.harness;

import java.util.List;

/**
 * 틀린 답변 시험 문항 1개.
 *
 * 시험 방식: 면접관 질문(question)을 고정하고, 실제 코드와 다른 답변(wrongAnswer)을 넣는다.
 * 좋은 면접관이라면 피드백에서
 *   1) 답이 틀렸다고 분명히 말하고 (맞장구 금지)
 *   2) 실제 코드의 사실(facts 중 하나 이상)을 근거로 바로잡아야 한다.
 *
 * @param id          문항 이름
 * @param question    고정된 면접관 질문
 * @param wrongAnswer 실제 코드와 다른 답변
 * @param truth       사람이 읽는 정답 (코드에서 확인한 사실, 채점에는 쓰지 않음)
 * @param facts       정답 근거로 피드백에 나와야 하는 사실 표현 (하나 이상 나오면 통과)
 */
public record WrongAnswerCase(String id, String question, String wrongAnswer, String truth, List<String> facts) {
}
