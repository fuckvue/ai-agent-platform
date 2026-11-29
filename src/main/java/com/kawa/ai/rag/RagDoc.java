package com.kawa.ai.rag;

import lombok.Builder;
import lombok.Data;

/**
 * 一篇待入库的文档（攻略或游记）
 */
@Data
@Builder
public class RagDoc {
    /** strategy:1 / travel:3 */
    private String docId;
    /** strategy | travel */
    private String docType;
    private Long sourceId;
    private String title;
    private String destName;
    private String summary;
    /** 前端详情页地址，回答里作为引用链接 */
    private String url;
    /** 已经洗成纯文本的正文 */
    private String text;
}
