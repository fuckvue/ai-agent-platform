package com.kawa.ai.auth;

import lombok.Builder;
import lombok.Data;

/** 已登录用户（来自 trip_user 校验后的结果） */
@Data
@Builder
public class AuthUser {
    /** 服务端会话 token */
    private String token;
    /** 用户 id */
    private Long userId;
    private String nickname;
    private String phone;
    /** trip 侧 JWT，用于代替用户调用业务接口 */
    private String tripToken;
    /** trip_user.level：>=1000 管理员，>=11 运营，其余普通用户 */
    private Integer level;
    /** 由 level 推导出的角色：admin / operator / viewer */
    private String role;
    private long loginAt;
}
