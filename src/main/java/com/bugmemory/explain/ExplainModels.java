package com.bugmemory.explain;

import java.util.List;

public final class ExplainModels {

    private ExplainModels() {
    }

    public record ExplanationPayload(
            String summary,
            String rootCause,
            String fixApplied,
            List<Long> citedChunkIds,
            String commitUrl
    ) {
    }

    public record VerifiedExplanationResult(
            boolean verified,
            ExplanationPayload explanation,
            String statusReason
    ) {
        public static VerifiedExplanationResult verified(ExplanationPayload payload) {
            return new VerifiedExplanationResult(true, payload, "VERIFIED");
        }

        public static VerifiedExplanationResult rejected(String reason) {
            return new VerifiedExplanationResult(false, null, reason);
        }
    }
}
