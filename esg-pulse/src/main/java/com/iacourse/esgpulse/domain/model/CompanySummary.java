package com.iacourse.esgpulse.domain.model;

public record CompanySummary(
        String companyId,
        String companyName,
        String sector,
        String latestPeriod,
        double latestGlobalScore
) {
}
