package com.kawa.ai.governance;

import com.kawa.ai.config.AiProperties;
import com.kawa.ai.tool.AgentTool;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * 工具权限策略：角色等级 + 写操作标记。
 *
 * <p>viewer(1) 只能读、operator(2) 可以调写操作（需审批）、admin(3) 全放行。
 */
@Component
public class ToolPolicy {

    private static final Map<String, Integer> LEVELS = new HashMap<>();

    static {
        LEVELS.put("viewer", 1);
        LEVELS.put("operator", 2);
        LEVELS.put("admin", 3);
    }

    private final AiProperties props;

    public ToolPolicy(AiProperties props) {
        this.props = props;
    }

    public int level(String role) {
        if (role == null || role.trim().isEmpty()) {
            role = props.getGovernance().getDefaultRole();
        }
        return LEVELS.getOrDefault(role.trim().toLowerCase(), 1);
    }

    /** 当前角色能不能用这个工具 */
    public boolean allowed(AgentTool tool, String role) {
        if (!props.getGovernance().isEnabled()) {
            return true;
        }
        return level(role) >= level(tool.requiredRole());
    }

    /** 这个工具调用是否需要人工审批 */
    public boolean needsApproval(AgentTool tool, String role) {
        if (!props.getGovernance().isEnabled()) {
            return false;
        }
        // admin 可以免审批，方便运维
        if (level(role) >= level("admin")) {
            return false;
        }
        return props.getGovernance().isRequireApprovalForWrite() && tool.writeOperation();
    }
}
