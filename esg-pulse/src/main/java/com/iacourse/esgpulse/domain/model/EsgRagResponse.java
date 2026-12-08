package com.iacourse.esgpulse.domain.model;

import java.util.List;

public record EsgRagResponse(
        String answer,
        boolean groundedInContext,
        double confidenceScore,
        List<VerifiedCitation> verifiedCitations,
        List<String> rejectedHallucinatedCitations,
        int contextCharsUsed,
        int retrievedChunkCount
) {
}
