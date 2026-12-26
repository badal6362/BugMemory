package com.bugmemory.ingest;

import com.bugmemory.config.BugMemoryProperties;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Enforces an outbound host allowlist on every GitHub API request and
 * pagination {@code Link} URL to prevent SSRF or credential leakage.
 */
@Component
public class GitHubHostValidator {

    private final Set<String> allowedHosts;

    public GitHubHostValidator(BugMemoryProperties properties) {
        List<String> configured = properties.github().allowedHosts();
        this.allowedHosts = (configured == null ? List.<String>of("api.github.com", "github.com") : configured)
                .stream()
                .map(h -> h.trim().toLowerCase(Locale.ROOT))
                .filter(h -> !h.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    public void validateUri(URI uri) {
        if (uri == null || uri.getHost() == null) {
            throw new IllegalArgumentException("GitHub URI must contain a valid host");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);

        if (!allowedHosts.contains(host)) {
            throw new IllegalArgumentException("Disallowed GitHub host: " + host);
        }

        boolean isLocalTestHost = "localhost".equals(host) || "127.0.0.1".equals(host);
        if (!"https".equals(scheme) && !(isLocalTestHost && "http".equals(scheme))) {
            throw new IllegalArgumentException("GitHub requests must use HTTPS");
        }
    }
}
