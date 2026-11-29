package com.kawa.ai.rag;

import lombok.Builder;
import lombok.Data;

/**
 * 一次检索命中的结果
 */
@Data
@Builder
public class Hit {
    private Chunk chunk;
    /** 融合后的最终分数 */
    private double score;
    /** 向量余弦分（已归一化到 0~1） */
    private double vectorScore;
    /** 关键词 BM25 分（已归一化到 0~1） */
    private double lexicalScore;
    /** 命中高亮片段 */
    private String snippet;
    /** 检索方式说明，便于调试 */
    private String matchedBy;
}
