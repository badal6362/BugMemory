package com.bugmemory.parse;

import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Strips volatile log noise (timestamps, thread brackets, UUIDs, correlation IDs,
 * object identity hashes, hex addresses, and long numeric entity IDs).
 */
@Component
public class NoiseStripper {

    private static final Pattern TIMESTAMP_PATTERN = Pattern.compile(
            "\\b\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d{1,9})?(?:Z|[+-]\\d{2}:?\\d{2})?\\b"
    );

    private static final Pattern THREAD_BRACKET_PATTERN = Pattern.compile(
            "\\[(?:http-nio-[^\\]]+|exec-[^\\]]+|pool-[^\\]]+|thread-[^\\]]+|main|ForkJoinPool[^\\]]*)\\]"
    );

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b"
    );

    private static final Pattern CORRELATION_ID_PATTERN = Pattern.compile(
            "(?i)\\b(traceId|spanId|requestId|correlationId|sessionId|txId|jobId|taskId|userId|accountId|orderId|id)\\s*([:=])\\s*[A-Za-z0-9._-]+"
    );

    private static final Pattern OBJECT_HASH_PATTERN = Pattern.compile("@[0-9a-fA-F]{4,16}\\b");
    private static final Pattern HEX_LITERAL_PATTERN = Pattern.compile("\\b0x[0-9a-fA-F]{4,16}\\b");
    private static final Pattern LONG_NUMERIC_ID_PATTERN = Pattern.compile("(?<![A-Za-z0-9_.])\\d{4,}(?![A-Za-z0-9_])");

    public String stripTraceNoise(String rawTrace) {
        if (rawTrace == null || rawTrace.isBlank()) {
            return "";
        }
        String normalized = rawTrace.replace("\r\n", "\n");
        normalized = TIMESTAMP_PATTERN.matcher(normalized).replaceAll("");
        normalized = THREAD_BRACKET_PATTERN.matcher(normalized).replaceAll("");
        normalized = UUID_PATTERN.matcher(normalized).replaceAll("<UUID>");
        normalized = CORRELATION_ID_PATTERN.matcher(normalized).replaceAll("$1$2<ID>");
        normalized = OBJECT_HASH_PATTERN.matcher(normalized).replaceAll("@<HASH>");
        normalized = HEX_LITERAL_PATTERN.matcher(normalized).replaceAll("<HEX>");
        return normalized.replaceAll("[ \\t]{2,}", " ").trim();
    }

    public String stripMessageNoise(String message) {
        if (message == null || message.isBlank()) {
            return "";
        }
        String normalized = stripTraceNoise(message);
        normalized = LONG_NUMERIC_ID_PATTERN.matcher(normalized).replaceAll("<NUM>");
        return normalized.replaceAll("\\s+", " ").trim();
    }
}
