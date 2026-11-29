package com.kawa.ai.rag;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Bm25IndexTest {

    @Test
    void scoresTheMatchingDocumentHigher() {
        List<String> docs = Arrays.asList(
                "线程池核心参数：corePoolSize、maximumPoolSize、workQueue",
                "HashMap 扩容机制：负载因子 0.75，容量为 2 的 N 次方");
        Bm25Index index = new Bm25Index(docs);

        assertEquals(2, index.size());

        double[] scores = index.scores(Tokenizer.tokenize("线程池 核心参数"));
        assertEquals(2, scores.length);
        assertTrue(scores[0] > scores[1], "命中线程池的文档得分应更高");
        assertTrue(scores[0] > 0);
    }
}
