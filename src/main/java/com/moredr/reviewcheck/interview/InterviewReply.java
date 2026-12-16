package com.moredr.reviewcheck.interview;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 면접관(Claude) 응답을 구역별로 나눈 결과.
 *
 * 프롬프트로 응답을 아래 태그 헤더로 구분해 달라고 요청하고, 여기서 그 헤더를 기준으로 자른다.
 *   ### [ANSWER_FEEDBACK]   → feedback  (지원자 답변에 대한 피드백)
 *   ### [QUESTION]          → question  (다음 질문)
 *   ### [SUMMARY]           → summary   (마지막 총평)
 * 첫 태그 앞의 글(예: 처음에 레포를 어떻게 이해했는지)은 intro 에 담는다.
 *
 * 규칙
 * - 태그는 줄 맨 앞에 "###" 와 함께 단독으로 있어야 한다 (본문 중간의 [QUESTION] 글자는 무시).
 * - 같은 태그가 두 번 나오면 내용을 이어 붙인다.
 * - 태그가 하나도 없으면(모델이 형식을 안 지킨 경우) 전체를 intro 에 넣고 structured=false 로 둔다.
 *   화면은 이때 예전처럼 응답 전체를 한 덩어리로 보여 준다.
 */
public record InterviewReply(String intro, String feedback, String question, String summary, boolean structured) {

    private static final Pattern TAG =
            Pattern.compile("(?m)^[ \\t]*###[ \\t]*\\[(ANSWER_FEEDBACK|QUESTION|SUMMARY)][ \\t]*$");

    public static InterviewReply parse(String raw) {
        String text = raw == null ? "" : raw;
        Matcher m = TAG.matcher(text);
        StringBuilder feedback = new StringBuilder();
        StringBuilder question = new StringBuilder();
        StringBuilder summary = new StringBuilder();
        String intro = null;
        String currentTag = null;
        int sectionStart = 0;
        boolean found = false;

        while (m.find()) {
            String body = text.substring(sectionStart, m.start());
            if (!found) {
                intro = body;
            } else {
                append(currentTag, body, feedback, question, summary);
            }
            found = true;
            currentTag = m.group(1);
            sectionStart = m.end();
        }
        if (!found) {
            return new InterviewReply(text.strip(), "", "", "", false);
        }
        append(currentTag, text.substring(sectionStart), feedback, question, summary);
        return new InterviewReply(intro.strip(), feedback.toString().strip(), question.toString().strip(),
                summary.toString().strip(), true);
    }

    private static void append(String tag, String body, StringBuilder feedback, StringBuilder question,
                               StringBuilder summary) {
        StringBuilder target = switch (tag) {
            case "ANSWER_FEEDBACK" -> feedback;
            case "QUESTION" -> question;
            default -> summary;
        };
        if (!target.isEmpty()) {
            target.append("\n\n");
        }
        target.append(body.strip());
    }

    public boolean hasIntro() { return !intro.isEmpty(); }
    public boolean hasFeedback() { return !feedback.isEmpty(); }
    public boolean hasQuestion() { return !question.isEmpty(); }
    public boolean hasSummary() { return !summary.isEmpty(); }
}
