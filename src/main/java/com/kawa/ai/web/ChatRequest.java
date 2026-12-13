package com.kawa.ai.web;

import lombok.Data;

/**
 * /ai/chat 的请求体
 */
@Data
public class ChatRequest {
    /** 会话 id，前端自己生成；不传则服务端每次新建 */
    private String sessionId;
    /** 是否开启联网搜索：开启后知识库不够时会调用 web_search */
    private Boolean webSearch;
    /** 旧客户端兼容字段；不参与鉴权 */
    private String role;

    /** 用户问题 */
    private String message;
    /** 单张图片 data URL，仅支持 PNG、JPEG、WebP，最大 10 MB。 */
    private String imageDataUrl;
}
