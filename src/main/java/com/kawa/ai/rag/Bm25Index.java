package com.kawa.ai.rag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 极简 BM25（k1=1.2, b=0.75），只依赖内存，几十万字符的量级下毫秒级返回。
 *
 * <p>它和向量检索互补：向量擅长「意思相近」，BM25 擅长「专有名词精确命中」，
 * 两者归一化后加权就是 RAG 的混合检索分数。
 */
public class Bm25Index {

    private static final double K1 = 1.2;
    private static final double B = 0.75;

    private final int docCount;
    private final List<Map<String, Integer>> termFreqs;
    private final Map<String, Integer> docFreq = new HashMap<>();
    private final List<Integer> docLens;
    private final double avgLen;

    public Bm25Index(List<String> docs) {
        this.docCount = docs.size();
        this.termFreqs = new ArrayList<>(docCount);
        this.docLens = new ArrayList<>(docCount);
        double total = 0;
        for (String doc : docs) {
            List<String> tokens = Tokenizer.tokenize(doc);
            Map<String, Integer> tf = new HashMap<>();
            for (String t : tokens) {
                if (!Tokenizer.isStopWord(t)) {
                    tf.merge(t, 1, Integer::sum);
                }
            }
            termFreqs.add(tf);
            docLens.add(tokens.size());
            total += tokens.size();
            for (String term : tf.keySet()) {
                docFreq.merge(term, 1, Integer::sum);
            }
        }
        this.avgLen = docCount == 0 ? 1 : Math.max(1, total / docCount);
    }

    public int size() {
        return docCount;
    }

    public double[] scores(List<String> queryTokens) {
        double[] result = new double[docCount];
        if (docCount == 0 || queryTokens == null || queryTokens.isEmpty()) {
            return result;
        }
        for (String term : queryTokens) {
            if (Tokenizer.isStopWord(term)) {
                continue;
            }
            Integer df = docFreq.get(term);
            if (df == null || df == 0) {
                continue;
            }
            double idf = Math.log(1 + (docCount - df + 0.5) / (df + 0.5));
            for (int i = 0; i < docCount; i++) {
                Integer tf = termFreqs.get(i).get(term);
                if (tf == null) {
                    continue;
                }
                double dl = docLens.get(i);
                double denom = tf + K1 * (1 - B + B * dl / avgLen);
                result[i] += idf * tf * (K1 + 1) / denom;
            }
        }
        return result;
    }
}
