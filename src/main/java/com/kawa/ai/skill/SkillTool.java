package com.kawa.ai.skill;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.Json;
import com.kawa.ai.tool.Schemas;
import com.kawa.ai.tool.ToolOutcome;
import org.springframework.stereotype.Component;

/**
 * 技能工具：list_skills 看索引，load_skill 加载正文。
 */
@Component
public class SkillTool implements AgentTool {

    private final SkillRegistry registry;

    public SkillTool(SkillRegistry registry) {
        this.registry = registry;
    }

    @Override
    public String domain() {
        return "*";
    }

    @Override
    public String name() {
        return "load_skill";
    }

    @Override
    public String description() {
        return "加载一个技能的操作说明（操作流程/规范）。name 传技能名；"
                + "name=list 时返回全部技能索引。遇到需要按固定流程处理的问题时，先加载技能再动手。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode s = Schemas.schema();
        Schemas.str(s, "name", "技能名，如 ota-triage；传 list 查看全部");
        return Schemas.required(s, "name");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String name = args.path("name").asText("").trim();
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());

        if (name.isEmpty() || "list".equalsIgnoreCase(name)) {
            ArrayNode arr = root.putArray("skills");
            for (SkillRegistry.Skill s : registry.all()) {
                ObjectNode n = arr.addObject();
                n.put("name", s.name);
                n.put("description", s.description);
                n.put("when", s.when);
                n.put("chars", s.chars);
            }
            root.put("text", "共 " + registry.all().size() + " 个技能。");
            return ToolOutcome.of(root);
        }

        SkillRegistry.Skill s = registry.get(name);
        if (s == null) {
            return ToolOutcome.error("没有这个技能: " + name);
        }
        String body = s.body;
        if (body.length() > 6000) {
            body = body.substring(0, 6000) + "\n…（技能过长已截断）";
        }
        root.put("skill", s.name);
        root.put("text", "【技能 " + s.name + "】\n" + body);
        return ToolOutcome.of(root);
    }
}
