package com.iacourse.esgpulse.domain.model;

import java.time.Instant;
import java.util.List;

public record ComplianceAlertApproval(
        String approvalId,
        String companyId,
        String companyName,
        ControversySeverity severity,
        String reason,
        List<String> evidenceIds,
        ApprovalStatus status,
        Instant createdAt,
        String decidedBy,
        Instant decidedAt,
        String decisionComment
) {
}
