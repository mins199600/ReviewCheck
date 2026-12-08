package com.moredr.reviewcheck.invite;

/** 인증 코드 발송, 확인 과정에서 사용자에게 보여 줄 오류. */
public class InviteException extends RuntimeException {

    public InviteException(String message) {
        super(message);
    }
}
