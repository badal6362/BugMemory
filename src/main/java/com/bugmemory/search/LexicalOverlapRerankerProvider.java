package com.bugmemory.search;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.parse.ParsedStackTrace;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Lightweight lexical frame-and-domain overlap reranker gated by {@code bugmemory.search.reranker-enabled}.
 */
@Service
public class LexicalOverlapRerankerProvider implements RerankerProvider {

    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9_]{3,}");
    private static final double MAX_ADJUSTMENT = 0.012;

    private final BugMemoryProperties properties;

    public LexicalOverlapRerankerProvider(BugMemoryProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean isEnabled() {
        return properties.search().rerankerEnabled();
    }

    @Override
    public Map<Long, Double> scoreAdjustments(ParsedStackTrace query, List<RerankCandidate> candidates) {
        if (!isEnabled() || query == null || candidates == null || candidates.isEmpty()) {
            return Map.of();
        }
        Set<String> queryTerms = tokenize(query.searchQueryText() + " " + query.traceSignature());
        if (queryTerms.isEmpty()) {
            return Map.of();
        }

        Map<Long, Double> adjustments = new HashMap<>();
        for (RerankCandidate candidate : candidates) {
            Set<String> candTerms = tokenize(
                    candidate.titleRedacted() + " " + candidate.commitMessageRedacted() + " " + candidate.traceSignature()
            );
            long overlap = queryTerms.stream().filter(candTerms::contains).count();
            double ratio = (double) overlap / Math.max(1, Math.min(queryTerms.size(), 12));
            adjustments.put(candidate.bugRecordId(), Math.min(MAX_ADJUSTMENT, MAX_ADJUSTMENT * ratio));
        }
        return adjustments;
    }

    private static Set<String> tokenize(String text) {
        Set<String> out = new HashSet<>();
        if (text == null) {
            return out;
        }
        Matcher m = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }
}
