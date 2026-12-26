package com.bugmemory.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.config.BugMemoryProperties.AiProperties;
import com.bugmemory.config.BugMemoryProperties.GitHubProperties;
import com.bugmemory.config.BugMemoryProperties.SearchProperties;
import com.bugmemory.config.BugMemoryProperties.SecurityProperties;
import com.bugmemory.ingest.GitHubModels.GitHubCommitDto;
import com.bugmemory.ingest.GitHubModels.GitHubIssueDto;
import com.bugmemory.ingest.GitHubModels.PaginatedResult;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class GitHubApiClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static BugMemoryProperties props(int maxBody, int maxDiff) {
        return new BugMemoryProperties(
                new GitHubProperties("https://api.github.com", List.of("api.github.com"), "global-ro-token", "", 10, maxBody, maxDiff),
                new SearchProperties(3, 60, 0.012, 1.4, 1.0, 1.0, 0.008),
                new AiProperties(50000, 3500, 500, 1536),
                new SecurityProperties("", "admin", "", "", 60, 32768, true)
        );
    }

    @Test
    void handlesEtag304NotModifiedAndPerRepoTokenOverride() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BugMemoryProperties props = props(1000, 1000);
        GitHubApiClient client = new GitHubApiClient(
                builder, objectMapper, props, new GitHubHostValidator(props),
                Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC), d -> {}
        );

        server.expect(requestTo("https://api.github.com/repos/acme/app/issues?state=closed&sort=updated&direction=asc&per_page=100"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer repo-scoped-token"))
                .andExpect(header(HttpHeaders.IF_NONE_MATCH, "\"etag-v1\""))
                .andRespond(withStatus(HttpStatus.NOT_MODIFIED));

        PaginatedResult<GitHubIssueDto> result = client.fetchClosedIssues(
                "acme", "app", null, "\"etag-v1\"", "repo-scoped-token");

        server.verify();
        assertThat(result.notModified()).isTrue();
        assertThat(result.items()).isEmpty();
    }

    @Test
    void rejectsMaliciousPaginationNextLinkOutsideAllowlist() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BugMemoryProperties props = props(1000, 1000);
        GitHubApiClient client = new GitHubApiClient(
                builder, objectMapper, props, new GitHubHostValidator(props),
                Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC), d -> {}
        );

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.LINK, "<https://evil.example.com/steal-token>; rel=\"next\"");
        server.expect(requestTo("https://api.github.com/repos/acme/app/issues?state=closed&sort=updated&direction=asc&per_page=100"))
                .andRespond(withSuccess("""
                        [{"number": 1, "title": "Bug", "body": "NPE", "state": "closed",
                          "html_url": "https://github.com/acme/app/issues/1", "updated_at": "2026-12-01T10:00:00Z"}]
                        """, MediaType.APPLICATION_JSON).headers(headers));

        assertThatThrownBy(() -> client.fetchClosedIssues("acme", "app", null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Disallowed GitHub host");
        server.verify();
    }

    @Test
    void retriesRateLimitAndCapsCommitDiff() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        List<Duration> sleeps = new ArrayList<>();
        BugMemoryProperties props = props(1000, 1000);
        GitHubApiClient client = new GitHubApiClient(
                builder, objectMapper, props, new GitHubHostValidator(props),
                Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC), sleeps::add
        );

        HttpHeaders rateHeaders = new HttpHeaders();
        rateHeaders.set(HttpHeaders.RETRY_AFTER, "2");
        server.expect(requestTo("https://api.github.com/repos/acme/app/commits/sha1"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).headers(rateHeaders));

        String bigPatch = "+" + "a".repeat(1400);
        server.expect(requestTo("https://api.github.com/repos/acme/app/commits/sha1"))
                .andRespond(withSuccess("""
                        {
                          "sha": "sha1",
                          "html_url": "https://github.com/acme/app/commit/sha1",
                          "commit": {"message": "Fix NPE", "committer": {"date": "2026-12-05T10:00:00Z"}},
                          "files": [{"filename": "App.java", "patch": "%s"}]
                        }
                        """.formatted(bigPatch), MediaType.APPLICATION_JSON));

        GitHubCommitDto commit = client.fetchCommitDetail("acme", "app", "sha1", null);
        server.verify();
        assertThat(sleeps).containsExactly(Duration.ofSeconds(2));
        assertThat(commit.diff()).endsWith("...[truncated]");
    }
}
