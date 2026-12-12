package com.kawa.ai.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.llm.OpenAiChatModel;
import com.kawa.ai.llm.RuleBasedChatModel;
import com.kawa.ai.rag.EmbeddingModel;
import com.kawa.ai.rag.HashingEmbeddingModel;
import com.kawa.ai.rag.OpenAiEmbeddingModel;
import com.kawa.ai.rag.RagService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI 模块的装配：向量模型、对话模型、启动预热
 */
@Slf4j
@Configuration
public class AiConfig {

    /**
     * 向量模型：默认本地哈希向量；配置了 embedding.enabled + key 就换成远程语义向量
     */
    @Bean
    public EmbeddingModel embeddingModel(AiProperties props, ObjectMapper mapper) {
        AiProperties.Embedding e = props.getEmbedding();
        boolean remote = e.isEnabled() && e.getApiKey() != null && !e.getApiKey().trim().isEmpty();
        if (remote) {
            log.info("使用远程向量模型: {} @ {}", e.getModel(), e.getBaseUrl());
            return new OpenAiEmbeddingModel(e.getBaseUrl(), e.getApiKey(), e.getModel(), e.getDim(), mapper);
        }
        log.info("使用本地哈希向量模型, 维度 {}", e.getDim());
        return new HashingEmbeddingModel(e.getDim());
    }

    @Bean
    public OpenAiChatModel openAiCompatibleChatModel(AiProperties props, ObjectMapper mapper) {
        AiProperties.Llm llm = props.getLlm();
        log.info("大模型配置: enabled={}, baseUrl={}, model={}, apiKey={}",
                llm.isEnabled(), llm.getBaseUrl(), llm.getModel(), mask(llm.getApiKey()));
        return new OpenAiChatModel(llm, mapper);
    }

    @Bean
    public RuleBasedChatModel ruleBasedChatModel(ObjectMapper mapper, AiProperties props) {
        return new RuleBasedChatModel(mapper, props);
    }

    /** 启动时预热 RAG 索引：内存里没有就从库里加载，库里也没有就现场构建 */
    @Bean
    public ApplicationRunner ragWarmup(RagService ragService) {
        return args -> {
            long begin = System.currentTimeMillis();
            ragService.ensureIndex();
            log.info("RAG 预热完成，耗时 {} ms", System.currentTimeMillis() - begin);
        };
    }

    private static String mask(String key) {
        if (key == null || key.isEmpty()) {
            return "(未配置)";
        }
        return key.length() <= 8 ? "****" : key.substring(0, 4) + "****" + key.substring(key.length() - 4);
    }
}
