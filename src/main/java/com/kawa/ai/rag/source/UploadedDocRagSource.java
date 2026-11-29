package com.kawa.ai.rag.source;

import com.kawa.ai.domain.DomainRuntime;

import com.kawa.ai.config.AiProperties;
import com.kawa.ai.kb.KnowledgeBaseService;
import com.kawa.ai.rag.RagDoc;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 用户上传的文档（Word / PDF / TXT），只有 {@code trip.ai.domain=doc} 时参与检索。
 */
@Component
public class UploadedDocRagSource implements RagSource {

    private final KnowledgeBaseService kb;
    private final AiProperties props;

    public UploadedDocRagSource(KnowledgeBaseService kb, AiProperties props) {
        this.kb = kb;
        this.props = props;
    }

    @Override
    public String name() {
        return "uploaded-doc";
    }

    @Override
    public boolean enabled() {
        return "doc".equalsIgnoreCase(DomainRuntime.get());
    }

    @Override
    public List<RagDoc> load() {
        return kb.loadAsRagDocs();
    }
}
