package com.iacourse.esgpulse.infrastructure.hitl;

import com.iacourse.esgpulse.domain.model.ApprovalStatus;
import com.iacourse.esgpulse.domain.model.ComplianceAlertApproval;
import com.iacourse.esgpulse.domain.model.ControversySeverity;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class PendingApprovalStore {

    private final Map<String, ComplianceAlertApproval> approvals = new ConcurrentHashMap<>();

    public record CreationResult(ComplianceAlertApproval approval, boolean newlyCreated) {
    }

    public ComplianceAlertApproval createRequest(
            String companyId,
            String companyName,
            ControversySeverity severity,
            String reason,
            List<String> evidenceIds
    ) {
        return createOrFindPending(companyId, companyName, severity, reason, evidenceIds).approval();
    }

    /**
     * Crée une demande d'approbation de manière idempotente :
     * si une demande PENDING existe déjà pour le même couple (companyId, severity),
     * elle est réutilisée au lieu de créer un doublon.
     */
    public synchronized CreationResult createOrFindPending(
            String companyId,
            String companyName,
            ControversySeverity severity,
            String reason,
            List<String> evidenceIds
    ) {
        Optional<ComplianceAlertApproval> existingPending = approvals.values().stream()
                .filter(a -> a.status() == ApprovalStatus.PENDING_HUMAN_APPROVAL)
                .filter(a -> a.companyId().equals(companyId) && a.severity() == severity)
                .findFirst();

        if (existingPending.isPresent()) {
            return new CreationResult(existingPending.get(), false);
        }

        String id = "APR-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        var request = new ComplianceAlertApproval(
                id,
                companyId,
                companyName,
                severity,
                reason,
                evidenceIds != null ? List.copyOf(evidenceIds) : List.of(),
                ApprovalStatus.PENDING_HUMAN_APPROVAL,
                Instant.now(),
                null,
                null,
                null
        );
        approvals.put(id, request);
        return new CreationResult(request, true);
    }

    public List<ComplianceAlertApproval> findAll() {
        return approvals.values().stream()
                .sorted(Comparator.comparing(ComplianceAlertApproval::createdAt).reversed())
                .toList();
    }

    public Optional<ComplianceAlertApproval> findById(String approvalId) {
        return Optional.ofNullable(approvals.get(approvalId));
    }

    public Optional<ComplianceAlertApproval> decide(
            String approvalId,
            ApprovalStatus decision,
            String reviewer,
            String comment
    ) {
        if (decision != ApprovalStatus.APPROVED && decision != ApprovalStatus.REJECTED) {
            throw new IllegalArgumentException("Décision invalide : " + decision);
        }

        return Optional.ofNullable(approvals.computeIfPresent(approvalId, (id, existing) -> {
            if (existing.status() != ApprovalStatus.PENDING_HUMAN_APPROVAL) {
                throw new IllegalStateException("La demande " + id + " a déjà été traitée (" + existing.status() + ")");
            }
            return new ComplianceAlertApproval(
                    existing.approvalId(),
                    existing.companyId(),
                    existing.companyName(),
                    existing.severity(),
                    existing.reason(),
                    existing.evidenceIds(),
                    decision,
                    existing.createdAt(),
                    reviewer,
                    Instant.now(),
                    comment
            );
        }));
    }
}
