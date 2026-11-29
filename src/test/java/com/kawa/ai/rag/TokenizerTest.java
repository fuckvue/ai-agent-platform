package com.kawa.ai.rag;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TokenizerTest {

    @Test
    void emptyInputGivesEmptyTokens() {
        assertTrue(Tokenizer.tokenize(null) == null || Tokenizer.tokenize(null).isEmpty());
        assertEquals(0, Tokenizer.tokenize("   ").size());
    }

    @Test
    void mixedChineseAndCodeIsTokenized() {
        List<String> tokens = Tokenizer.tokenize("线程池 corePoolSize 参数");
        assertFalse(tokens.isEmpty());
        assertTrue(tokens.stream().anyMatch(t -> t.toLowerCase().contains("corepoolsize")));
    }

    @Test
    void cjkDetection() {
        assertTrue(Tokenizer.isCjk('中'));
        assertTrue(Tokenizer.isCjk('文'));
        assertFalse(Tokenizer.isCjk('a'));
        assertFalse(Tokenizer.isCjk('1'));
    }
}
