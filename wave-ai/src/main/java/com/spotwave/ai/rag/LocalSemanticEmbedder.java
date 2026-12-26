package com.spotwave.ai.rag;

/**
 * Deterministic Chinese/English character-bigram hashed vector embedder & cosine similarity engine (U6).
 * Serves as a zero-latency fallback when an external OpenAI-compatible {@code /embeddings} key is not set.
 */
public final class LocalSemanticEmbedder {

    public static final int DIMENSIONS = 128;

    private LocalSemanticEmbedder() {
    }

    public static double[] embed(String text) {
        double[] vector = new double[DIMENSIONS];
        if (text == null || text.isBlank()) {
            return vector;
        }
        String normalized = text.toLowerCase().replaceAll("\\s+", "");
        for (int i = 0; i < normalized.length(); i++) {
            int unigramBucket = Math.floorMod(Character.hashCode(normalized.charAt(i)), DIMENSIONS);
            vector[unigramBucket] += 1.0;
            if (i + 1 < normalized.length()) {
                String bigram = normalized.substring(i, i + 2);
                int bigramBucket = Math.floorMod(bigram.hashCode(), DIMENSIONS);
                vector[bigramBucket] += 2.0;
            }
        }
        return normalize(vector);
    }

    public static double cosineSimilarity(double[] a, double[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) {
            return 0.0;
        }
        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA <= 0.0 || normB <= 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private static double[] normalize(double[] vec) {
        double norm = 0.0;
        for (double v : vec) {
            norm += v * v;
        }
        norm = Math.sqrt(norm);
        if (norm > 0.0) {
            for (int i = 0; i < vec.length; i++) {
                vec[i] = vec[i] / norm;
            }
        }
        return vec;
    }
}
