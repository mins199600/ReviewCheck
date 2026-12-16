-- 면접 사용 기록 (이메일별 하루 한도 계산 + 사용 통계)
-- 로컬 DB와 서버 DB(review) 양쪽에서 한 번씩 실행한다.
-- 이미 usage_log 가 다른 컬럼으로 만들어져 있다면, 먼저 `DESC usage_log;` 로 확인한 뒤 맞춰 준다.

CREATE TABLE IF NOT EXISTS usage_log (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    email      VARCHAR(254) NOT NULL,
    client_ip  VARCHAR(45)  NOT NULL,          -- IPv6까지 들어가는 길이
    action     VARCHAR(30)  NOT NULL,          -- 예: INTERVIEW_START
    repo_url   VARCHAR(500) NULL,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_usage_email_action_time (email, action, created_at)
);
