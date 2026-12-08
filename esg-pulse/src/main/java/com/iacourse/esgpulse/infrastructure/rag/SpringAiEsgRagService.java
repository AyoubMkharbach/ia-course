package com.iacourse.esgpulse.infrastructure.rag;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.iacourse.esgpulse.domain.model.EsgRagResponse;
import com.iacourse.esgpulse.domain.port.EsgRagPort;
import com.iacourse.esgpulse.infrastructure.ai.advisor.PromptAuditAdvisor;
import com.iacourse.esgpulse.infrastructure.rag.HybridEsgRetriever.RetrievedChunk;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class SpringAiEsgRagService implements EsgRagPort {

    private static final int DEFAULT_TOP_K = 4;
    private static final int MAX_CONTEXT_CHARS = 3500;
    private static final ObjectMapper LENIENT_MAPPER = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
            .build();

    private final HybridEsgRetriever retriever;
    private final CitationVerifier citationVerifier;
    private final ChatClient chatClient;
    private final Resource ragPrompt;
    private final BeanOutputConverter<RawRagAnswer> outputConverter =
            new BeanOutputConverter<>(RawRagAnswer.class, LENIENT_MAPPER);

    public SpringAiEsgRagService(
            HybridEsgRetriever retriever,
            CitationVerifier citationVerifier,
            ChatClient esgChatClient,
            @Value("${esg.ai.rag.answer-prompt}") Resource ragPrompt
    ) {
        this.retriever = retriever;
        this.citationVerifier = citationVerifier;
        this.chatClient = esgChatClient;
        this.ragPrompt = ragPrompt;
    }

    @Override
    public EsgRagResponse query(String question, String companyId, String pillar) {
        List<RetrievedChunk> candidates = retriever.retrieve(question, companyId, pillar, DEFAULT_TOP_K);

        if (candidates.isEmpty()) {
            // Abstention déterministe à 0 token : inutile d'appeler le LLM si aucun chunk ne correspond aux filtres
            return new EsgRagResponse(
                    "Aucun extrait documentaire ne correspond aux filtres fournis (companyId="
                            + companyId + ", pillar=" + pillar + ").",
                    false,
                    0.0,
                    List.of(),
                    List.of(),
                    0,
                    0
            );
        }

        // Context Engineering : assemblage sous budget strict de caractères
        StringBuilder contextBuilder = new StringBuilder();
        List<RetrievedChunk> injectedChunks = new ArrayList<>();

        for (RetrievedChunk chunk : candidates) {
            String block = """
                    [%s] (source=%s, section="%s", page=%d, pilier=%s)
                    %s

                    """.formatted(
                    chunk.chunkId(),
                    chunk.sourceDocument(),
                    chunk.sectionTitle(),
                    chunk.pageNumber(),
                    chunk.pillar(),
                    chunk.content()
            );

            if (contextBuilder.length() + block.length() > MAX_CONTEXT_CHARS && !injectedChunks.isEmpty()) {
                break;
            }
            contextBuilder.append(block);
            injectedChunks.add(chunk);
        }

        String formattedContext = contextBuilder.toString();

        RawRagAnswer raw = chatClient.prompt()
                .advisors(spec -> spec.param(PromptAuditAdvisor.WORKFLOW_STEP_KEY, "RAG_GROUNDED_ANSWER"))
                .options(GoogleGenAiChatOptions.builder()
                        .responseMimeType("application/json")
                        .build())
                .user(u -> u.text(ragPrompt).params(Map.of(
                        "retrievedContext", formattedContext,
                        "question", question
                )))
                .call()
                .entity(outputConverter);

        if (raw == null) {
            return new EsgRagResponse("Réponse indisponible.", false, 0.0, List.of(), List.of(),
                    formattedContext.length(), injectedChunks.size());
        }

        return citationVerifier.verify(
                raw.answer(),
                raw.groundedInContext(),
                raw.confidenceScore(),
                raw.citedChunkIds(),
                injectedChunks,
                formattedContext.length()
        );
    }

    public record RawRagAnswer(
            @JsonPropertyDescription("Réponse factuelle concise appuyée uniquement sur les extraits fournis")
            String answer,

            @JsonPropertyDescription("true si les extraits contiennent la réponse, false en cas d'abstention")
            boolean groundedInContext,

            @JsonPropertyDescription("Score de confiance calibré entre 0.0 et 1.0")
            double confidenceScore,

            @JsonPropertyDescription("Liste exacte des identifiants d'extraits utilisés (ex: [\"DOC-MAT-01\"]) ; vide si abstention")
            List<String> citedChunkIds
    ) {
    }
}
