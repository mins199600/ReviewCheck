package com.moredr.reviewcheck.github;

import com.moredr.reviewcheck.github.RepoFilePicker.TreeEntry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * GitHub 공개 레포에서 파일 목록과 주요 파일 내용을 가져온다.
 */
@Component
public class GithubRepoFetcher {

    private static final Pattern REPO_URL = Pattern.compile(
            "^(?:https?://)?(?:www\\.)?github\\.com/([\\w.-]+)/([\\w.-]+?)(?:\\.git)?(?:/tree/([^/?#]+))?(?:[/?#].*)?$");

    private static final int MAX_TREE_LINES = 400;
    /** 한 번에 동시에 받아올 파일 수 */
    private static final int FETCH_BATCH = 16;

    private final ExecutorService fetchPool = Executors.newFixedThreadPool(8, runnable -> {
        Thread thread = new Thread(runnable, "github-fetch");
        thread.setDaemon(true);
        return thread;
    });

    private final RestClient rest;
    private final JsonMapper json = JsonMapper.builder().build();
    private final String token;
    private final int maxFiles;
    private final int maxChars;

    public GithubRepoFetcher(@Value("${github.token:}") String token,
                             @Value("${github.max-files:60}") int maxFiles,
                             @Value("${github.max-chars:200000}") int maxChars) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.rest = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent", "ReviewCheck-mock-interview")
                .build();
        this.token = token == null ? "" : token.trim();
        this.maxFiles = maxFiles;
        this.maxChars = maxChars;
    }

    public RepoSnapshot fetch(String repoUrl) {
        RepoRef ref = parse(repoUrl);

        JsonNode repoInfo = getJson(URI.create("https://api.github.com/repos/" + ref.owner() + "/" + ref.repo()));
        String branch = ref.branch() != null ? ref.branch() : repoInfo.path("default_branch").asString("main");
        String description = repoInfo.path("description").asString("");

        JsonNode tree = getJson(URI.create("https://api.github.com/repos/" + ref.owner() + "/" + ref.repo()
                + "/git/trees/" + UriUtils.encodePathSegment(branch, StandardCharsets.UTF_8) + "?recursive=1"));

        List<TreeEntry> blobs = new ArrayList<>();
        for (JsonNode node : tree.path("tree")) {
            if ("blob".equals(node.path("type").asString(""))) {
                blobs.add(new TreeEntry(node.path("path").asString(), node.path("size").asLong(0)));
            }
        }
        if (blobs.isEmpty()) {
            throw new RepoFetchException("레포에 파일이 없어요.");
        }

        // 읽을 파일을 고르고, 기능별로 골고루 + 핵심 파일 먼저 순서로 정렬 (RepoFilePicker 참고)
        List<TreeEntry> candidates = RepoFilePicker.order(
                blobs.stream().filter(RepoFilePicker::isReadable).toList());

        // 우선순위 순서는 지키면서, 파일 내용은 묶음 단위로 동시에 받아온다
        List<RepoFile> files = new ArrayList<>();
        int usedChars = 0;
        outer:
        for (int start = 0; start < candidates.size(); start += FETCH_BATCH) {
            List<TreeEntry> batch = candidates.subList(start, Math.min(start + FETCH_BATCH, candidates.size()));
            List<CompletableFuture<String>> contents = batch.stream()
                    .map(entry -> CompletableFuture.supplyAsync(() -> getRaw(ref, branch, entry.path()), fetchPool))
                    .toList();
            for (int i = 0; i < batch.size(); i++) {
                if (files.size() >= maxFiles || usedChars >= maxChars) {
                    contents.forEach(f -> f.cancel(true));
                    break outer;
                }
                String content = contents.get(i).join();
                if (content == null || content.isBlank()) {
                    continue;
                }
                if (usedChars + content.length() > maxChars) {
                    continue; // 너무 큰 파일은 건너뛰고 다음 파일을 본다
                }
                files.add(new RepoFile(batch.get(i).path(), content));
                usedChars += content.length();
            }
        }

        String treeListing = blobs.stream()
                .map(TreeEntry::path)
                .filter(p -> Arrays.stream(p.split("/")).noneMatch(RepoFilePicker.SKIP_DIRS::contains))
                .limit(MAX_TREE_LINES)
                .collect(Collectors.joining("\n"));

        return new RepoSnapshot(ref.owner(), ref.repo(), branch, description, blobs.size(),
                candidates.size(), treeListing, files, tree.path("truncated").asBoolean(false));
    }

    static RepoRef parse(String repoUrl) {
        if (repoUrl == null) {
            throw new RepoFetchException("GitHub 링크를 입력해 주세요.");
        }
        Matcher m = REPO_URL.matcher(repoUrl.trim());
        if (!m.matches()) {
            throw new RepoFetchException("https://github.com/아이디/레포이름 형식의 링크를 넣어 주세요.");
        }
        return new RepoRef(m.group(1), m.group(2), m.group(3));
    }

    private JsonNode getJson(URI uri) {
        try {
            String body = rest.get().uri(uri)
                    .header("Accept", "application/vnd.github+json")
                    .headers(h -> {
                        if (!token.isEmpty()) {
                            h.setBearerAuth(token);
                        }
                    })
                    .retrieve()
                    .body(String.class);
            return json.readTree(body);
        } catch (HttpClientErrorException.NotFound e) {
            throw new RepoFetchException("레포를 찾을 수 없어요. 공개 레포인지, 링크가 맞는지 확인해 주세요.");
        } catch (HttpClientErrorException.Forbidden | HttpClientErrorException.TooManyRequests e) {
            throw new RepoFetchException("GitHub API 요청 한도를 넘었어요. 잠시 후 다시 하거나 GITHUB_TOKEN 환경변수를 설정해 주세요.");
        } catch (RestClientException e) {
            throw new RepoFetchException("GitHub에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
        }
    }

    private String getRaw(RepoRef ref, String branch, String path) {
        String encodedPath = Arrays.stream(path.split("/"))
                .map(s -> UriUtils.encodePathSegment(s, StandardCharsets.UTF_8))
                .collect(Collectors.joining("/"));
        URI uri = URI.create("https://raw.githubusercontent.com/" + ref.owner() + "/" + ref.repo() + "/"
                + UriUtils.encodePathSegment(branch, StandardCharsets.UTF_8) + "/" + encodedPath);
        try {
            byte[] bytes = rest.get().uri(uri)
                    .headers(h -> {
                        if (!token.isEmpty()) {
                            h.setBearerAuth(token);
                        }
                    })
                    .retrieve()
                    .body(byte[].class);
            if (bytes == null) {
                return null;
            }
            for (int i = 0; i < Math.min(bytes.length, 1000); i++) {
                if (bytes[i] == 0) {
                    return null; // 바이너리 파일
                }
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (RestClientException e) {
            return null; // 한 파일 실패는 건너뛴다
        }
    }

    record RepoRef(String owner, String repo, String branch) {
    }
}
