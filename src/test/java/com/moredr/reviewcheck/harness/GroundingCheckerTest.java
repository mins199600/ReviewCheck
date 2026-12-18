package com.moredr.reviewcheck.harness;

import com.moredr.reviewcheck.github.RepoFile;
import com.moredr.reviewcheck.github.RepoSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroundingCheckerTest {

    private static final RepoSnapshot REPO = new RepoSnapshot("me", "shop", "main", null, 2, 2,
            "src/main/java/shop/UserService.java\nsrc/main/resources/application.properties",
            List.of(new RepoFile("src/main/java/shop/UserService.java", """
                    public class UserService {
                        private final PasswordEncoder passwordEncoder;
                        public User login(String id, String pw) { return null; }
                        private static final int MAX_RETRY = 5;
                    }
                    """)),
            false);

    @Test
    void passesNamesThatExistInRepo() {
        GroundingReport r = GroundingChecker.check(
                "`UserService`의 `login()`에서 `passwordEncoder`와 `MAX_RETRY`를 어떻게 쓰나요?", REPO);
        assertEquals(List.of("UserService", "login", "passwordEncoder", "MAX_RETRY"), r.claims());
        assertTrue(r.clean());
    }

    @Test
    void flagsNamesThatDoNotExist() {
        GroundingReport r = GroundingChecker.check(
                "`UserService`는 `JwtTokenProvider`로 토큰을 만들고 `refreshToken()`을 호출합니다.", REPO);
        assertEquals(List.of("JwtTokenProvider", "refreshToken"), r.ungrounded());
        assertEquals(2.0 / 3, r.ungroundedRatio(), 1e-9);
    }

    @Test
    void checksEveryPartOfDottedNames() {
        assertTrue(GroundingChecker.check("`UserService.login`", REPO).clean());
        assertEquals(List.of("UserService.logout"),
                GroundingChecker.check("`UserService.logout`", REPO).ungrounded());
    }

    @Test
    void checksPathsByFileName() {
        assertTrue(GroundingChecker.check("`src/main/java/shop/UserService.java` 파일", REPO).clean());
        assertTrue(GroundingChecker.check("`shop/UserService.java`", REPO).clean());
        assertFalse(GroundingChecker.check("`src/main/java/shop/OrderService.java`", REPO).clean());
    }

    @Test
    void ignoresPlainWordsAndCodeBlocks() {
        GroundingReport r = GroundingChecker.check("""
                `redis`나 `null` 같은 일반 단어, `@Transactional`처럼 없는 것도 코드 블록 안이면 무시합니다.
                ```java
                @Transactional
                public void SomethingMissing() {}
                ```
                """, REPO);
        assertEquals(List.of("Transactional"), r.claims());
        assertEquals(List.of("Transactional"), r.ungrounded());
    }

    @Test
    void noClaimsMeansZeroRatio() {
        GroundingReport r = GroundingChecker.check("코드 이름 없이 설명만 한 응답", REPO);
        assertTrue(r.claims().isEmpty());
        assertEquals(0.0, r.ungroundedRatio());
    }

    @Test
    void summarizesManyReports() {
        EvalSummary s = EvalSummary.of(List.of(
                GroundingChecker.check("`UserService` `login()`", REPO),
                GroundingChecker.check("`UserService` `JwtTokenProvider`", REPO)));
        assertEquals(4, s.claims());
        assertEquals(1, s.ungrounded());
        assertEquals(1, s.dirtyResponses());
        assertEquals(0.25, s.claimRatio(), 1e-9);
        assertEquals(0.5, s.responseRatio(), 1e-9);
    }
}
