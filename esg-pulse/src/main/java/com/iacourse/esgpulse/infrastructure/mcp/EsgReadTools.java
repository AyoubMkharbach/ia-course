package com.iacourse.esgpulse.infrastructure.mcp;

import com.iacourse.esgpulse.domain.model.CompanySummary;
import com.iacourse.esgpulse.domain.model.ControversySeverity;
import com.iacourse.esgpulse.domain.model.EsgControversy;
import com.iacourse.esgpulse.domain.model.EsgPillar;
import com.iacourse.esgpulse.domain.model.EsgScoreSnapshot;
import com.iacourse.esgpulse.infrastructure.data.InMemoryEsgDataStore;
import com.iacourse.esgpulse.infrastructure.rag.HybridEsgRetriever;
import com.iacourse.esgpulse.infrastructure.rag.HybridEsgRetriever.RetrievedChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@Component
public class EsgReadTools {

    public static final int MAX_CONTROVERSIES_PAGE_SIZE = 5;
    public static final int MAX_REPORT_CHUNKS = 3;
    private static final Logger log = LoggerFactory.getLogger(EsgReadTools.class);

    private final InMemoryEsgDataStore dataStore;
    private final HybridEsgRetriever hybridRetriever;

    public EsgReadTools(InMemoryEsgDataStore dataStore, HybridEsgRetriever hybridRetriever) {
        this.dataStore = dataStore;
        this.hybridRetriever = hybridRetriever;
    }

    @Tool(description = "Liste toutes les entreprises suivies dans ESG Pulse avec leur identifiant exact (companyId), leur secteur et leur dernier score global. À appeler en premier si tu ne connais pas le companyId exact.")
    public ToolResponse<List<CompanySummary>> listCompanies() {
        log.info("[TOOL-READ] listCompanies()");
        List<CompanySummary> companies = dataStore.listCompanies();
        return ToolResponse.paged(companies, companies.size(), companies.size(), null);
    }

    @Tool(description = "Retourne l'historique chronologique des scores ESG (global, E, S, G et événements clés) d'une entreprise. Nécessite un companyId exact (ex: CORP-MAT-09).")
    public ToolResponse<List<EsgScoreSnapshot>> getEsgScoreHistory(
            @ToolParam(description = "Identifiant exact de l'entreprise (ex: CORP-MAT-09, CORP-GREEN-01). Si inconnu, appelle listCompanies d'abord.")
            String companyId
    ) {
        log.info("[TOOL-READ] getEsgScoreHistory(companyId={})", companyId);
        if (companyId == null || companyId.isBlank()) {
            return ToolResponse.error(
                    "INVALID_ARGUMENT",
                    "Le paramètre companyId est obligatoire.",
                    "Appelle listCompanies() pour récupérer la liste des identifiants valides."
            );
        }

        return dataStore.findScoreHistory(companyId.trim())
                .map(history -> ToolResponse.paged(history, history.size(), history.size(), null))
                .orElseGet(() -> ToolResponse.error(
                        "NOT_FOUND",
                        "Aucune entreprise trouvée avec companyId='" + companyId + "'.",
                        "Appelle listCompanies() pour obtenir l'identifiant exact (ex: CORP-MAT-09) et réessaie."
                ));
    }

    @Tool(description = "Recherche les controverses ESG documentées d'une entreprise, triées par sévérité décroissante (CRITICAL -> LOW) puis date. Protégé par pagination (max 5 résultats) pour préserver le contexte.")
    public ToolResponse<List<EsgControversy>> searchControversies(
            @ToolParam(description = "Identifiant exact de l'entreprise (ex: CORP-MAT-09).")
            String companyId,
            @ToolParam(description = "Filtre pilier optionnel : ENVIRONMENT, SOCIAL ou GOVERNANCE. Laisse vide ou null pour tous les piliers.", required = false)
            String pillar,
            @ToolParam(description = "Sévérité minimale optionnelle : LOW, MEDIUM, HIGH ou CRITICAL. Laisse vide ou null pour toutes.", required = false)
            String minSeverity,
            @ToolParam(description = "Nombre maximal de résultats (entre 1 et 5 ; toute valeur supérieure est plafonnée à 5).", required = false)
            Integer limit
    ) {
        log.info("[TOOL-READ] searchControversies(companyId={}, pillar={}, minSeverity={}, limit={})",
                companyId, pillar, minSeverity, limit);

        if (companyId == null || companyId.isBlank()) {
            return ToolResponse.error(
                    "INVALID_ARGUMENT",
                    "Le paramètre companyId est obligatoire.",
                    "Appelle listCompanies() pour obtenir un companyId valide."
            );
        }

        EsgPillar parsedPillar = null;
        if (pillar != null && !pillar.isBlank()) {
            try {
                parsedPillar = EsgPillar.valueOf(pillar.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return ToolResponse.error(
                        "INVALID_ARGUMENT",
                        "Pilier invalide : '" + pillar + "'.",
                        "Valeurs autorisées pour pillar : " + Arrays.toString(EsgPillar.values())
                );
            }
        }

        ControversySeverity parsedSeverity = null;
        if (minSeverity != null && !minSeverity.isBlank()) {
            try {
                parsedSeverity = ControversySeverity.valueOf(minSeverity.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return ToolResponse.error(
                        "INVALID_ARGUMENT",
                        "Sévérité invalide : '" + minSeverity + "'.",
                        "Valeurs autorisées pour minSeverity : " + Arrays.toString(ControversySeverity.values())
                );
            }
        }

        int safeLimit = (limit == null || limit <= 0)
                ? MAX_CONTROVERSIES_PAGE_SIZE
                : Math.min(limit, MAX_CONTROVERSIES_PAGE_SIZE);

        var maybeControversies = dataStore.findControversies(companyId.trim(), parsedPillar, parsedSeverity);
        if (maybeControversies.isEmpty()) {
            return ToolResponse.error(
                    "NOT_FOUND",
                    "Entreprise introuvable : '" + companyId + "'.",
                    "Appelle listCompanies() pour obtenir le companyId exact."
            );
        }

        List<EsgControversy> allMatches = maybeControversies.get();
        List<EsgControversy> page = allMatches.stream().limit(safeLimit).toList();
        return ToolResponse.paged(
                page,
                allMatches.size(),
                page.size(),
                "Résultats tronqués (" + page.size() + "/" + allMatches.size()
                        + "). Utilise les filtres pillar ou minSeverity=HIGH pour affiner sans saturer le contexte."
        );
    }

    @Tool(description = "Recherche hybride (Vecteur + BM25 / RRF) dans les extraits de rapports ESG PDF d'une entreprise (Agentic RAG). Utile pour obtenir des chiffres détaillés, tableaux Scope 1/2, montants de provisions ou références exactes (ex: NE-2026-441). Plafonné à 3 extraits max.")
    public ToolResponse<List<RetrievedChunk>> searchEsgReports(
            @ToolParam(description = "Identifiant exact de l'entreprise (ex: CORP-MAT-09). Si inconnu, appelle listCompanies d'abord.")
            String companyId,
            @ToolParam(description = "Requête de recherche ciblée (mots-clés, référence de rapport ou question précise).")
            String query,
            @ToolParam(description = "Filtre pilier optionnel : ENVIRONMENT, SOCIAL ou GOVERNANCE.", required = false)
            String pillar,
            @ToolParam(description = "Nombre maximal d'extraits retournés (entre 1 et 3 ; plafonné à 3).", required = false)
            Integer limit
    ) {
        log.info("[TOOL-READ-RAG] searchEsgReports(companyId={}, query='{}', pillar={}, limit={})",
                companyId, query, pillar, limit);

        if (companyId == null || companyId.isBlank()) {
            return ToolResponse.error(
                    "INVALID_ARGUMENT",
                    "Le paramètre companyId est obligatoire.",
                    "Appelle listCompanies() pour récupérer un identifiant exact."
            );
        }
        if (dataStore.findCompany(companyId.trim()).isEmpty()) {
            return ToolResponse.error(
                    "NOT_FOUND",
                    "Entreprise introuvable : '" + companyId + "'.",
                    "Appelle listCompanies() pour obtenir un companyId valide."
            );
        }
        if (query == null || query.isBlank()) {
            return ToolResponse.error(
                    "INVALID_ARGUMENT",
                    "Le paramètre query est obligatoire.",
                    "Fournis des mots-clés précis (ex: 'NE-2026-441 Bergen' ou 'émissions Scope 1 Tampere')."
            );
        }

        String normalizedPillar = null;
        if (pillar != null && !pillar.isBlank()) {
            try {
                normalizedPillar = EsgPillar.valueOf(pillar.trim().toUpperCase(Locale.ROOT)).name();
            } catch (IllegalArgumentException ex) {
                return ToolResponse.error(
                        "INVALID_ARGUMENT",
                        "Pilier invalide : '" + pillar + "'.",
                        "Valeurs autorisées pour pillar : " + Arrays.toString(EsgPillar.values())
                );
            }
        }

        int safeLimit = (limit == null || limit <= 0)
                ? MAX_REPORT_CHUNKS
                : Math.min(limit, MAX_REPORT_CHUNKS);

        List<RetrievedChunk> chunks = hybridRetriever.retrieve(query.trim(), companyId.trim(), normalizedPillar, safeLimit);
        return ToolResponse.paged(
                chunks,
                chunks.size(),
                chunks.size(),
                null
        );
    }
}
