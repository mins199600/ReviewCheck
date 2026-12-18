package com.moredr.reviewcheck.harness;

import java.util.List;
import java.util.Locale;

/**
 * 시험지 여러 건의 근거 검사 결과를 모아 전후 비교용 숫자로 만든다.
 *
 * - claimRatio:    전체 언급 이름 중 근거 없는 비율 (모든 응답을 합쳐 계산)
 * - responseRatio: 근거 없는 이름이 하나라도 들어간 응답의 비율
 */
public record EvalSummary(int responses, int claims, int ungrounded, int dirtyResponses) {

    public static EvalSummary of(List<GroundingReport> reports) {
        int claims = 0;
        int ungrounded = 0;
        int dirty = 0;
        for (GroundingReport r : reports) {
            claims += r.claims().size();
            ungrounded += r.ungrounded().size();
            if (!r.clean()) {
                dirty++;
            }
        }
        return new EvalSummary(reports.size(), claims, ungrounded, dirty);
    }

    public double claimRatio() {
        return claims == 0 ? 0.0 : (double) ungrounded / claims;
    }

    public double responseRatio() {
        return responses == 0 ? 0.0 : (double) dirtyResponses / responses;
    }

    public String toLine() {
        return String.format(Locale.ROOT,
                "응답 %d건 | 언급 이름 %d개 중 근거 없음 %d개 (%.1f%%) | 할루시네이션 포함 응답 %d건 (%.1f%%)",
                responses, claims, ungrounded, claimRatio() * 100, dirtyResponses, responseRatio() * 100);
    }
}
