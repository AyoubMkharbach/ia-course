package com.iacourse.esgpulse.api;

import com.iacourse.esgpulse.domain.model.EsgRagResponse;
import com.iacourse.esgpulse.domain.port.EsgRagPort;
import com.iacourse.esgpulse.infrastructure.rag.HybridEsgRetriever;
import com.iacourse.esgpulse.infrastructure.rag.HybridEsgRetriever.RetrievedChunk;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/esg/rag")
public class EsgRagController {

    private final EsgRagPort ragService;
    private final HybridEsgRetriever retriever;

    public EsgRagController(EsgRagPort ragService, HybridEsgRetriever retriever) {
        this.ragService = ragService;
        this.retriever = retriever;
    }

    @PostMapping("/query")
    public EsgRagResponse query(@Valid @RequestBody RagQueryRequest request) {
        return ragService.query(request.question(), request.companyId(), request.pillar());
    }

    /**
     * Endpoint d'inspection du Hybrid Search (0 appel LLM) pour visualiser
     * les rangs Vector, BM25 et le score fusionné RRF.
     */
    @GetMapping("/retrieve")
    public List<RetrievedChunk> inspectRetrieval(
            @RequestParam String query,
            @RequestParam(required = false) String companyId,
            @RequestParam(required = false) String pillar,
            @RequestParam(defaultValue = "4") int topK
    ) {
        return retriever.retrieve(query, companyId, pillar, Math.min(Math.max(topK, 1), 10));
    }

    public record RagQueryRequest(
            @NotBlank String question,
            String companyId,
            String pillar
    ) {
    }
}
