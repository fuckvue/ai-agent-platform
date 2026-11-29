package com.kawa.ai.rag;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地哈希向量（feature hashing），不需要任何外部服务就能跑通 RAG。
 *
 * <p>思路：把分词结果用 FNV-1a 哈希映射到固定维度的桶里，带符号累加词频（1+log tf），
 * 再做 L2 归一化。中文用「单字 + 二元组」，语义相近的短句会有较高的余弦相似度，
 * 对「攻略检索」这种关键词密集的场景完全够用。
 *
 * <p>它不替代真正的语义模型，但保证：离线可跑、结果可复现、零依赖。
 */
public class HashingEmbeddingModel implements EmbeddingModel {

    private final int dim;

    public HashingEmbeddingModel(int dim) {
        // 维度按配置来，不再为了位运算取 2 的幂，保证 /ai/health 里看到的就是配置值
        this.dim = Math.max(64, dim);
    }

    @Override
    public String name() {
        return "hashing-ngram";
    }

    @Override
    public int dim() {
        return dim;
    }

    @Override
    public float[] embed(String text) {
        float[] v = new float[dim];
        List<String> tokens = Tokenizer.tokenize(text);
        if (tokens.isEmpty()) {
            return v;
        }
        Map<String, Integer> tf = new HashMap<>(tokens.size() * 2);
        for (String t : tokens) {
            tf.merge(t, 1, Integer::sum);
        }
        for (Map.Entry<String, Integer> e : tf.entrySet()) {
            int h = fnv1a(e.getKey());
            int idx = Math.floorMod(h, dim);
            float sign = ((h >>> 31) & 1) == 0 ? 1f : -1f;
            float weight = (float) (1.0 + Math.log(e.getValue()));
            v[idx] += sign * weight;
        }
        return normalize(v);
    }

    static float[] normalize(float[] v) {
        double sum = 0;
        for (float x : v) {
            sum += (double) x * x;
        }
        if (sum <= 1e-12) {
            return v;
        }
        double inv = 1.0 / Math.sqrt(sum);
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) (v[i] * inv);
        }
        return v;
    }

    private static int fnv1a(String s) {
        int hash = 0x811C9DC5;
        for (int i = 0; i < s.length(); i++) {
            hash ^= s.charAt(i);
            hash *= 0x01000193;
        }
        // 让高位也参与，避免短词高位全是 0
        hash ^= hash >>> 16;
        return hash;
    }
}
