package com.bugmemory.ingest;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.config.BugMemoryProperties.AiProperties;
import com.bugmemory.config.BugMemoryProperties.GitHubProperties;
import com.bugmemory.config.BugMemoryProperties.SearchProperties;
import com.bugmemory.config.BugMemoryProperties.SecurityProperties;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;

class GitHubHostValidatorTest {

    private final GitHubHostValidator validator = new GitHubHostValidator(new BugMemoryProperties(
            new GitHubProperties("https://api.github.com", List.of("api.github.com", "github.com"), "", "", 10, 16000, 12000),
            new SearchProperties(3, 60, 0.012, 1.4, 1.0, 1.0, 0.008),
            new AiProperties(50000, 3500, 500, 1536),
            new SecurityProperties("", "admin", "", "", 60, 32768, true)
    ));

    @Test
    void allowsHttpsAllowlistedHostsAndRejectsSsrfOrPlainHttp() {
        assertThatCode(() -> validator.validateUri(URI.create("https://api.github.com/repos/acme/app/issues")))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> validator.validateUri(URI.create("http://api.github.com/repos/acme/app")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HTTPS");

        assertThatThrownBy(() -> validator.validateUri(URI.create("https://169.254.169.254/latest/meta-data")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Disallowed GitHub host");

        assertThatThrownBy(() -> validator.validateUri(URI.create("https://evil.attacker.example/api")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Disallowed GitHub host");
    }
}
