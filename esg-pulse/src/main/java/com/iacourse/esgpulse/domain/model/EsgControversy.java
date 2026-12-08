package com.iacourse.esgpulse.domain.model;

public record EsgControversy(
        String id,
        String companyId,
        EsgPillar pillar,
        ControversySeverity severity,
        String date,
        String title,
        String summary,
        String source
) {
}
