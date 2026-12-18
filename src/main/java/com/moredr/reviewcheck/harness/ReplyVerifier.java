package com.moredr.reviewcheck.harness;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 면접관(AI) 응답을 사용자에게 보여 주기 전에 서버가 코드로 검사한다. (하네스의 검증 단계)
 *
 * 검사 항목
 * 1) 지어낸 코드 이름: 응답이 언급한 코드 이름이 레포에 실제로 있는가 (GroundingChecker)
 *    - 지원자 답변에 나온 이름을 인용해 "그건 없다"고 말하는 경우는 지어낸 것이 아니므로 제외한다.
 * 2) 판정: 피드백이 필요한 응답이면, 첫머리에 "판정: 정확 / 부분 정확 / 오답" 중 하나가 있는가
 * 3) 근거 인용: 피드백이 레포에 실제로 있는 코드 이름을 하나 이상 인용했는가
 *
 * 문제가 있으면 retryInstruction() 으로 무엇을 고칠지 AI에게 다시 알려 줄 문장을 만든다.
 */
public final class ReplyVerifier {

    static final Pattern VERDICT = Pattern.compile("판정\\s*[:：]\\s*\\**\\s*(정확|부분 정확|오답)");

    private ReplyVerifier() {
    }

    /**
     * @param reply           AI 응답 전체
     * @param feedback        응답의 피드백 구역 (없으면 빈 문자열)
     * @param corpus          AI에게 보낸 레포 내용 전체
     * @param candidateAnswer 직전 지원자 답변 (첫 질문이면 빈 문자열)
     * @param expectFeedback  이번 응답에 피드백이 있어야 하는가 (지원자가 답한 뒤)
     */
    public static Verification verify(String reply, String feedback, String corpus, String candidateAnswer,
                                      boolean expectFeedback) {
        String answer = candidateAnswer == null ? "" : candidateAnswer;
        GroundingReport raw = GroundingChecker.check(reply, corpus);
        List<String> fabricated = raw.ungrounded().stream().filter(n -> !answer.contains(n)).toList();
        GroundingReport grounding = new GroundingReport(raw.claims(), fabricated);

        List<String> problems = new ArrayList<>();
        if (!fabricated.isEmpty()) {
            problems.add("레포에 없는 코드 이름을 사실처럼 썼습니다: " + fabricated);
        }
        String verdict = null;
        if (expectFeedback) {
            String fb = feedback == null ? "" : feedback;
            Matcher m = VERDICT.matcher(fb);
            if (m.find()) {
                verdict = m.group(1);
            } else {
                problems.add("피드백 첫 줄에 '판정: 정확', '판정: 부분 정확', '판정: 오답' 중 하나가 없습니다.");
            }
            GroundingReport cited = GroundingChecker.check(fb, corpus);
            boolean hasCitation = cited.claims().stream().anyMatch(n -> !cited.ungrounded().contains(n));
            if (!hasCitation) {
                problems.add("판정의 근거가 된 실제 코드 이름(클래스·메서드·설정 키)을 백틱으로 인용하지 않았습니다.");
            }
        }
        return new Verification(List.copyOf(problems), grounding, verdict);
    }

    public record Verification(List<String> problems, GroundingReport grounding, String verdict) {

        public boolean ok() {
            return problems.isEmpty();
        }

        /** AI에게 다시 쓰라고 보낼 문장 */
        public String retryInstruction() {
            StringBuilder sb = new StringBuilder("[서버 검증 결과] 방금 응답에서 다음 문제가 발견됐습니다.\n");
            for (String p : problems) {
                sb.append("- ").append(p).append('\n');
            }
            sb.append("같은 형식(### 태그 구역)으로 응답 전체를 다시 작성해 주세요. ")
                    .append("제공된 레포에 없는 이름은 쓰지 말고, 확인할 수 없는 내용은 \"제공된 코드에서는 확인되지 않습니다\"라고 쓰세요.");
            return sb.toString();
        }
    }
}
