package com.iacourse.esgpulse.infrastructure.rag;

import com.iacourse.esgpulse.domain.model.EsgRagResponse;
import com.iacourse.esgpulse.domain.model.VerifiedCitation;
import com.iacourse.esgpulse.infrastructure.rag.HybridEsgRetriever.RetrievedChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Garde-fou déterministe post-LLM sur les citations RAG :
 * vérifie que 100 % des chunkIds cités par le LLM faisaient bien partie du contexte injecté,
 * rejette toute citation inventée et ajuste le score de confiance en conséquence.
 */
@Component
public class CitationVerifier {

    private static final Logger log = LoggerFactory.getLogger(CitationVerifier.class);
    static final double MAX_CONFIDENCE_WITH_HALLUCINATED_CITATION = 0.50;
    static final double MAX_CONFIDENCE_WHEN_UNGROUNDED = 0.25;

    public EsgRagResponse verify(
            String answer,
            boolean groundedInContext,
            double rawConfidence,
            List<String> rawCitedChunkIds,
            List<RetrievedChunk> injectedChunks,
            int contextCharsUsed
    ) {
        Map<String, RetrievedChunk> injectedById = injectedChunks.stream()
                .collect(Collectors.toMap(RetrievedChunk::chunkId, Function.identity(), (a, b) -> a));

        List<VerifiedCitation> verified = new ArrayList<>();
        List<String> rejected = new ArrayList<>();

        if (rawCitedChunkIds != null) {
            for (String rawId : new LinkedHashSet<>(rawCitedChunkIds)) {
                if (rawId == null || rawId.isBlank()) {
                    continue;
                }
                String cleanId = rawId.trim().replace("[", "").replace("]", "");
                RetrievedChunk match = injectedById.get(cleanId);
                if (match != null) {
                    verified.add(new VerifiedCitation(
                            match.chunkId(),
                            match.sourceDocument(),
                            match.sectionTitle(),
                            match.pageNumber(),
                            match.pillar(),
                            match.rrfScore()
                    ));
                } else {
                    rejected.add(cleanId);
                }
            }
        }

        double confidence = Math.max(0.0, Math.min(1.0, rawConfidence));
        boolean effectiveGrounded = groundedInContext && !verified.isEmpty();

        if (!rejected.isEmpty()) {
            log.warn("Citations hallucinées détectées et rejetées par CitationVerifier : {} (confidence {} plafonnée à {})",
                    rejected, confidence, MAX_CONFIDENCE_WITH_HALLUCINATED_CITATION);
            confidence = Math.min(confidence, MAX_CONFIDENCE_WITH_HALLUCINATED_CITATION);
        }

        if (!effectiveGrounded) {
            confidence = Math.min(confidence, MAX_CONFIDENCE_WHEN_UNGROUNDED);
        }

        return new EsgRagResponse(
                answer != null ? answer : "",
                effectiveGrounded,
                confidence,
                List.copyOf(verified),
                List.copyOf(rejected),
                contextCharsUsed,
                injectedChunks.size()
        );
    }
}
