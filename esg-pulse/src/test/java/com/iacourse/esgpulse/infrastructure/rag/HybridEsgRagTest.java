package com.iacourse.esgpulse.infrastructure.rag;

import com.iacourse.esgpulse.domain.model.EsgRagResponse;
import com.iacourse.esgpulse.infrastructure.rag.HybridEsgRetriever.RetrievedChunk;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HybridEsgRagTest {

    @Mock
    private ChatModel chatModel;

    private HybridEsgRetriever retriever;
    private CitationVerifier citationVerifier;
    private SpringAiEsgRagService ragService;

    @BeforeEach
    void setUp() {
        var corpus = new EsgReportCorpus();
        var docs = corpus.loadDocuments();
        var embeddingModel = new LocalHashedEmbeddingModel();
        var vectorStore = SimpleVectorStore.builder(embeddingModel).build();
        vectorStore.add(docs);

        var bm25 = new Bm25LexicalIndex(docs);
        retriever = new HybridEsgRetriever(vectorStore, bm25);
        citationVerifier = new CitationVerifier();

        ragService = new SpringAiEsgRagService(
                retriever,
                citationVerifier,
                ChatClient.builder(chatModel).build(),
                new ClassPathResource("prompts/esg-rag-answer-v1.st")
        );
    }

    @Test
    void shouldRankExactReferenceFirstUsingHybridVectorAndBm25Fusion() {
        List<RetrievedChunk> chunks = retriever.retrieve(
                "rapport NE-2026-441 solvants Bergen", "CORP-MAT-09", "ENVIRONMENT", 3);

        assertThat(chunks).isNotEmpty();
        assertThat(chunks.getFirst().chunkId()).isEqualTo("DOC-MAT-01");
        assertThat(chunks.getFirst().vectorRank()).isNotNull();
        assertThat(chunks.getFirst().bm25Rank()).isEqualTo(1);
    }

    @Test
    void shouldEnforceStrictMultiTenantMetadataIsolation() {
        // "amende 4.2 M€ Espagne" appartient à CORP-GREEN-01, jamais à CORP-MAT-09
        List<RetrievedChunk> chunks = retriever.retrieve(
                "amende 4.2 M€ Espagne rejets thermiques", "CORP-MAT-09", null, 5);

        assertThat(chunks)
                .allSatisfy(c -> assertThat(c.companyId()).isEqualTo("CORP-MAT-09"))
                .noneMatch(c -> c.chunkId().equals("DOC-GREEN-01"));
    }

    @Test
    void shouldRejectHallucinatedCitationsAndCapConfidenceScore() {
        List<RetrievedChunk> injected = retriever.retrieve("Bergen solvants", "CORP-MAT-09", "ENVIRONMENT", 2);

        EsgRagResponse verified = citationVerifier.verify(
                "Déversement de 1 850 litres à Bergen.",
                true,
                0.95,
                List.of("DOC-MAT-01", "DOC-FAKE-999"),
                injected,
                900
        );

        assertThat(verified.groundedInContext()).isTrue();
        assertThat(verified.verifiedCitations()).extracting(c -> c.chunkId()).containsExactly("DOC-MAT-01");
        assertThat(verified.rejectedHallucinatedCitations()).containsExactly("DOC-FAKE-999");
        assertThat(verified.confidenceScore()).isEqualTo(CitationVerifier.MAX_CONFIDENCE_WITH_HALLUCINATED_CITATION);
    }

    @Test
    void shouldAbstainAtZeroTokensWhenNoChunksMatchFilters() {
        EsgRagResponse response = ragService.query("Quelles émissions ?", "UNKNOWN-CORP", null);

        assertThat(response.groundedInContext()).isFalse();
        assertThat(response.confidenceScore()).isEqualTo(0.0);
        assertThat(response.retrievedChunkCount()).isZero();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void shouldReturnGroundedAnswerWithVerifiedCitationsFromLlm() {
        String llmJson = """
                {
                  "answer": "Le rapport NE-2026-441 indique un déversement de 1 850 litres de solvants à Bergen et une provision de 6.8 M€.",
                  "groundedInContext": true,
                  "confidenceScore": 0.94,
                  "citedChunkIds": ["DOC-MAT-01"]
                }
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(llmJson)))));

        EsgRagResponse response = ragService.query(
                "Que dit le rapport NE-2026-441 sur Bergen ?", "CORP-MAT-09", "ENVIRONMENT");

        assertThat(response.groundedInContext()).isTrue();
        assertThat(response.confidenceScore()).isEqualTo(0.94);
        assertThat(response.rejectedHallucinatedCitations()).isEmpty();
        assertThat(response.verifiedCitations()).hasSize(1);
        assertThat(response.verifiedCitations().getFirst().sourceDocument())
                .isEqualTo("Norwegian_Env_Agency_Report_NE-2026-441.pdf");
        assertThat(response.verifiedCitations().getFirst().pageNumber()).isEqualTo(4);
        assertThat(response.contextCharsUsed()).isGreaterThan(0);
    }
}
