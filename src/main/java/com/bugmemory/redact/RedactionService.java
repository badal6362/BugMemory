package com.bugmemory.redact;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Redacts secrets, credentials, and personal data from untrusted text before
 * database persistence, chunking, embedding, LLM calls, or audit logging.
 */
@Service
public class RedactionService {

    private record Rule(Pattern pattern, String replacement) {
    }

    private static final List<Rule> RULES = List.of(
            // PEM private keys (multiline)
            new Rule(
                    Pattern.compile("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----"),
                    "[REDACTED_PRIVATE_KEY]"
            ),
            // GitHub PATs / OAuth / App tokens
            new Rule(
                    Pattern.compile("\\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,})\\b"),
                    "[REDACTED_TOKEN]"
            ),
            // AWS Access Key IDs
            new Rule(
                    Pattern.compile("\\b(?:AKIA|ASIA)[0-9A-Z]{16,24}\\b"),
                    "[REDACTED_AWS_KEY]"
            ),
            // API keys (OpenAI, Anthropic, Google AIza, HuggingFace, Slack, Stripe)
            new Rule(
                    Pattern.compile("\\b(?:sk-ant-[A-Za-z0-9_-]{16,}|sk-[A-Za-z0-9_-]{16,}|AIza[0-9A-Za-z_-]{30,}|hf_[A-Za-z0-9]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}|[rs]k_live_[A-Za-z0-9]{16,})\\b"),
                    "[REDACTED_API_KEY]"
            ),
            // JWTs (header.payload.signature)
            new Rule(
                    Pattern.compile("\\beyJ[A-Za-z0-9_-]{5,}\\.eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\b"),
                    "[REDACTED_JWT]"
            ),
            // Authorization / X-API-Key headers
            new Rule(
                    Pattern.compile("(?i)((?:Authorization|X-API-Key)\\s*:\\s*(?:(?:Bearer|Basic)\\s+)?)[^\\s\"']+"),
                    "$1[REDACTED_AUTH]"
            ),
            new Rule(
                    Pattern.compile("(?i)\\b(Bearer\\s+)[A-Za-z0-9._~+/-]{16,}=*"),
                    "$1[REDACTED_AUTH]"
            ),
            // Credentials embedded in URLs (https://user:pass@host, jdbc:postgresql://...)
            new Rule(
                    Pattern.compile("([a-zA-Z][a-zA-Z0-9+.-]*://)[^/\\s:@]+:[^/\\s@]+@"),
                    "$1[REDACTED_CREDENTIALS]@"
            ),
            // Key/value or JSON secret assignments (preserving earlier specific tags)
            new Rule(
                    Pattern.compile("(?i)(\"?(?:password|passwd|pwd|secret|client_secret|api_key|apikey|access_token|refresh_token|private_key|auth_token|webhook_secret|aws_secret_access_key)\"?\\s*[:=]\\s*\"?)(?!\\[REDACTED_)([^\"'\\s,;}{]+)(\"?)"),
                    "$1[REDACTED_SECRET]$3"
            ),
            // Email addresses
            new Rule(
                    Pattern.compile("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b"),
                    "[REDACTED_EMAIL]"
            ),
            // IPv4 addresses
            new Rule(
                    Pattern.compile("\\b(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\b"),
                    "[REDACTED_IP]"
            )
    );

    public String redact(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String result = input;
        for (Rule rule : RULES) {
            result = rule.pattern().matcher(result).replaceAll(rule.replacement());
        }
        return result;
    }
}
