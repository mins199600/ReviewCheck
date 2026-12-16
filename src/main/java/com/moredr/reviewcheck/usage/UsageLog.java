package com.moredr.reviewcheck.usage;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** usage_log 테이블 한 줄. 누가(이메일), 어디서(IP), 무엇을(action), 어떤 레포로, 언제 했는지. */
@Getter
@Setter
@NoArgsConstructor
public class UsageLog {

    /** 면접 시작 */
    public static final String INTERVIEW_START = "INTERVIEW_START";

    private Long id;
    private String email;       // 인증된 이메일 (소문자로 맞춘 값)
    private String clientIp;    // 어디서 접속했는지
    private String action;      // 무엇을 했는지 (예: INTERVIEW_START)
    private String repoUrl;     // 어떤 레포로
    private LocalDateTime createdAt;    // 언제 했는지 (DB가 채운다)

    public UsageLog(String email, String clientIp, String action, String repoUrl) {
        this.email = email;
        this.clientIp = clientIp;
        this.action = action;
        this.repoUrl = repoUrl;
    }
}
