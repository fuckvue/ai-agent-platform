package com.kawa.ai.tool;

import lombok.Builder;
import lombok.Data;

/**
 * 回答里引用的原始素材
 */
@Data
@Builder
public class Citation {
    /** strategy / travel / destination */
    private String docType;
    private Long sourceId;
    private String title;
    private String destName;
    /** 前端详情页地址 */
    private String url;
    /** 命中片段 */
    private String snippet;
}
