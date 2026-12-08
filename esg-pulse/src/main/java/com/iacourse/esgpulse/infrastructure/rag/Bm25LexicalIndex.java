package com.iacourse.esgpulse.infrastructure.rag;

import org.springframework.ai.document.Document;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Index lexical BM25 léger (k1=1.5, b=0.75) avec pré-filtrage métadonnées.
 * Complète la recherche vectorielle en capturant précisément les codes réglementaires,
 * chiffres exacts et noms propres (ex. NE-2026-441, ISO 14001, 4.2 M€, Bergen).
 */
public class Bm25LexicalIndex {

    private static final double K1 = 1.5;
    private static final double B = 0.75;

    private final List<IndexedDoc> indexedDocs;
    private final Map<String, Integer> documentFrequencies;
    private final double avgDocLength;

    public Bm25LexicalIndex(List<Document> documents) {
        this.indexedDocs = documents.stream()
                .map(doc -> {
                    List<String> tokens = tokenize(doc.getText());
                    Map<String, Integer> tf = new HashMap<>();
                    for (String token : tokens) {
                        tf.merge(token, 1, Integer::sum);
                    }
                    return new IndexedDoc(doc, tf, tokens.size());
                })
                .toList();

        this.documentFrequencies = new HashMap<>();
        for (IndexedDoc doc : indexedDocs) {
            for (String uniqueTerm : doc.termFrequencies().keySet()) {
                documentFrequencies.merge(uniqueTerm, 1, Integer::sum);
            }
        }

        this.avgDocLength = indexedDocs.stream()
                .mapToInt(IndexedDoc::length)
                .average()
                .orElse(1.0);
    }

    public List<Document> search(String query, String companyIdFilter, String pillarFilter, int topK) {
        Set<String> queryTerms = tokenize(query).stream().collect(Collectors.toSet());
        if (queryTerms.isEmpty()) {
            return List.of();
        }

        int n = indexedDocs.size();
        return indexedDocs.stream()
                .filter(d -> matchesFilter(d.document(), companyIdFilter, pillarFilter))
                .map(d -> new ScoredDoc(d.document(), score(d, queryTerms, n)))
                .filter(sd -> sd.score() > 0.0)
                .sorted(Comparator.comparingDouble(ScoredDoc::score).reversed())
                .limit(topK)
                .map(ScoredDoc::document)
                .toList();
    }

    private boolean matchesFilter(Document doc, String companyIdFilter, String pillarFilter) {
        Map<String, Object> meta = doc.getMetadata();
        if (companyIdFilter != null && !companyIdFilter.isBlank()) {
            if (!companyIdFilter.equals(meta.get("companyId"))) {
                return false;
            }
        }
        if (pillarFilter != null && !pillarFilter.isBlank()) {
            if (!pillarFilter.equalsIgnoreCase(String.valueOf(meta.get("pillar")))) {
                return false;
            }
        }
        return true;
    }

    private double score(IndexedDoc doc, Set<String> queryTerms, int totalDocs) {
        double total = 0.0;
        for (String term : queryTerms) {
            int tf = doc.termFrequencies().getOrDefault(term, 0);
            if (tf == 0) {
                continue;
            }
            int df = documentFrequencies.getOrDefault(term, 0);
            double idf = Math.log(1.0 + (totalDocs - df + 0.5) / (df + 0.5));
            double numerator = tf * (K1 + 1.0);
            double denominator = tf + K1 * (1.0 - B + B * (doc.length() / avgDocLength));
            total += idf * (numerator / denominator);
        }
        return total;
    }

    private List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        return Arrays.stream(normalized.split("[^a-z0-9]+"))
                .filter(t -> t.length() >= 2)
                .toList();
    }

    private record IndexedDoc(Document document, Map<String, Integer> termFrequencies, int length) {
    }

    private record ScoredDoc(Document document, double score) {
    }
}
