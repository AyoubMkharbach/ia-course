package com.iacourse.esgpulse.infrastructure.rag;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Moteur de recherche Hybride (Spring AI VectorStore + BM25 lexical)
 * fusionné par Reciprocal Rank Fusion (RRF, k=60) avec pré-filtrage métadonnées strict.
 */
@Component
public class HybridEsgRetriever {

    private static final double RRF_K = 60.0;

    private final VectorStore vectorStore;
    private final Bm25LexicalIndex bm25Index;

    public HybridEsgRetriever(VectorStore vectorStore, Bm25LexicalIndex bm25Index) {
        this.vectorStore = vectorStore;
        this.bm25Index = bm25Index;
    }

    public List<RetrievedChunk> retrieve(String query, String companyId, String pillar, int topK) {
        int candidateLimit = Math.max(topK * 2, 6);

        // 1a. Recherche vectorielle Spring AI avec FilterExpression strict
        SearchRequest.Builder searchBuilder = SearchRequest.builder()
                .query(query)
                .topK(candidateLimit)
                .similarityThreshold(0.0);

        Filter.Expression filterExpression = buildFilter(companyId, pillar);
        if (filterExpression != null) {
            searchBuilder.filterExpression(filterExpression);
        }

        List<Document> vectorHits = vectorStore.similaritySearch(searchBuilder.build());
        if (vectorHits == null) {
            vectorHits = List.of();
        }

        // 1b. Recherche lexicale BM25 avec exactement le même filtre métadonnées
        List<Document> bm25Hits = bm25Index.search(query, companyId, pillar, candidateLimit);

        // 2. Fusion RRF (Reciprocal Rank Fusion)
        Map<String, FusionAccumulator> fused = new LinkedHashMap<>();

        for (int i = 0; i < vectorHits.size(); i++) {
            Document doc = vectorHits.get(i);
            int rank = i + 1;
            fused.computeIfAbsent(doc.getId(), id -> new FusionAccumulator(doc))
                    .addVectorRank(rank);
        }

        for (int i = 0; i < bm25Hits.size(); i++) {
            Document doc = bm25Hits.get(i);
            int rank = i + 1;
            fused.computeIfAbsent(doc.getId(), id -> new FusionAccumulator(doc))
                    .addBm25Rank(rank);
        }

        return fused.values().stream()
                .map(FusionAccumulator::toRetrievedChunk)
                .sorted(Comparator.comparingDouble(RetrievedChunk::rrfScore).reversed())
                .limit(topK)
                .toList();
    }

    private Filter.Expression buildFilter(String companyId, String pillar) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        boolean hasCompany = companyId != null && !companyId.isBlank();
        boolean hasPillar = pillar != null && !pillar.isBlank();

        if (hasCompany && hasPillar) {
            return b.and(
                    b.eq("companyId", companyId.trim()),
                    b.eq("pillar", pillar.trim().toUpperCase(Locale.ROOT))
            ).build();
        }
        if (hasCompany) {
            return b.eq("companyId", companyId.trim()).build();
        }
        if (hasPillar) {
            return b.eq("pillar", pillar.trim().toUpperCase(Locale.ROOT)).build();
        }
        return null;
    }

    public record RetrievedChunk(
            String chunkId,
            String companyId,
            String pillar,
            String sourceDocument,
            String sectionTitle,
            int pageNumber,
            String content,
            Integer vectorRank,
            Integer bm25Rank,
            double rrfScore
    ) {
    }

    private static final class FusionAccumulator {
        private final Document doc;
        private Integer vectorRank;
        private Integer bm25Rank;
        private double rrfScore;

        private FusionAccumulator(Document doc) {
            this.doc = doc;
        }

        private void addVectorRank(int rank) {
            this.vectorRank = rank;
            this.rrfScore += 1.0 / (RRF_K + rank);
        }

        private void addBm25Rank(int rank) {
            this.bm25Rank = rank;
            this.rrfScore += 1.0 / (RRF_K + rank);
        }

        private RetrievedChunk toRetrievedChunk() {
            Map<String, Object> m = doc.getMetadata();
            return new RetrievedChunk(
                    doc.getId(),
                    String.valueOf(m.getOrDefault("companyId", "")),
                    String.valueOf(m.getOrDefault("pillar", "")),
                    String.valueOf(m.getOrDefault("sourceDocument", "")),
                    String.valueOf(m.getOrDefault("sectionTitle", "")),
                    m.get("pageNumber") instanceof Number n ? n.intValue() : 0,
                    doc.getText() != null ? doc.getText() : "",
                    vectorRank,
                    bm25Rank,
                    Math.round(rrfScore * 10000.0) / 10000.0
            );
        }
    }
}
