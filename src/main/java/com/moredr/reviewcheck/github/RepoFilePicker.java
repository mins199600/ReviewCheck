package com.moredr.reviewcheck.github;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 레포 파일 중 무엇을, 어떤 순서로 AI에 보낼지 정한다.
 *
 * <p>순서 규칙
 * <ol>
 *   <li>우선순위 단계: README → 빌드·설정(최대 8개) → 프로그램 코드 → 문서·화면 → 기타 설정·스크립트 → 테스트</li>
 *   <li>같은 단계 안에서는 기능(폴더)별로 한 개씩 돌아가며 고른다 (라운드 로빈).
 *       알파벳순으로 쭉 담으면 앞쪽 폴더가 자리를 다 차지해서 뒤쪽 기능이 통째로 빠지기 때문이다.</li>
 *   <li>같은 기능 안에서는 핵심 로직이 있는 파일(Service, Controller 등)을 먼저,
 *       필드만 있는 파일(Dto, Exception 등)을 나중에 고른다.</li>
 * </ol>
 */
final class RepoFilePicker {

    static final Set<String> SKIP_DIRS = Set.of(
            "node_modules", "build", "dist", "target", "out", "bin", "obj", ".gradle", ".idea", ".vscode",
            ".git", "vendor", "venv", ".venv", "__pycache__", ".next", "coverage", "gradle", ".mvn");

    private static final Set<String> SKIP_FILES = Set.of(
            "package-lock.json", "yarn.lock", "pnpm-lock.yaml", "gradlew", "gradlew.bat", "mvnw", "mvnw.cmd",
            "poetry.lock", "Cargo.lock", "go.sum", "composer.lock");

    private static final Set<String> CODE_EXT = Set.of(
            "java", "kt", "kts", "groovy", "scala", "py", "js", "jsx", "ts", "tsx", "vue", "svelte", "go", "rs",
            "rb", "php", "cs", "c", "h", "cpp", "hpp", "swift", "dart", "sql", "html", "css", "scss",
            "xml", "yml", "yaml", "properties", "json", "toml", "gradle", "md", "sh");

    private static final Set<String> KEY_FILES = Set.of(
            "build.gradle", "build.gradle.kts", "settings.gradle", "pom.xml", "package.json", "requirements.txt",
            "pyproject.toml", "go.mod", "cargo.toml", "dockerfile", "docker-compose.yml", "docker-compose.yaml",
            "application.properties", "application.yml", "application.yaml", "tsconfig.json", "vite.config.js",
            "vite.config.ts", "next.config.js");

    /** 기능 폴더를 정할 때 건너뛰는 "계층" 폴더 이름. user/dto 와 user/service 를 같은 user 기능으로 묶는다 */
    private static final Set<String> LAYER_DIRS = Set.of(
            "controller", "controllers", "service", "services", "impl", "repository", "repositories", "dao",
            "mapper", "mappers", "domain", "entity", "entities", "model", "models", "dto", "dtos", "vo",
            "request", "response", "exception", "exceptions", "config", "configuration", "util", "utils",
            "common", "api", "web", "handler", "handlers", "core", "support");

    /** 프로그래밍 언어 파일. 같은 "소스"라도 yml, xml, sql 같은 설정·스크립트보다 먼저 읽는다 */
    private static final Set<String> PROGRAM_EXT = Set.of(
            "java", "kt", "groovy", "scala", "py", "js", "jsx", "ts", "tsx", "vue", "svelte", "go", "rs",
            "rb", "php", "cs", "c", "h", "cpp", "hpp", "swift", "dart");

    /** 핵심 로직이 있을 가능성이 큰 파일 이름 끝 (먼저 읽음) */
    private static final List<String> CORE_SUFFIXES = List.of(
            "service", "serviceimpl", "controller", "handler", "facade", "usecase", "manager", "processor",
            "filter", "interceptor", "scheduler", "listener", "consumer", "producer", "client", "fetcher",
            "guard", "validator", "resolver", "router", "routes", "views", "store");

    /** 값만 담는 파일일 가능성이 큰 이름 끝 (나중에 읽음) */
    private static final List<String> PLAIN_SUFFIXES = List.of(
            "dto", "request", "response", "vo", "form", "exception", "error", "errors",
            "constant", "constants", "type", "types", "enum");

    static final long MAX_FILE_BYTES = 100_000;

    /**
     * 빌드·설정 파일(1단계)은 앞에서 이 개수까지만 읽는다.
     * 멀티 모듈 레포는 모듈마다 pom.xml, Dockerfile, application.yml 이 있어서
     * 제한이 없으면 설정 파일이 자리를 다 차지하고 소스 코드가 거의 들어가지 못한다.
     * 넘친 설정 파일은 소스 코드 뒤로 보낸다.
     */
    static final int MAX_LEADING_KEY_FILES = 8;

    private RepoFilePicker() {
    }

    record TreeEntry(String path, long size) {
    }

    /** 읽을 가치가 있는 파일인가 (빌드 결과물, 잠금 파일, 큰 파일, 코드가 아닌 파일 제외) */
    static boolean isReadable(TreeEntry e) {
        if (e.size() > MAX_FILE_BYTES) {
            return false;
        }
        String[] parts = e.path().split("/");
        for (int i = 0; i < parts.length - 1; i++) {
            if (SKIP_DIRS.contains(parts[i])) {
                return false;
            }
        }
        String name = parts[parts.length - 1];
        if (SKIP_FILES.contains(name) || name.endsWith(".min.js") || name.endsWith(".min.css")) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (KEY_FILES.contains(lower)) {
            return true;
        }
        int dot = lower.lastIndexOf('.');
        return dot > 0 && CODE_EXT.contains(lower.substring(dot + 1));
    }

    /**
     * 우선순위 단계. 낮을수록 먼저:
     * README(0) → 빌드·설정(1) → 프로그램 코드(2) → 문서·화면(3) → 기타 설정·스크립트(4) → 테스트(5)
     */
    static int priority(TreeEntry e) {
        String path = e.path();
        String lower = path.toLowerCase(Locale.ROOT);
        String name = lower.substring(lower.lastIndexOf('/') + 1);
        if (name.startsWith("readme")) {
            return path.contains("/") ? 1 : 0;
        }
        if (KEY_FILES.contains(name)) {
            return 1;
        }
        if (lower.contains("/test/") || lower.contains("__tests__") || lower.startsWith("test")
                || name.contains(".test.") || name.contains(".spec.")) {
            return 5;
        }
        if (name.endsWith(".md") || name.endsWith(".json") || name.endsWith(".html")
                || name.endsWith(".css") || name.endsWith(".scss")) {
            return 3;
        }
        int dot = name.lastIndexOf('.');
        String ext = dot > 0 ? name.substring(dot + 1) : "";
        // MyBatis 매퍼 XML은 SQL 로직이 있으므로 코드로 본다
        if (PROGRAM_EXT.contains(ext) || (ext.equals("xml") && name.contains("mapper"))) {
            return 2;
        }
        return 4; // yml, xml, properties, sql, sh 등 (CI 설정, k8s, 스크립트)
    }

    /** 파일 역할 점수. 낮을수록 먼저: 핵심 로직(0) → 일반(1) → 값만 담는 파일(2) */
    static int role(TreeEntry e) {
        String stem = stem(e.path());
        for (String suffix : CORE_SUFFIXES) {
            if (stem.endsWith(suffix)) {
                return 0;
            }
        }
        for (String suffix : PLAIN_SUFFIXES) {
            if (stem.endsWith(suffix)) {
                return 2;
            }
        }
        return 1;
    }

    /** 기능 폴더: 파일이 있는 폴더에서 dto, service 같은 계층 폴더를 떼어 낸 경로 */
    static String featureGroup(String path) {
        List<String> dirs = new ArrayList<>(List.of(path.split("/")));
        dirs.remove(dirs.size() - 1);
        while (!dirs.isEmpty() && LAYER_DIRS.contains(dirs.get(dirs.size() - 1).toLowerCase(Locale.ROOT))) {
            dirs.remove(dirs.size() - 1);
        }
        return String.join("/", dirs);
    }

    /**
     * 읽을 파일을 보낼 순서대로 정렬한다.
     * 단계별로 나누고, 각 단계 안에서는 기능 폴더를 돌아가며 한 개씩 꺼낸다.
     */
    static List<TreeEntry> order(List<TreeEntry> readable) {
        Map<Integer, List<TreeEntry>> byPriority = new TreeMap<>();
        for (TreeEntry e : readable) {
            byPriority.computeIfAbsent(priority(e), k -> new ArrayList<>()).add(e);
        }

        // 1단계(빌드·설정)는 얕은 경로(루트에 가까운 것)부터 정해진 개수만 앞에 두고, 나머지는 소스 뒤로 미룬다
        List<TreeEntry> keyFiles = byPriority.getOrDefault(1, new ArrayList<>());
        keyFiles.sort(Comparator.comparingInt((TreeEntry e) -> depth(e.path())).thenComparing(TreeEntry::path));
        int keep = Math.min(MAX_LEADING_KEY_FILES, keyFiles.size());
        List<TreeEntry> deferredKeyFiles = new ArrayList<>(keyFiles.subList(keep, keyFiles.size()));
        byPriority.put(1, new ArrayList<>(keyFiles.subList(0, keep)));

        // README → 앞쪽 설정 파일 → 프로그램 코드 → 뒤로 미룬 설정 파일 → 문서·화면 → 기타 설정·스크립트 → 테스트
        List<TreeEntry> result = new ArrayList<>(readable.size());
        result.addAll(byPriority.getOrDefault(0, List.of()));
        result.addAll(byPriority.get(1));
        result.addAll(roundRobinByFeature(byPriority.getOrDefault(2, List.of())));
        result.addAll(roundRobinByFeature(deferredKeyFiles));
        for (int tier = 3; tier <= 5; tier++) {
            result.addAll(roundRobinByFeature(byPriority.getOrDefault(tier, List.of())));
        }
        return result;
    }

    private static int depth(String path) {
        return (int) path.chars().filter(c -> c == '/').count();
    }

    private static List<TreeEntry> roundRobinByFeature(List<TreeEntry> tier) {
        Comparator<TreeEntry> insideFeature = Comparator.comparingInt(RepoFilePicker::role)
                .thenComparing(TreeEntry::path);

        // 기능 폴더별로 묶고, 묶음 안은 중요한 파일 순서로
        Map<String, List<TreeEntry>> groups = new TreeMap<>();
        for (TreeEntry e : tier) {
            groups.computeIfAbsent(featureGroup(e.path()), k -> new ArrayList<>()).add(e);
        }
        groups.values().forEach(g -> g.sort(insideFeature));

        // 한 바퀴에 기능 폴더마다 한 개씩. 바퀴 안에서는 핵심 파일이 있는 기능부터
        Map<String, Integer> cursor = new LinkedHashMap<>();
        groups.keySet().forEach(k -> cursor.put(k, 0));
        List<TreeEntry> result = new ArrayList<>(tier.size());
        while (result.size() < tier.size()) {
            List<TreeEntry> round = new ArrayList<>();
            for (Map.Entry<String, List<TreeEntry>> g : groups.entrySet()) {
                int i = cursor.get(g.getKey());
                if (i < g.getValue().size()) {
                    round.add(g.getValue().get(i));
                    cursor.put(g.getKey(), i + 1);
                }
            }
            round.sort(insideFeature);
            result.addAll(round);
        }
        return result;
    }

    private static String stem(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        int dot = name.indexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        return stem.replace("_", "").replace("-", "");
    }
}
