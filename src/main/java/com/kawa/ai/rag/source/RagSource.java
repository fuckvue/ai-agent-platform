package com.kawa.ai.rag.source;

import com.kawa.ai.rag.RagDoc;

import java.util.List;

/**
 * 知识库数据源。
 *
 * <p>一个实现对应一类语料（攻略、游记、OTA 文档……），
 * {@link #enabled()} 决定当前领域下要不要参与建索引。
 */
public interface RagSource {

    /** 数据源名字，日志和统计里用 */
    String name();

    /** 当前配置下是否启用 */
    boolean enabled();

    /** 读出全部文档（已清洗成纯文本） */
    List<RagDoc> load();
}
