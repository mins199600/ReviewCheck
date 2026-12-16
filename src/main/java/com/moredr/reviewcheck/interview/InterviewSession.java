package com.moredr.reviewcheck.interview;

import com.anthropic.models.messages.MessageParam;
import lombok.AccessLevel;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 면접 한 건. 저장 위치는 InterviewSessionStore 가 정한다 (메모리 또는 Redis). */
@Getter
public class InterviewSession {

    public enum Speaker { INTERVIEWER, CANDIDATE }

    public record Turn(Speaker speaker, String text) {
        /** 면접관 말을 [QUESTION] / [ANSWER_FEEDBACK] / [SUMMARY] 구역으로 나눈 결과 (화면용) */
        public InterviewReply reply() {
            return InterviewReply.parse(text);
        }
    }

    private final String id;
    private final String repoName;
    private final String repoUrl;
    private final int filesRead;
    private final int readableFiles;
    private final int questionCount;
    private final LocalDateTime createdAt;

    /** Claude API에 그대로 다시 보내는 대화 기록 (thinking 블록 포함). 밖에서 못 쓰게 getter를 만들지 않는다 */
    @Getter(AccessLevel.NONE)
    private final List<MessageParam> apiMessages = new ArrayList<>();
    /** 화면에 보여줄 대화 기록 */
    private final List<Turn> transcript = new ArrayList<>();

    private int answeredCount = 0;
    private boolean finished = false;

    public InterviewSession(String id, String repoName, String repoUrl, int filesRead, int readableFiles,
                            int questionCount) {
        this(id, repoName, repoUrl, filesRead, readableFiles, questionCount, LocalDateTime.now());
    }

    /** 저장소(Redis)에서 다시 불러올 때 쓰는 생성자 */
    InterviewSession(String id, String repoName, String repoUrl, int filesRead, int readableFiles,
                     int questionCount, LocalDateTime createdAt) {
        this.id = id;
        this.repoName = repoName;
        this.repoUrl = repoUrl;
        this.filesRead = filesRead;
        this.readableFiles = readableFiles;
        this.questionCount = questionCount;
        this.createdAt = createdAt;
    }

    // 나머지 getter는 @Getter가 만들어 준다. 아래는 직접 만든 것만 남긴다.

    /** 화면 쪽에서 대화 기록을 고치지 못하게 읽기 전용으로 감싸서 준다 */
    public List<Turn> getTranscript() {
        return Collections.unmodifiableList(transcript);
    }

    /** 지금 보고 있는 질문 번호 (1부터) */
    public int getCurrentQuestion() {
        return Math.min(answeredCount + 1, questionCount);
    }

    List<MessageParam> apiMessages() { return apiMessages; }
    void addTurn(Speaker speaker, String text) { transcript.add(new Turn(speaker, text)); }
    void markAnswered() { answeredCount++; }
    void finish() { finished = true; }

    /** 저장소에서 불러올 때 진행 상태를 되돌려 놓는다 */
    void restoreProgress(int answeredCount, boolean finished) {
        this.answeredCount = answeredCount;
        this.finished = finished;
    }
}
