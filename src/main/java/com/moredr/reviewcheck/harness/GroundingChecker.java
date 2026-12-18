package com.moredr.reviewcheck.harness;

import com.moredr.reviewcheck.github.RepoFile;
import com.moredr.reviewcheck.github.RepoSnapshot;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 면접관(AI) 응답이 언급한 코드 이름이 실제 레포에 있는지 코드로 검사한다.
 *
 * 왜 필요한가
 * - 프롬프트로 "없는 것을 지어내지 마"라고 부탁하는 것만으로는 보장이 안 된다.
 * - 그래서 응답에서 코드처럼 쓴 이름(`UserService`, `login()`, `src/.../A.java`)을 뽑아
 *   AI에게 넘긴 레포 내용(파일 목록 + 파일 본문)에 실제로 나오는지 대조한다.
 * - AI 호출 없이 문자열 비교만 하므로 비용이 들지 않고, 같은 입력이면 항상 같은 결과가 나온다.
 *
 * 무엇을 검사하나 (보수적으로: 확실히 코드 이름인 것만)
 * - 백틱(`...`)으로 감싼 인라인 코드 중, 코드 이름 모양인 것
 *   · 대소문자가 섞인 이름(camelCase, PascalCase), 밑줄 이름(snake_case), 상수(UPPER_CASE)
 *   · 점·슬래시가 들어간 이름(Foo.bar, src/a/B.java), 괄호로 끝나는 호출(login())
 * - 코드 블록(```...```)은 개선 예시 코드일 때가 많아 검사하지 않는다.
 * - 'redis', 'null' 같은 소문자 한 단어는 일반 용어일 수 있어 검사하지 않는다.
 *
 * 판정
 * - 경로처럼 보이면: 파일 목록에 그 경로가 있거나, 마지막 파일 이름이 레포 어딘가에 나오면 통과
 * - Foo.bar 처럼 점으로 이어지면: 각 조각이 모두 레포에 나와야 통과
 *   (단, 파일 확장자(.java 등)와 흔한 꼬리(.class 등)는 조각으로 보지 않는다)
 */
public final class GroundingChecker {

    private static final Pattern FENCED = Pattern.compile("(?s)```.*?```");
    private static final Pattern INLINE = Pattern.compile("`([^`\\n]{1,120})`");
    private static final Pattern IDENT = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");

    /** 점으로 나눈 조각 중 검사하지 않을 것 (확장자, 흔한 접미사) */
    private static final Set<String> IGNORED_PARTS = Set.of(
            "java", "kt", "xml", "yml", "yaml", "properties", "json", "md", "html", "js", "ts", "css",
            "sql", "gradle", "class", "length", "size");

    private GroundingChecker() {
    }

    public static GroundingReport check(String response, RepoSnapshot snapshot) {
        return check(response, corpusOf(snapshot));
    }

    /** 레포 내용 전체(파일 목록 + 경로 + 본문)를 하나의 검색 대상 문자열로 만든다. */
    public static String corpusOf(RepoSnapshot snapshot) {
        StringBuilder sb = new StringBuilder();
        sb.append(snapshot.treeListing()).append('\n');
        for (RepoFile f : snapshot.files()) {
            sb.append(f.path()).append('\n').append(f.content()).append('\n');
        }
        return sb.toString();
    }

    public static GroundingReport check(String response, String corpus) {
        String text = response == null ? "" : FENCED.matcher(response).replaceAll(" ");
        Set<String> claims = new LinkedHashSet<>();
        Matcher m = INLINE.matcher(text);
        while (m.find()) {
            String raw = m.group(1).strip();
            String token = normalize(raw);
            boolean isCall = raw.matches("[A-Za-z_$][\\w$.]*\\(.*\\)");
            if (looksLikeCodeName(token) || (isCall && token.length() >= 3)) {
                claims.add(token);
            }
        }
        List<String> ungrounded = new ArrayList<>();
        for (String claim : claims) {
            if (!isGrounded(claim, corpus)) {
                ungrounded.add(claim);
            }
        }
        return new GroundingReport(List.copyOf(claims), List.copyOf(ungrounded));
    }

    /** 앞뒤 기호와 호출 괄호·인자를 걷어 낸다. 예: "login(user)" → "login", "@Transactional" → "Transactional" */
    static String normalize(String raw) {
        String s = raw.strip();
        int paren = s.indexOf('(');
        if (paren > 0) {
            s = s.substring(0, paren);
        }
        s = s.replaceAll("^[@#:]+", "").replaceAll("[;,:]+$", "");
        return s.strip();
    }

    static boolean looksLikeCodeName(String token) {
        if (token.length() < 3 || token.contains(" ")) {
            return false;
        }
        if (token.contains("/") || token.contains(".")) {
            return IDENT.matcher(token).find();
        }
        if (!IDENT.matcher(token).matches()) {
            return false;
        }
        boolean hasUpper = !token.equals(token.toLowerCase(Locale.ROOT));
        boolean hasLower = !token.equals(token.toUpperCase(Locale.ROOT));
        boolean mixedCase = hasUpper && hasLower;
        boolean upperConstant = hasUpper && !hasLower && token.contains("_");
        return mixedCase || upperConstant || token.contains("_");
    }

    static boolean isGrounded(String claim, String corpus) {
        if (corpus.contains(claim)) {
            return true;
        }
        if (claim.contains("/")) {
            String fileName = claim.substring(claim.lastIndexOf('/') + 1);
            return !fileName.isEmpty() && corpus.contains(fileName);
        }
        if (claim.contains(".")) {
            for (String part : claim.split("\\.")) {
                if (part.isEmpty() || IGNORED_PARTS.contains(part.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                if (!corpus.contains(part)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }
}
