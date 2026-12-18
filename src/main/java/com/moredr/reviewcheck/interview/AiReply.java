package com.moredr.reviewcheck.interview;

import com.anthropic.models.messages.MessageParam;

/**
 * AI 응답 1건.
 *
 * @param text  화면에 보여 줄 글
 * @param param 대화 기록에 넣을 원본 응답 (thinking 블록 포함)
 */
record AiReply(String text, MessageParam param) {
}
