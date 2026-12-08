package com.iacourse.esgpulse.domain.model;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

public record PillarDriver(
        @JsonPropertyDescription("Pilier ESG concerné : ENVIRONMENT, SOCIAL ou GOVERNANCE")
        EsgPillar pillar,

        @JsonPropertyDescription("Variation numérique exacte du pilier (score courant - score précédent)")
        double delta,

        @JsonPropertyDescription("Synthèse concise de la cause principale de variation sur ce pilier")
        String summary,

        @JsonPropertyDescription("Fait ou événement précis issu des données d'entrée qui justifie cette analyse")
        String evidence
) {
}
