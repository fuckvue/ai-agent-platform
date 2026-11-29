package com.kawa.ai.rag;

/**
 * 向量化接口。默认实现是本地哈希向量，也可以换成任何 OpenAI 兼容的 embedding 服务。
 */
public interface EmbeddingModel {

    /** 实现名，落库时记录，便于排查索引是用哪个模型建的 */
    String name();

    /** 向量维度 */
    int dim();

    /** 把文本转成单位向量（实现里要自己做 L2 归一化） */
    float[] embed(String text);
}
