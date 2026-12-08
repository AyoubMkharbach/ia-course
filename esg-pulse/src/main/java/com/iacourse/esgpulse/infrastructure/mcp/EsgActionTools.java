package com.iacourse.esgpulse.infrastructure.mcp;

import com.iacourse.esgpulse.domain.model.ComplianceAlertApproval;
import com.iacourse.esgpulse.domain.model.ControversySeverity;
import com.iacourse.esgpulse.infrastructure.data.InMemoryEsgDataStore;
import com.iacourse.esgpulse.infrastructure.hitl.PendingApprovalStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@Component
public class EsgActionTools {

    private static final Logger log = LoggerFactory.getLogger(EsgActionTools.class);

    private final InMemoryEsgDataStore dataStore;
    private final PendingApprovalStore approvalStore;

    public EsgActionTools(InMemoryEsgDataStore dataStore, PendingApprovalStore approvalStore) {
        this.dataStore = dataStore;
        this.approvalStore = approvalStore;
    }

    @Tool(description = "SOUMET une demande d'alerte conformité ESG en attente de validation humaine (Human-in-the-Loop). N'envoie JAMAIS l'alerte directement : crée un ticket PENDING_HUMAN_APPROVAL. À utiliser uniquement lorsqu'une controverse HIGH ou CRITICAL documentée est trouvée.")
    public ToolResponse<ComplianceAlertApproval> requestComplianceAlert(
            @ToolParam(description = "Identifiant exact de l'entreprise (ex: CORP-MAT-09).")
            String companyId,
            @ToolParam(description = "Niveau de gravité de l'alerte : HIGH ou CRITICAL.")
            String severity,
            @ToolParam(description = "Justification factuelle concise expliquant pourquoi cette alerte doit être validée par un analyste.")
            String reason,
            @ToolParam(description = "Liste non vide des identifiants de controverses servant de preuves (ex: [\"CONT-2026-001\"]).")
            List<String> evidenceIds
    ) {
        log.info("[TOOL-ACTION-HITL] requestComplianceAlert(companyId={}, severity={}, evidenceIds={})",
                companyId, severity, evidenceIds);

        if (companyId == null || companyId.isBlank()) {
            return ToolResponse.error(
                    "INVALID_ARGUMENT",
                    "companyId est obligatoire.",
                    "Appelle listCompanies() pour récupérer un identifiant exact."
            );
        }

        var company = dataStore.findCompany(companyId.trim());
        if (company.isEmpty()) {
            return ToolResponse.error(
                    "NOT_FOUND",
                    "Entreprise inconnue : '" + companyId + "'.",
                    "Appelle listCompanies() pour obtenir un companyId valide avant de demander une alerte."
            );
        }

        ControversySeverity parsedSeverity;
        try {
            parsedSeverity = ControversySeverity.valueOf(
                    severity == null ? "" : severity.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return ToolResponse.error(
                    "INVALID_ARGUMENT",
                    "Sévérité invalide : '" + severity + "'.",
                    "Utilise HIGH ou CRITICAL (valeurs existantes : " + Arrays.toString(ControversySeverity.values()) + ")."
            );
        }

        if (parsedSeverity.rank() < ControversySeverity.HIGH.rank()) {
            return ToolResponse.error(
                    "INVALID_ARGUMENT",
                    "Une alerte conformité ne peut être demandée que pour une sévérité HIGH ou CRITICAL (reçu: " + parsedSeverity + ").",
                    "Ne crée pas d'alerte conformité pour des incidents LOW ou MEDIUM ; mentionne-les uniquement dans le rapport."
            );
        }

        if (reason == null || reason.isBlank()) {
            return ToolResponse.error(
                    "INVALID_ARGUMENT",
                    "La justification (reason) est obligatoire.",
                    "Fournis un résumé factuel concis basé sur les controverses identifiées."
            );
        }

        List<String> cleanEvidence = evidenceIds == null
                ? List.of()
                : evidenceIds.stream().filter(id -> id != null && !id.isBlank()).map(String::trim).toList();
        if (cleanEvidence.isEmpty()) {
            return ToolResponse.error(
                    "INVALID_ARGUMENT",
                    "Au moins un identifiant de controverse (evidenceIds) est requis pour soumettre une alerte.",
                    "Appelle searchControversies() d'abord pour récupérer les identifiants exacts (ex: CONT-2026-001)."
            );
        }

        PendingApprovalStore.CreationResult result = approvalStore.createOrFindPending(
                company.get().companyId(),
                company.get().companyName(),
                parsedSeverity,
                reason.trim(),
                cleanEvidence
        );
        ComplianceAlertApproval ticket = result.approval();

        String message = result.newlyCreated()
                ? "Demande créée (" + ticket.approvalId() + ") en attente de validation humaine via POST /api/v1/approvals/"
                        + ticket.approvalId() + "/approve. Mentionne cet approvalId dans ton rapport final."
                : "Une demande PENDING identique existe déjà (" + ticket.approvalId()
                        + ") et a été réutilisée (garde d'idempotence anti-doublon). Mentionne cet approvalId dans ton rapport final.";

        return ToolResponse.pendingApproval(ticket, message);
    }
}
