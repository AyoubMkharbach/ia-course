package com.iacourse.esgpulse.infrastructure.rag;

import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Corpus structuré d'extraits de rapports ESG (section-aware chunks + métadonnées riches).
 * Chaque chunk conserve son contexte (entreprise, pilier, période, document, page) pour
 * un filtrage strict multi-tenant et des citations vérifiables.
 */
@Component
public class EsgReportCorpus {

    public List<Document> loadDocuments() {
        return List.of(
                chunk("DOC-MAT-01", "CORP-MAT-09", "ENVIRONMENT", "2026-Q1",
                        "Norwegian_Env_Agency_Report_NE-2026-441.pdf", "Incident chimique site de Bergen", 4,
                        "Rapport NE-2026-441 (14 février 2026) : Un déversement accidentel de 1 850 litres de solvants "
                                + "industriels a été constaté sur le site de Bergen (Nordic Materials Group). La fuite "
                                + "n'a été déclarée qu'après 72 heures dans un affluent local. Conséquence immédiate : "
                                + "suspension temporaire de la certification ISO 14001 du site et provision réglementaire estimée à 6.8 M€."),

                chunk("DOC-MAT-02", "CORP-MAT-09", "ENVIRONMENT", "2026-Q1",
                        "Nordic_Materials_Q1_2026_Emissions_Table.pdf", "Tableau Scope 1 & 2 Usine Tampere", 11,
                        "Tableau des émissions Scope 1 (Usine de Tampere, Finlande) : Q4 2025 = 41 200 tCO2e | "
                                + "Q1 2026 = 50 264 tCO2e (+22.0 % au-dessus du quota EU ETS autorisé). Cause technique : "
                                + "panne prolongée de l'unité de filtration thermique pendant 19 jours en janvier 2026."),

                chunk("DOC-MAT-03", "CORP-MAT-09", "ENVIRONMENT", "2025-Q4",
                        "Nordic_Materials_2025_Annual_Sustainability.pdf", "Certifications ISO 14001 Europe", 27,
                        "Au T4 2025, Nordic Materials Group avait renouvelé avec succès la certification ISO 14001 "
                                + "sur trois sites industriels européens (Oslo, Malmö, Bergen) avant l'incident de février 2026."),

                chunk("DOC-MAT-04", "CORP-MAT-09", "GOVERNANCE", "2026-Q1",
                        "Nordic_Materials_Governance_Update_2026Q1.pdf", "Conseil d'administration et Cybersécurité", 3,
                        "Au 2026-Q1, Nordic Materials Group a nommé deux administrateurs indépendants portant le taux "
                                + "d'indépendance du conseil à 64 %, et déployé un programme obligatoire de formation "
                                + "cybersécurité couvert à 96 % des collaborateurs."),

                chunk("DOC-MAT-05", "CORP-MAT-09", "SOCIAL", "2025-Q4",
                        "Nordic_Materials_HR_Audit_2025.pdf", "Ergonomie et sécurité entrepôt Malmö", 8,
                        "L'autorité suédoise du travail a émis en novembre 2025 un avertissement administratif mineur "
                                + "sur l'ergonomie de l'entrepôt de Malmö. Plan correctif clôturé sous 30 jours sans incident."),

                chunk("DOC-GREEN-01", "CORP-GREEN-01", "ENVIRONMENT", "2026-Q1",
                        "Helios_Energy_Regulatory_Filing_2026Q1.pdf", "Sanction rejets thermiques Espagne", 6,
                        "Helios Energy Europe a reçu le 19 janvier 2026 une amende réglementaire définitive de 4.2 M€ "
                                + "du ministère espagnol de la Transition écologique suite à un dépassement temporaire "
                                + "de température des rejets thermiques de sa centrale d'Almería."),

                chunk("DOC-GREEN-02", "CORP-GREEN-01", "SOCIAL", "2026-Q1",
                        "Helios_Energy_Subcontractor_Review_2026Q1.pdf", "Mouvement social maintenance", 2,
                        "Une grève de 12 jours a affecté un sous-traitant de maintenance d'Helios Energy Europe en "
                                + "février 2026 autour des horaires de nuit et primes de sécurité. L'audit social définitif "
                                + "des sous-traitants est encore préliminaire et attendu pour mai 2026."),

                chunk("DOC-TECH-01", "CORP-TECH-04", "ENVIRONMENT", "2026-Q1",
                        "Alba_Cloud_Carbon_Audit_2026Q1.pdf", "Contrats PPA renouvelables datacenters", 9,
                        "Alba Cloud Systems a basculé 15 % de capacité datacenter supplémentaire vers des contrats "
                                + "d'achat d'électricité renouvelable (PPA) en 2026-Q1, portant la part d'énergie "
                                + "décarbonée à 88 % (Scope 2 market-based audité sans réserve)."),

                chunk("DOC-TECH-02", "CORP-TECH-04", "SOCIAL", "2026-Q1",
                        "Alba_Cloud_People_Report_2026Q1.pdf", "Rétention et formation", 5,
                        "Le taux de rétention global des collaborateurs d'Alba Cloud Systems reste stable à 94 % "
                                + "au 2026-Q1, avec un taux d'achèvement des formations sécurité et inclusion de 98 %.")
        );
    }

    private Document chunk(
            String chunkId,
            String companyId,
            String pillar,
            String period,
            String sourceDocument,
            String sectionTitle,
            int pageNumber,
            String content
    ) {
        return new Document(
                chunkId,
                content,
                Map.of(
                        "chunkId", chunkId,
                        "companyId", companyId,
                        "pillar", pillar,
                        "period", period,
                        "sourceDocument", sourceDocument,
                        "sectionTitle", sectionTitle,
                        "pageNumber", pageNumber
                )
        );
    }
}
