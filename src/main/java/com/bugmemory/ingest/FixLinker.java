package com.bugmemory.ingest;

import com.bugmemory.ingest.GitHubModels.FixLinkCandidate;
import com.bugmemory.ingest.GitHubModels.GitHubCommitDto;
import com.bugmemory.ingest.GitHubModels.GitHubIssueDto;
import com.bugmemory.ingest.GitHubModels.GitHubPullRequestDto;
import com.bugmemory.ingest.GitHubModels.LinkSource;
import com.bugmemory.ingest.GitHubModels.TimelineEventDto;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Links closed issues to fixing commits strictly from explicit GitHub
 * closing keywords ({@code fixes/closes/resolves #N}) and cross-reference/closed
 * timeline events. Never guesses links heuristically.
 */
@Service
public class FixLinker {

    private static final Pattern CLOSING_KEYWORD_PATTERN = Pattern.compile(
            "(?i)\\b(?:fix(?:e[sd])?|close[sd]?|resolve[sd]?)\\s*:?\\s*(?:([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+))?#(\\d+)\\b"
    );

    public List<FixLinkCandidate> extractExplicitLinks(
            String repoFullName,
            List<GitHubIssueDto> knownClosedIssues,
            Map<Integer, List<TimelineEventDto>> issueTimelines,
            List<GitHubPullRequestDto> mergedPullRequests,
            List<GitHubCommitDto> commits
    ) {
        Set<Integer> knownIssueNumbers = new HashSet<>();
        for (GitHubIssueDto issue : knownClosedIssues) {
            knownIssueNumbers.add(issue.number());
        }

        Map<Integer, GitHubPullRequestDto> prsByNumber = new LinkedHashMap<>();
        for (GitHubPullRequestDto pr : mergedPullRequests) {
            if (pr.mergedAt() != null && hasText(pr.mergeCommitSha())) {
                prsByNumber.put(pr.number(), pr);
            }
        }

        Map<String, FixLinkCandidate> deduplicated = new LinkedHashMap<>();

        // 1. Explicit timeline closed commit or cross-referenced merged PR
        for (GitHubIssueDto issue : knownClosedIssues) {
            for (TimelineEventDto event : issueTimelines.getOrDefault(issue.number(), List.of())) {
                if ("closed".equalsIgnoreCase(event.event()) && hasText(event.commitId())) {
                    addCandidate(deduplicated, new FixLinkCandidate(
                            issue.number(),
                            null,
                            event.commitId(),
                            canonicalCommitUrl(repoFullName, event.commitId()),
                            LinkSource.ISSUE_TIMELINE_CLOSED,
                            LinkSource.ISSUE_TIMELINE_CLOSED.confidence(),
                            "timeline:closed:" + event.commitId()
                    ));
                } else if ("cross-referenced".equalsIgnoreCase(event.event())
                        && Boolean.TRUE.equals(event.sourcePrMerged())
                        && event.sourcePrNumber() != null
                        && sameRepoOrUnspecified(repoFullName, event.sourceRepoFullName())) {
                    String sha = hasText(event.sourcePrMergeCommitSha())
                            ? event.sourcePrMergeCommitSha()
                            : (prsByNumber.containsKey(event.sourcePrNumber())
                                    ? prsByNumber.get(event.sourcePrNumber()).mergeCommitSha()
                                    : null);
                    if (hasText(sha)) {
                        addCandidate(deduplicated, new FixLinkCandidate(
                                issue.number(),
                                event.sourcePrNumber(),
                                sha,
                                canonicalCommitUrl(repoFullName, sha),
                                LinkSource.ISSUE_TIMELINE_PR_CROSS_REF,
                                LinkSource.ISSUE_TIMELINE_PR_CROSS_REF.confidence(),
                                "timeline:cross-referenced:pr#" + event.sourcePrNumber()
                        ));
                    }
                }
            }
        }

        // 2. Explicit "fixes/closes/resolves #N" in merged PR title/body
        for (GitHubPullRequestDto pr : prsByNumber.values()) {
            String prText = safe(pr.title()) + "\n" + safe(pr.body());
            for (Integer issueNumber : extractClosingIssueNumbers(repoFullName, prText)) {
                if (knownIssueNumbers.contains(issueNumber)) {
                    addCandidate(deduplicated, new FixLinkCandidate(
                            issueNumber,
                            pr.number(),
                            pr.mergeCommitSha(),
                            canonicalCommitUrl(repoFullName, pr.mergeCommitSha()),
                            LinkSource.PR_CLOSING_KEYWORD,
                            LinkSource.PR_CLOSING_KEYWORD.confidence(),
                            "pr#" + pr.number() + "->issue#" + issueNumber
                    ));
                }
            }
        }

        // 3. Explicit "fixes/closes/resolves #N" in commit message
        for (GitHubCommitDto commit : commits) {
            if (!hasText(commit.sha())) {
                continue;
            }
            for (Integer issueNumber : extractClosingIssueNumbers(repoFullName, safe(commit.message()))) {
                if (knownIssueNumbers.contains(issueNumber)) {
                    addCandidate(deduplicated, new FixLinkCandidate(
                            issueNumber,
                            null,
                            commit.sha(),
                            canonicalCommitUrl(repoFullName, commit.sha()),
                            LinkSource.COMMIT_CLOSING_KEYWORD,
                            LinkSource.COMMIT_CLOSING_KEYWORD.confidence(),
                            "commit:" + commit.sha() + "->issue#" + issueNumber
                    ));
                }
            }
        }

        return new ArrayList<>(deduplicated.values());
    }

    public List<Integer> extractClosingIssueNumbers(String repoFullName, String text) {
        if (!hasText(text)) {
            return List.of();
        }
        List<Integer> numbers = new ArrayList<>();
        Matcher matcher = CLOSING_KEYWORD_PATTERN.matcher(text);
        while (matcher.find()) {
            String targetRepo = matcher.group(1);
            if (!sameRepoOrUnspecified(repoFullName, targetRepo)) {
                continue;
            }
            numbers.add(Integer.parseInt(matcher.group(2)));
        }
        return numbers;
    }

    public static String canonicalCommitUrl(String repoFullName, String sha) {
        return "https://github.com/" + repoFullName + "/commit/" + sha;
    }

    private static void addCandidate(Map<String, FixLinkCandidate> map, FixLinkCandidate candidate) {
        String key = candidate.issueNumber() + ":" + candidate.commitSha();
        map.putIfAbsent(key, candidate);
    }

    private static boolean sameRepoOrUnspecified(String repoFullName, String candidateRepo) {
        return !hasText(candidateRepo) || candidateRepo.equalsIgnoreCase(repoFullName);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
