package com.kawa.ai.rag.source;

import com.kawa.ai.domain.DomainRuntime;

import com.kawa.ai.config.AiProperties;
import com.kawa.ai.rag.RagDoc;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 车载 OTA 运维语料：升级手册 / 历史工单 / FAQ / 故障码。
 *
 * <p>只有 {@code trip.ai.domain=ota} 时才启用。
 */
@Slf4j
@Component
public class OtaRagSource implements RagSource {

    private final JdbcTemplate jdbc;
    private final AiProperties props;

    public OtaRagSource(JdbcTemplate jdbc, AiProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    @Override
    public String name() {
        return "ota";
    }

    @Override
    public boolean enabled() {
        return "ota".equalsIgnoreCase(DomainRuntime.get());
    }

    @Override
    public List<RagDoc> load() {
        List<RagDoc> docs = new ArrayList<>();
        loadDocs(docs);
        loadFaultCodes(docs);
        log.info("OTA 语料加载完成: {} 篇", docs.size());
        return docs;
    }

    /** 手册 / 工单 / FAQ */
    private void loadDocs(List<RagDoc> docs) {
        String sql = "SELECT id, doc_type, title, part_code, content FROM ota_doc ORDER BY id";
        jdbc.query(sql, (RowCallbackHandler) rs -> {
            long id = rs.getLong("id");
            String type = rs.getString("doc_type");
            String title = rs.getString("title");
            String part = rs.getString("part_code");
            StringBuilder text = new StringBuilder();
            append(text, title);
            append(text, "所属部件：" + part);
            append(text, typeLabel(type));
            append(text, rs.getString("content"));
            docs.add(RagDoc.builder()
                    .docId("ota_doc:" + id)
                    .docType("ota_" + type)
                    .sourceId(id)
                    .title(title)
                    .destName(part)
                    .summary(rs.getString("content"))
                    .url("/ai/?source=ota_doc:" + id)
                    .text(text.toString())
                    .build());
        });
    }

    /** 故障码也当成文档，方便「E1041 怎么处理」这类问题直接命中 */
    private void loadFaultCodes(List<RagDoc> docs) {
        String sql = "SELECT code, part_code, level, title, cause, solution FROM ota_fault_code ORDER BY code";
        jdbc.query(sql, (RowCallbackHandler) rs -> {
            String code = rs.getString("code");
            String title = rs.getString("title");
            StringBuilder text = new StringBuilder();
            append(text, "故障码 " + code + "（" + rs.getString("level") + "）" + title);
            append(text, "所属部件：" + rs.getString("part_code"));
            append(text, "可能原因：" + rs.getString("cause"));
            append(text, "处理建议：" + rs.getString("solution"));
            docs.add(RagDoc.builder()
                    .docId("ota_fault:" + code)
                    .docType("ota_fault")
                    .sourceId(null)
                    .title(code + " " + title)
                    .destName(rs.getString("part_code"))
                    .summary(rs.getString("cause"))
                    .url("/ai/?source=ota_fault:" + code)
                    .text(text.toString())
                    .build());
        });
    }

    private static String typeLabel(String type) {
        if ("manual".equals(type)) {
            return "文档类型：作业手册";
        }
        if ("ticket".equals(type)) {
            return "文档类型：历史工单";
        }
        return "文档类型：常见问题";
    }

    private static void append(StringBuilder sb, String line) {
        if (line != null && !line.trim().isEmpty()) {
            sb.append(line.trim()).append('\n');
        }
    }
}
