package com.iacourse.esgpulse.api;

import com.iacourse.esgpulse.domain.model.ApprovalStatus;
import com.iacourse.esgpulse.domain.model.ComplianceAlertApproval;
import com.iacourse.esgpulse.infrastructure.hitl.PendingApprovalStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {

    private final PendingApprovalStore approvalStore;

    public ApprovalController(PendingApprovalStore approvalStore) {
        this.approvalStore = approvalStore;
    }

    @GetMapping
    public List<ComplianceAlertApproval> listAll() {
        return approvalStore.findAll();
    }

    @PostMapping("/{approvalId}/approve")
    public ComplianceAlertApproval approve(
            @PathVariable String approvalId,
            @Valid @RequestBody ApprovalDecisionRequest request
    ) {
        return handleDecision(approvalId, ApprovalStatus.APPROVED, request);
    }

    @PostMapping("/{approvalId}/reject")
    public ComplianceAlertApproval reject(
            @PathVariable String approvalId,
            @Valid @RequestBody ApprovalDecisionRequest request
    ) {
        return handleDecision(approvalId, ApprovalStatus.REJECTED, request);
    }

    private ComplianceAlertApproval handleDecision(
            String approvalId,
            ApprovalStatus status,
            ApprovalDecisionRequest request
    ) {
        try {
            return approvalStore.decide(approvalId, status, request.reviewer(), request.comment())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Demande d'approbation introuvable : " + approvalId));
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ex.getMessage(), ex);
        }
    }

    public record ApprovalDecisionRequest(@NotBlank String reviewer, String comment) {
    }
}
