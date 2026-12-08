package com.moredr.reviewcheck.invite;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 이메일 인증 코드를 만들고, Redis에 기록하고, 확인한다.
 *
 * Redis 키 (모두 TTL이 걸려 있어서 시간이 지나면 자동으로 사라진다)
 * - invite:code:{이메일}            → { code: 6자리 숫자, attempts: 틀린 횟수 }   (예: 10분)
 * - invite:cooldown:{이메일}        → 같은 이메일로 다시 보내기까지 대기          (예: 60초)
 * - invite:sends:ip:{날짜}:{IP}     → 이 IP가 오늘 코드를 요청한 횟수             (1일)
 * - invite:sends:all:{날짜}         → 오늘 서비스 전체에서 보낸 메일 수           (1일)
 */
@Service
public class InviteCodeService {

    private static final Logger log = LoggerFactory.getLogger(InviteCodeService.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final int MAX_EMAIL_LENGTH = 254;
    private static final String UNAVAILABLE = "지금은 인증 코드를 처리할 수 없어요. 잠시 후 다시 시도해 주세요.";

    private final StringRedisTemplate redis;
    private final InviteMailService mailService;
    private final SecureRandom random = new SecureRandom();

    private final Duration codeTtl;
    private final Duration resendCooldown;
    private final int maxSendsPerIpPerDay;
    private final int maxSendsPerDay;
    private final int maxAttempts;

    public InviteCodeService(StringRedisTemplate redis,
                             InviteMailService mailService,
                             @Value("${invite.code-ttl-minutes:10}") long codeTtlMinutes,
                             @Value("${invite.resend-cooldown-seconds:60}") long resendCooldownSeconds,
                             @Value("${invite.max-sends-per-ip-per-day:5}") int maxSendsPerIpPerDay,
                             @Value("${invite.max-sends-per-day:50}") int maxSendsPerDay,
                             @Value("${invite.max-attempts:5}") int maxAttempts) {
        this.redis = redis;
        this.mailService = mailService;
        this.codeTtl = Duration.ofMinutes(codeTtlMinutes);
        this.resendCooldown = Duration.ofSeconds(resendCooldownSeconds);
        this.maxSendsPerIpPerDay = maxSendsPerIpPerDay;
        this.maxSendsPerDay = maxSendsPerDay;
        this.maxAttempts = maxAttempts;
    }

    /** 이메일로 인증 코드를 보낸다. 같은 이메일로 다시 요청하면 이전 코드는 새 코드로 바뀐다. */
    public void sendCode(String rawEmail, String clientIp) {
        String email = normalizeEmail(rawEmail);
        String codeKey = codeKey(email);
        String cooldownKey = "invite:cooldown:" + email;
        try {
            // 1) 같은 이메일로 연달아 보내지 못하게 (메일 폭탄 방지)
            //    (Redis는 0초 만료를 받지 않으므로 대기 시간이 0이면 이 검사를 건너뛴다)
            if (!resendCooldown.isZero() && !resendCooldown.isNegative()) {
                Boolean firstInCooldown = redis.opsForValue().setIfAbsent(cooldownKey, "1", resendCooldown);
                if (!Boolean.TRUE.equals(firstInCooldown)) {
                    throw new InviteException("방금 코드를 보냈어요. " + resendCooldown.toSeconds() + "초 뒤에 다시 요청해 주세요.");
                }
            }
            // 2) IP별, 전체 하루 발송 한도 (Gmail 한도와 비용 보호)
            String today = LocalDate.now(SEOUL).toString();
            if (countUp("invite:sends:all:" + today) > maxSendsPerDay) {
                log.warn("오늘 인증 메일 전체 한도 도달");
                throw new InviteException("오늘 보낼 수 있는 인증 메일을 모두 보냈어요. 내일 다시 시도해 주세요.");
            }
            if (countUp("invite:sends:ip:" + today + ":" + clientIp) > maxSendsPerIpPerDay) {
                log.warn("IP별 인증 메일 한도 도달: ip={}", clientIp);
                throw new InviteException("오늘은 인증 코드를 " + maxSendsPerIpPerDay + "번까지 요청할 수 있어요.");
            }

            // 3) 코드를 만들어 Redis에 기록 (TTL이 지나면 자동 삭제)
            String code = newCode();
            redis.opsForHash().putAll(codeKey, Map.of("code", code, "attempts", "0"));
            redis.expire(codeKey, codeTtl);

            // 4) 메일 발송. 실패하면 아무도 모르는 코드가 남지 않도록 지운다.
            try {
                mailService.sendCode(email, code, codeTtl.toMinutes());
            } catch (MailException e) {
                redis.delete(codeKey);
                redis.delete(cooldownKey);
                log.error("인증 메일 발송 실패: to={}", mask(email), e);
                throw new InviteException("메일을 보내지 못했어요. 주소를 확인하고 잠시 후 다시 시도해 주세요.");
            }
            log.info("인증 코드 발송: to={}, ip={}", mask(email), clientIp);
        } catch (DataAccessException e) {
            log.error("Redis 연결 실패 (인증 코드 발송)", e);
            throw new InviteException(UNAVAILABLE);
        }
    }

    /**
     * 코드가 맞는지 확인한다. 아직 지우지는 않는다. (면접 시작 한도 검사를 통과한 뒤 consume 으로 지운다)
     * 틀리면 시도 횟수가 올라가고, 너무 많이 틀리면 코드를 지워서 무작위 대입을 막는다.
     */
    public void verify(String rawEmail, String submittedCode) {
        String email = normalizeEmail(rawEmail);
        String submitted = submittedCode == null ? "" : submittedCode.trim();
        if (submitted.isEmpty()) {
            throw new InviteException("메일로 받은 인증 코드를 입력해 주세요.");
        }
        String codeKey = codeKey(email);
        try {
            Long attempts = redis.opsForHash().increment(codeKey, "attempts", 1);
            Object saved = redis.opsForHash().get(codeKey, "code");
            if (saved == null) {
                redis.delete(codeKey); // 만료 직후 increment 로 생긴 빈 키 정리
                throw new InviteException("인증 코드가 없거나 만료됐어요. 코드를 다시 받아 주세요.");
            }
            if (attempts != null && attempts > maxAttempts) {
                redis.delete(codeKey);
                log.warn("인증 코드 시도 횟수 초과: email={}", mask(email));
                throw new InviteException("인증 코드를 너무 많이 틀렸어요. 코드를 다시 받아 주세요.");
            }
            if (!MessageDigest.isEqual(saved.toString().getBytes(StandardCharsets.UTF_8),
                    submitted.getBytes(StandardCharsets.UTF_8))) {
                long left = attempts == null ? 0 : Math.max(0, maxAttempts - attempts);
                throw new InviteException("인증 코드가 올바르지 않아요. (남은 시도 " + left + "번)");
            }
        } catch (DataAccessException e) {
            log.error("Redis 연결 실패 (인증 코드 확인)", e);
            throw new InviteException(UNAVAILABLE);
        }
    }

    /** 확인이 끝난 코드를 지워서 한 번만 쓸 수 있게 한다. 동시에 두 번 쓰면 한쪽만 성공한다. */
    public void consume(String rawEmail) {
        String email = normalizeEmail(rawEmail);
        try {
            if (!Boolean.TRUE.equals(redis.delete(codeKey(email)))) {
                throw new InviteException("이미 사용했거나 만료된 코드예요. 코드를 다시 받아 주세요.");
            }
        } catch (DataAccessException e) {
            log.error("Redis 연결 실패 (인증 코드 사용)", e);
            throw new InviteException(UNAVAILABLE);
        }
    }

    /** 앞뒤 공백을 없애고 소문자로 맞춘 뒤 형식을 확인한다. */
    static String normalizeEmail(String rawEmail) {
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        if (email.isEmpty()) {
            throw new InviteException("이메일을 입력해 주세요.");
        }
        if (email.length() > MAX_EMAIL_LENGTH || !EMAIL.matcher(email).matches()) {
            throw new InviteException("이메일 형식이 올바르지 않아요.");
        }
        return email;
    }

    /** 로그에 이메일을 그대로 남기지 않는다. (abcd@gmail.com → ab***@gmail.com) */
    static String mask(String email) {
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.substring(0, Math.min(2, at)) + "***" + email.substring(at);
    }

    /** 6자리 숫자 코드. 예측할 수 없도록 SecureRandom 을 쓴다. */
    String newCode() {
        return String.format("%06d", random.nextInt(1_000_000));
    }

    private String codeKey(String email) {
        return "invite:code:" + email;
    }

    /** 하루짜리 카운터를 1 올리고 올린 값을 돌려준다. 처음 만들어질 때 TTL 1일을 건다. */
    private long countUp(String key) {
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1) {
            redis.expire(key, Duration.ofDays(1));
        }
        return count == null ? 0 : count;
    }
}
