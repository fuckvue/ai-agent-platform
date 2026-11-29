package com.kawa.ai.rag;

import lombok.Data;

/**
 * 一个切块（含向量）
 */
@Data
public class Chunk {
    private long id;
    private String docId;
    private String docType;
    private String title;
    private String destName;
    private String url;
    private int chunkIndex;
    private String content;
    private int tokenLen;
    private float[] vector;

    /** 送进向量模型/BM25 的文本：标题和目的地加权参与，检索更准 */
    public String searchText() {
        StringBuilder sb = new StringBuilder();
        if (title != null) {
            sb.append(title).append(' ').append(title).append(' ');
        }
        if (destName != null && !destName.isEmpty()) {
            sb.append(destName).append(' ').append(destName).append(' ');
        }
        sb.append(content == null ? "" : content);
        return sb.toString();
    }
}
