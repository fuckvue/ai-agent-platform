package com.kawa.ai.trip;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.auth.AuthContext;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.Json;
import com.kawa.ai.tool.Schemas;
import com.kawa.ai.tool.ToolOutcome;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 用户管理（仅管理员）：创建 / 删除 / 查看其他用户。
 *
 * <p>权限在两侧都校验：AI 侧 requiredRole=admin 不暴露给运营；
 * trip 侧 /user/admin/* 还会用自己的 token 再判一次 level>=1000。
 */
@Component
public class TripUserAdminTool implements AgentTool {

    private final TripApiClient client;

    public TripUserAdminTool(TripApiClient client) {
        this.client = client;
    }

    @Override
    public String domain() {
        return "trip";
    }

    @Override
    public boolean requiresLogin() {
        return true;
    }

    @Override
    public boolean writeOperation() {
        return true;
    }

    @Override
    public String requiredRole() {
        return "admin";
    }

    @Override
    public String name() {
        return "trip_user_admin";
    }

    @Override
    public String description() {
        return "管理用户（仅管理员）：action=create 创建用户（phone/nickname/password/level），"
                + "action=delete 删除用户（id），action=list 查看用户列表。"
                + "level 约定：1000 管理员、11 运营、其它为普通用户。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode s = Schemas.schema();
        Schemas.str(s, "action", "create / delete / list");
        Schemas.str(s, "phone", "手机号，创建时必填");
        Schemas.str(s, "nickname", "昵称，创建时可选");
        Schemas.str(s, "password", "初始密码，默认 1111");
        Schemas.integer(s, "level", "角色级别：1000 管理员 / 11 运营 / 0 普通，默认 11");
        Schemas.integer(s, "id", "用户 id，删除时必填");
        return Schemas.required(s, "action");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String action = args.path("action").asText("").trim().toLowerCase();
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());

        String me = AuthContext.get() == null ? "?" : AuthContext.get().getNickname();

        if ("create".equals(action)) {
            String phone = args.path("phone").asText("").trim();
            if (phone.isEmpty()) {
                return ToolOutcome.error("创建用户需要 phone");
            }
            String nickname = args.path("nickname").asText("").trim();
            String password = args.path("password").asText("1111");
            int level = args.path("level").asInt(11);
            String r = client.adminCreateUser(phone, nickname, password, level, "深圳");
            if (!"成功".equals(r)) return ToolOutcome.error(r);
            root.put("result", r);
            root.put("text", "成功".equals(r)
                    ? "已创建用户 " + (nickname.isEmpty() ? phone : nickname) + "（" + phone + "，level=" + level
                      + "，初始密码 " + password + "）。"
                    : "创建失败：" + r);
            return ToolOutcome.of(root);
        }

        if ("delete".equals(action)) {
            long id = args.path("id").asLong(0);
            if (id <= 0) {
                return ToolOutcome.error("删除用户需要 id");
            }
            if (AuthContext.get() != null && AuthContext.get().getUserId() != null
                    && id == AuthContext.get().getUserId()) {
                return ToolOutcome.error("不能删除当前登录账号");
            }
            String r = client.adminDeleteUser(id);
            if (!"成功".equals(r)) return ToolOutcome.error(r);
            root.put("result", r);
            root.put("text", "成功".equals(r) ? "用户 " + id + " 已删除。" : "删除失败：" + r);
            return ToolOutcome.of(root);
        }

        // list
        List<Map<String, Object>> users = client.adminListUsers(20);
        ArrayNode arr = root.putArray("users");
        for (Map<String, Object> u : users) {
            ObjectNode n = arr.addObject();
            u.forEach((k, v) -> n.putPOJO(k, v));
        }
        root.put("text", "共 " + users.size() + " 个用户（当前操作人：" + me + "）。");
        return ToolOutcome.of(root);
    }
}
