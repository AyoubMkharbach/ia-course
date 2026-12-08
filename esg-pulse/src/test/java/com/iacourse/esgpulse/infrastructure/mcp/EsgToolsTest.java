package com.iacourse.esgpulse.infrastructure.mcp;

import com.iacourse.esgpulse.domain.model.ApprovalStatus;
import com.iacourse.esgpulse.domain.model.ControversySeverity;
import com.iacourse.esgpulse.infrastructure.data.InMemoryEsgDataStore;
import com.iacourse.esgpulse.infrastructure.hitl.PendingApprovalStore;
import com.iacourse.esgpulse.infrastructure.rag.Bm25LexicalIndex;
import com.iacourse.esgpulse.infrastructure.rag.EsgReportCorpus;
import com.iacourse.esgpulse.infrastructure.rag.HybridEsgRetriever;
import com.iacourse.esgpulse.infrastructure.rag.LocalHashedEmbeddingModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EsgToolsTest {

    private InMemoryEsgDataStore dataStore;
    private PendingApprovalStore approvalStore;
    private EsgReadTools readTools;
    private EsgActionTools actionTools;

    @BeforeEach
    void setUp() {
        dataStore = new InMemoryEsgDataStore();
        approvalStore = new PendingApprovalStore();
        var docs = new EsgReportCorpus().loadDocuments();
        var vectorStore = SimpleVectorStore.builder(new LocalHashedEmbeddingModel()).build();
        vectorStore.add(docs);
        var retriever = new HybridEsgRetriever(vectorStore, new Bm25LexicalIndex(docs));

        readTools = new EsgReadTools(dataStore, retriever);
        actionTools = new EsgActionTools(dataStore, approvalStore);
    }

    @Test
    void shouldReturnActionableRecoveryHintWhenCompanyIdIsUnknown() {
        var response = readTools.getEsgScoreHistory("Nordic Materials Group");

        assertThat(response.status()).isEqualTo("NOT_FOUND");
        assertThat(response.data()).isNull();
        assertThat(response.recoveryHint()).contains("listCompanies()");
    }

    @Test
    void shouldEnforceContextBudgetLimitAndReportTruncation() {
        // CORP-MAT-09 a 7 controverses -> même si le LLM demande limit=50, on plafonne à 5
        var response = readTools.searchControversies("CORP-MAT-09", null, null, 50);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.totalCount()).isEqualTo(7);
        assertThat(response.returnedCount()).isEqualTo(EsgReadTools.MAX_CONTROVERSIES_PAGE_SIZE);
        assertThat(response.truncated()).isTrue();
        assertThat(response.recoveryHint()).contains("tronqués");
        assertThat(response.data()).hasSize(5);
        assertThat(response.data().getFirst().severity()).isEqualTo(ControversySeverity.CRITICAL);
        assertThat(response.data().getFirst().id()).isEqualTo("CONT-2026-001");
    }

    @Test
    void shouldReturnActionableErrorOnInvalidPillarEnum() {
        var response = readTools.searchControversies("CORP-MAT-09", "CLIMATE", null, 5);

        assertThat(response.status()).isEqualTo("INVALID_ARGUMENT");
        assertThat(response.recoveryHint()).contains("ENVIRONMENT", "SOCIAL", "GOVERNANCE");
    }

    @Test
    void shouldRejectComplianceAlertWithoutEvidenceOrForLowSeverity() {
        var noEvidence = actionTools.requestComplianceAlert(
                "CORP-MAT-09", "CRITICAL", "Incident grave", List.of());
        assertThat(noEvidence.status()).isEqualTo("INVALID_ARGUMENT");
        assertThat(noEvidence.recoveryHint()).contains("searchControversies()");

        var lowSeverity = actionTools.requestComplianceAlert(
                "CORP-MAT-09", "MEDIUM", "Retard mineur", List.of("CONT-2025-019"));
        assertThat(lowSeverity.status()).isEqualTo("INVALID_ARGUMENT");
        assertThat(lowSeverity.recoveryHint()).contains("LOW ou MEDIUM");
    }

    @Test
    void shouldCreatePendingHumanApprovalAndAllowSingleHumanDecision() {
        var response = actionTools.requestComplianceAlert(
                "CORP-MAT-09",
                "CRITICAL",
                "Déversement de solvants à Bergen expliquant la chute E (-18.0)",
                List.of("CONT-2026-001")
        );

        assertThat(response.status()).isEqualTo("PENDING_HUMAN_APPROVAL");
        assertThat(response.data()).isNotNull();
        assertThat(response.data().status()).isEqualTo(ApprovalStatus.PENDING_HUMAN_APPROVAL);

        String approvalId = response.data().approvalId();
        var approved = approvalStore.decide(approvalId, ApprovalStatus.APPROVED, "ayoub", "Validé").orElseThrow();
        assertThat(approved.status()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(approved.decidedBy()).isEqualTo("ayoub");

        assertThatThrownBy(() -> approvalStore.decide(approvalId, ApprovalStatus.REJECTED, "other", "Trop tard"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldRegisterAllFourHardenedToolsInMcpProvider() {
        ToolCallbackProvider provider = new McpServerConfig().esgMcpToolCallbackProvider(readTools, actionTools);
        List<String> toolNames = Arrays.stream(provider.getToolCallbacks())
                .map(cb -> cb.getToolDefinition().name())
                .toList();

        assertThat(toolNames).containsExactlyInAnyOrder(
                "listCompanies",
                "getEsgScoreHistory",
                "searchControversies",
                "searchEsgReports",
                "requestComplianceAlert"
        );
    }

    @Test
    void shouldExposeHybridRagThroughAgenticReadToolWithContextCap() {
        var response = readTools.searchEsgReports("CORP-MAT-09", "NE-2026-441 Bergen", "ENVIRONMENT", 10);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.data()).hasSizeLessThanOrEqualTo(EsgReadTools.MAX_REPORT_CHUNKS);
        assertThat(response.data().getFirst().chunkId()).isEqualTo("DOC-MAT-01");
    }

    @Test
    void shouldDeduplicatePendingComplianceAlertRequestsForSameCompanyAndSeverity() {
        var first = actionTools.requestComplianceAlert(
                "CORP-MAT-09", "CRITICAL", "Premier appel", List.of("CONT-2026-001"));
        var second = actionTools.requestComplianceAlert(
                "CORP-MAT-09", "CRITICAL", "Retry suite à timeout réseau", List.of("CONT-2026-001"));

        assertThat(first.data().approvalId()).isEqualTo(second.data().approvalId());
        assertThat(second.recoveryHint()).contains("idempotence");
        assertThat(approvalStore.findAll()).hasSize(1);

        // Une fois la 1re demande traitée par un humain, une nouvelle alerte future peut créer un nouveau ticket
        approvalStore.decide(first.data().approvalId(), ApprovalStatus.APPROVED, "ayoub", "Validé");
        var third = actionTools.requestComplianceAlert(
                "CORP-MAT-09", "CRITICAL", "Nouvel incident ultérieur", List.of("CONT-2026-002"));

        assertThat(third.data().approvalId()).isNotEqualTo(first.data().approvalId());
        assertThat(approvalStore.findAll()).hasSize(2);
    }
}
