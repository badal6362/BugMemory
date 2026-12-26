package com.bugmemory.search;

import com.bugmemory.parse.ParsedStackTrace;
import java.util.List;
import java.util.Map;

/**
 * Provider-agnostic optional second-stage reranker applied after Reciprocal Rank Fusion.
 */
public interface RerankerProvider {

    record RerankCandidate(
            long bugRecordId,
            String titleRedacted,
            String commitMessageRedacted,
            String traceSignature,
            double rrfScore
    ) {
    }

    boolean isEnabled();

    /**
     * Returns bounded score adjustments keyed by {@code bugRecordId}.
     */
    Map<Long, Double> scoreAdjustments(ParsedStackTrace query, List<RerankCandidate> candidates);
}
