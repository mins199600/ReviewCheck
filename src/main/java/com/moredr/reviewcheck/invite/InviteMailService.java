package com.moredr.reviewcheck.invite;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/** 인증 코드를 메일로 보낸다. (Gmail SMTP, 계정 정보는 환경변수 MAIL_USERNAME / MAIL_PASSWORD) */
@Service
public class InviteMailService {

    private final JavaMailSender mailSender;
    private final String from;

    public InviteMailService(JavaMailSender mailSender,
                             @Value("${spring.mail.username:}") String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    public void sendCode(String email, String code, long validMinutes) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("[ReviewCheck] 모의면접 인증 코드");
        message.setText("""
                ReviewCheck 모의면접 인증 코드입니다.

                인증 코드: %s

                이 코드는 %d분 동안 한 번만 사용할 수 있어요.
                면접 화면에 코드와 GitHub 레포 링크를 입력하면 면접이 시작돼요.

                직접 요청하지 않았다면 이 메일은 무시해 주세요.
                """.formatted(code, validMinutes));
        mailSender.send(message);
    }
}
