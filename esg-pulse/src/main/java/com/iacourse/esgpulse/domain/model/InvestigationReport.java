package com.iacourse.esgpulse.domain.model;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

public record InvestigationReport(
        @JsonPropertyDescription("Identifiant exact de l'entreprise enquêtée (ex: CORP-MAT-09)")
        String companyId,

        @JsonPropertyDescription("Nom officiel de l'entreprise")
        String companyName,

        @JsonPropertyDescription("Synthèse factuelle de la cause racine trouvée via les outils")
        String rootCauseSummary,

        @JsonPropertyDescription("Liste des preuves factuelles vérifiées (identifiants de controverses, dates, chiffres)")
        List<String> keyFindings,

        @JsonPropertyDescription("Score de confiance calibré entre 0.0 et 1.0")
        double confidenceScore,

        @JsonPropertyDescription("Identifiant de la demande d'alerte conformité créée en attente d'approbation humaine (null si aucune alerte demandée)")
        String pendingApprovalId,

        @JsonPropertyDescription("Action recommandée pour l'analyste humain")
        String recommendedNextStep
) {
}
