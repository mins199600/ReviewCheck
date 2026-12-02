package com.moredr.reviewcheck.interview;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

/**
 * Claude API 비용이 새지 않도록 면접 시작 횟수를 제한하는 문지기.
 * (누가 시작할 수 있는지는 이메일 인증 코드로 확인한다: InviteCodeService)
 * - 같은 IP는 하루에 정해진 횟수까지만 시작할 수 있다.
 * - 서비스 전체로도 하루에 정해진 횟수까지만 시작할 수 있다.
 */
@Component
public class UsageGuard {

    private static final Logger log = LoggerFactory.getLogger(UsageGuard.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final int maxStartsPerIpPerDay;
    private final int maxStartsPerDay;

    private LocalDate today = LocalDate.now(SEOUL);
    private int startsToday = 0;
    private final Map<String, Integer> startsByIp = new HashMap<>();

    public UsageGuard(@Value("${interview.max-starts-per-ip-per-day:3}") int maxStartsPerIpPerDay,
                      @Value("${interview.max-starts-per-day:20}") int maxStartsPerDay) {
        this.maxStartsPerIpPerDay = maxStartsPerIpPerDay;
        this.maxStartsPerDay = maxStartsPerDay;
    }

    /** 면접을 시작해도 되는지 확인하고, 되면 사용 횟수를 1 올린다. */
    public synchronized void checkAndCountStart(String clientIp) {
        resetIfNewDay();
        if (startsToday >= maxStartsPerDay) {
            log.warn("하루 전체 면접 한도 도달: {}", startsToday);
            throw new InterviewException("오늘 진행할 수 있는 면접 수를 모두 사용했어요. 내일 다시 시도해 주세요.");
        }
        int byIp = startsByIp.getOrDefault(clientIp, 0);
        if (byIp >= maxStartsPerIpPerDay) {
            log.warn("IP별 하루 면접 한도 도달: ip={}", clientIp);
            throw new InterviewException("오늘은 면접을 " + maxStartsPerIpPerDay + "번까지 볼 수 있어요. 내일 다시 시도해 주세요.");
        }
        startsToday++;
        startsByIp.put(clientIp, byIp + 1);
        log.info("면접 시작 허용: ip={}, 오늘 전체={}/{}", clientIp, startsToday, maxStartsPerDay);
    }

    private void resetIfNewDay() {
        LocalDate now = LocalDate.now(SEOUL);
        if (!now.equals(today)) {
            today = now;
            startsToday = 0;
            startsByIp.clear();
        }
    }
}
