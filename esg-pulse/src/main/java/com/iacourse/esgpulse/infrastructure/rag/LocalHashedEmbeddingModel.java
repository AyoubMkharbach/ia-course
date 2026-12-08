package com.iacourse.esgpulse.infrastructure.rag;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.AbstractEmbeddingModel;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * EmbeddingModel déterministe local (feature hashing sur tokens + trigrammes, normalisé L2).
 * Permet d'exécuter Spring AI SimpleVectorStore sans clé externe ni dépendance Docker.
 * En production, remplacer ce bean par GoogleGenAiTextEmbeddingModel + PGVector / Qdrant.
 */
public class LocalHashedEmbeddingModel extends AbstractEmbeddingModel {

    private static final int DIMENSIONS = 256;

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> embeddings = new ArrayList<>();
        List<String> instructions = request.getInstructions();
        for (int i = 0; i < instructions.size(); i++) {
            embeddings.add(new Embedding(embed(instructions.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText() != null ? document.getText() : "");
    }

    @Override
    public float[] embed(String text) {
        float[] vector = new float[DIMENSIONS];
        if (text == null || text.isBlank()) {
            return vector;
        }

        String normalized = normalize(text);
        String[] tokens = normalized.split("[^a-z0-9]+");

        for (String token : tokens) {
            if (token.length() < 2) {
                continue;
            }
            addFeature(vector, "tok:" + token, 2.0f);
            if (token.length() >= 3) {
                for (int i = 0; i <= token.length() - 3; i++) {
                    addFeature(vector, "tri:" + token.substring(i, i + 3), 1.0f);
                }
            }
        }

        return l2Normalize(vector);
    }

    private void addFeature(float[] vector, String feature, float weight) {
        int hash = feature.hashCode();
        int bucket = Math.floorMod(hash, DIMENSIONS);
        float sign = ((hash >>> 31) == 0) ? 1.0f : -1.0f;
        vector[bucket] += sign * weight;
    }

    private float[] l2Normalize(float[] vector) {
        double normSq = 0.0;
        for (float v : vector) {
            normSq += (double) v * v;
        }
        if (normSq == 0.0) {
            return vector;
        }
        float norm = (float) Math.sqrt(normSq);
        for (int i = 0; i < vector.length; i++) {
            vector[i] /= norm;
        }
        return vector;
    }

    private String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
    }
}
