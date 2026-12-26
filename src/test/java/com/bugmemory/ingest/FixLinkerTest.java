package com.bugmemory.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.bugmemory.ingest.GitHubModels.FixLinkCandidate;
import com.bugmemory.ingest.GitHubModels.GitHubCommitDto;
import com.bugmemory.ingest.GitHubModels.GitHubIssueDto;
import com.bugmemory.ingest.GitHubModels.GitHubPullRequestDto;
import com.bugmemory.ingest.GitHubModels.LinkSource;
import com.bugmemory.ingest.GitHubModels.TimelineEventDto;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FixLinkerTest {

    private final FixLinker linker = new FixLinker();

    @Test
    void linksExplicitClosingKeywordsAndCrossReferencesWithConfidenceAndNeverGuesses() {
        Instant now = Instant.parse("2026-12-05T10:00:00Z");
        List<GitHubIssueDto> issues = List.of(
                new GitHubIssueDto(10, "NPE", "trace", "closed", "url/10", now),
                new GitHubIssueDto(11, "Timeout", "trace", "closed", "url/11", now),
                new GitHubIssueDto(12, "Auth bug", "trace", "closed", "url/12", now),
                new GitHubIssueDto(13, "Leak", "trace", "closed", "url/13", now),
                new GitHubIssueDto(99, "Unlinked bug", "trace", "closed", "url/99", now)
        );
        Map<Integer, List<TimelineEventDto>> timelines = Map.of(
                10, List.of(new TimelineEventDto("closed", "sha-10", null, null, null, null)),
                11, List.of(new TimelineEventDto("cross-referenced", null, 201, "acme/app", true, "sha-11")),
                99, List.of(new TimelineEventDto("cross-referenced", null, 300, "acme/app", false, "sha-unmerged"))
        );
        List<GitHubPullRequestDto> prs = List.of(
                new GitHubPullRequestDto(202, "Fix auth", "Closes acme/app#12", "closed", now, "sha-12", "pr/202", now),
                new GitHubPullRequestDto(300, "WIP", "Fixes #99", "closed", null, "sha-unmerged", "pr/300", now)
        );
        List<GitHubCommitDto> commits = List.of(
                new GitHubCommitDto("sha-13", "Resolves #13", "", List.of(), "c/13", now),
                new GitHubCommitDto("sha-related", "Related to #99 and fixes other/repo#99", "", List.of(), "c/99", now)
        );

        List<FixLinkCandidate> links = linker.extractExplicitLinks("acme/app", issues, timelines, prs, commits);

        assertThat(links).hasSize(4);
        assertThat(links).noneMatch(l -> l.issueNumber() == 99);
        assertThat(links).anyMatch(l -> l.issueNumber() == 10
                && l.linkSource() == LinkSource.ISSUE_TIMELINE_CLOSED
                && l.linkConfidence().compareTo(new BigDecimal("1.00")) == 0
                && l.commitUrl().equals("https://github.com/acme/app/commit/sha-10"));
        assertThat(links).anyMatch(l -> l.issueNumber() == 11
                && l.linkSource() == LinkSource.ISSUE_TIMELINE_PR_CROSS_REF
                && l.linkConfidence().compareTo(new BigDecimal("0.95")) == 0);
        assertThat(links).anyMatch(l -> l.issueNumber() == 12
                && l.linkSource() == LinkSource.PR_CLOSING_KEYWORD
                && l.linkConfidence().compareTo(new BigDecimal("0.90")) == 0);
        assertThat(links).anyMatch(l -> l.issueNumber() == 13
                && l.linkSource() == LinkSource.COMMIT_CLOSING_KEYWORD
                && l.linkConfidence().compareTo(new BigDecimal("0.90")) == 0);
    }
}
