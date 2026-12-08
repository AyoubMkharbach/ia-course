package com.iacourse.esgpulse.domain.model;

public record VerifiedCitation(
        String chunkId,
        String sourceDocument,
        String sectionTitle,
        int pageNumber,
        String pillar,
        double rrfScore
) {
}
