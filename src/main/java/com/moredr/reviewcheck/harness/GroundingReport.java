package com.moredr.reviewcheck.harness;

import java.util.List;

/**
 * 응답 1건의 근거 검사 결과.
 *
 * @param claims     응답이 코드 이름으로 언급한 것 (중복 제거)
 * @param ungrounded 그중 레포에서 찾지 못한 것 = 할루시네이션 후보
 */
public record GroundingReport(List<String> claims, List<String> ungrounded) {

    /** 근거 없는 식별자 비율 (0.0 ~ 1.0). 언급한 이름이 없으면 0. */
    public double ungroundedRatio() {
        return claims.isEmpty() ? 0.0 : (double) ungrounded.size() / claims.size();
    }

    public boolean clean() {
        return ungrounded.isEmpty();
    }
}
