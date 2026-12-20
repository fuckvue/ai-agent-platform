-- MySQL 版建表脚本（由 schema.sql 派生：CLOB→LONGTEXT，去掉 CREATE INDEX 的 IF NOT EXISTS）
-- =====================================================================
-- AI 智能体平台 · 表结构（H2 内存库，每次启动重建）
-- =====================================================================

CREATE TABLE IF NOT EXISTS ai_rag_doc
(
    doc_id       VARCHAR(64)   NOT NULL,
    doc_type     VARCHAR(32)   NOT NULL,
    source_id    BIGINT        NULL,
    title        VARCHAR(512)  NULL,
    dest_name    VARCHAR(255)  NULL,
    summary      VARCHAR(2048) NULL,
    url          VARCHAR(512)  NULL,
    content_hash VARCHAR(64)   NULL,
    updated_at   TIMESTAMP     NULL,
    PRIMARY KEY (doc_id)
);
CREATE INDEX idx_rag_doc_type ON ai_rag_doc (doc_type);

CREATE TABLE IF NOT EXISTS ai_rag_chunk
(
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    doc_id      VARCHAR(64)  NOT NULL,
    doc_type    VARCHAR(32)  NOT NULL,
    title       VARCHAR(512) NULL,
    dest_name   VARCHAR(255) NULL,
    url         VARCHAR(512) NULL,
    chunk_index INT          NOT NULL DEFAULT 0,
    content     LONGTEXT         NULL,
    token_len   INT          NULL,
    vector      LONGTEXT         NULL,
    vector_dim  INT          NULL,
    embed_model VARCHAR(64)  NULL,
    updated_at  TIMESTAMP    NULL,
    PRIMARY KEY (id)
);
CREATE INDEX idx_rag_chunk_doc ON ai_rag_chunk (doc_id);

CREATE TABLE IF NOT EXISTS ai_rag_meta
(
    id          INT          NOT NULL AUTO_INCREMENT,
    built_at    TIMESTAMP    NULL,
    doc_count   INT          NULL,
    chunk_count INT          NULL,
    vector_dim  INT          NULL,
    embed_model VARCHAR(64)  NULL,
    cost_ms     BIGINT       NULL,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS ai_chat_log
(
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id  VARCHAR(64)  NULL,
    session_id VARCHAR(64)  NULL,
    question   LONGTEXT         NULL,
    answer     LONGTEXT         NULL,
    tool_trace LONGTEXT         NULL,
    citations  LONGTEXT         NULL,
    model      VARCHAR(64)  NULL,
    cost_ms    BIGINT       NULL,
    created_at TIMESTAMP    NULL,
    PRIMARY KEY (id)
);

-- 用户上传的文档（文档域用）
CREATE TABLE IF NOT EXISTS ai_kb_doc
(
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    name         VARCHAR(512) NULL,
    file_type    VARCHAR(32)  NULL,
    size_bytes   BIGINT       NULL,
    char_count   INT          NULL,
    chunk_count  INT          NULL,
    status       VARCHAR(32)  NULL,
    error_msg    VARCHAR(512) NULL,
    content      LONGTEXT         NULL,
    content_hash VARCHAR(64)  NULL,
    created_at   TIMESTAMP    NULL,
    source_url   VARCHAR(512) NULL,
    image_count  INT DEFAULT 0,
    PRIMARY KEY (id)
);

-- --------------------------------------------------------------------- OTA 运维演示数据（H2 版）
CREATE TABLE IF NOT EXISTS ota_vehicle
(
    vin             VARCHAR(32) NOT NULL,
    model           VARCHAR(64) NULL,
    region          VARCHAR(32) NULL,
    current_version VARCHAR(32) NULL,
    ota_status      VARCHAR(32) NULL,
    last_update     TIMESTAMP   NULL,
    PRIMARY KEY (vin)
);

CREATE TABLE IF NOT EXISTS ota_component
(
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    vin             VARCHAR(32) NOT NULL,
    part_code       VARCHAR(32) NOT NULL,
    part_name       VARCHAR(64) NULL,
    current_version VARCHAR(32) NULL,
    target_version  VARCHAR(32) NULL,
    upgrade_type    VARCHAR(16) NULL,
    package_size    INT         NULL,
    status          VARCHAR(32) NULL,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS ota_task
(
    task_id     VARCHAR(40)  NOT NULL,
    vin         VARCHAR(32)  NOT NULL,
    part_code   VARCHAR(32)  NOT NULL,
    from_version VARCHAR(32) NULL,
    to_version  VARCHAR(32)  NULL,
    status      VARCHAR(32)  NULL,
    progress    INT          NULL,
    fail_code   VARCHAR(32)  NULL,
    fail_reason VARCHAR(255) NULL,
    start_time  TIMESTAMP    NULL,
    end_time    TIMESTAMP    NULL,
    PRIMARY KEY (task_id)
);

CREATE TABLE IF NOT EXISTS ota_fault_code
(
    code      VARCHAR(32)   NOT NULL,
    part_code VARCHAR(32)   NULL,
    level     VARCHAR(16)   NULL,
    title     VARCHAR(128)  NULL,
    cause     VARCHAR(512)  NULL,
    solution  VARCHAR(1024) NULL,
    PRIMARY KEY (code)
);

CREATE TABLE IF NOT EXISTS ota_doc
(
    id        BIGINT       NOT NULL AUTO_INCREMENT,
    doc_type  VARCHAR(32)  NOT NULL,
    title     VARCHAR(255) NULL,
    part_code VARCHAR(32)  NULL,
    content   LONGTEXT         NULL,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS ota_network_monitor
(
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    vin           VARCHAR(32)  NOT NULL,
    ts            TIMESTAMP    NOT NULL,
    network_type  VARCHAR(16)  NULL,
    operator      VARCHAR(16)  NULL,
    rsrp          INT          NULL,
    sinr          INT          NULL,
    downlink_kbps INT          NULL,
    uplink_kbps   INT          NULL,
    loss_rate     DECIMAL(5, 2) NULL,
    cell_id       VARCHAR(32)  NULL,
    PRIMARY KEY (id)
);

-- 用户反馈（数据回流：bad case 导出成评测用例）
CREATE TABLE IF NOT EXISTS ai_feedback
(
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id  VARCHAR(64)  NULL,
    session_id VARCHAR(64)  NULL,
    question   LONGTEXT         NULL,
    answer     LONGTEXT         NULL,
    rating     INT          NULL,
    comment    VARCHAR(1024) NULL,
    role       VARCHAR(32)  NULL,
    created_at TIMESTAMP    NULL,
    PRIMARY KEY (id)
);
-- 租户（多租户隔离：每个租户可限制最高角色与是否允许写操作）
CREATE TABLE IF NOT EXISTS ai_tenant
(
    tenant_id     VARCHAR(64) NOT NULL,
    name          VARCHAR(128) NULL,
    max_role      VARCHAR(16) NULL,
    write_enabled BOOLEAN     NULL,
    created_at    TIMESTAMP   NULL,
    PRIMARY KEY (tenant_id)
);

INSERT INTO ai_tenant(tenant_id, name, max_role, write_enabled, created_at) VALUES
('default', '默认租户', 'admin', TRUE, CURRENT_TIMESTAMP),
('demo-ops', '运维演示租户', 'operator', TRUE, CURRENT_TIMESTAMP),
('demo-view', '只读演示租户', 'viewer', FALSE, CURRENT_TIMESTAMP);

-- 会话（持久化，重启不丢）
CREATE TABLE IF NOT EXISTS ai_session
(
    tenant_id  VARCHAR(64) NOT NULL,
    session_id VARCHAR(64) NOT NULL,
    updated_at TIMESTAMP   NULL,
    PRIMARY KEY (tenant_id, session_id)
);

CREATE TABLE IF NOT EXISTS ai_session_message
(
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id  VARCHAR(64)  NOT NULL,
    session_id VARCHAR(64)  NOT NULL,
    role       VARCHAR(16)  NOT NULL,
    content    LONGTEXT         NULL,
    created_at TIMESTAMP    NULL,
    PRIMARY KEY (id)
);
CREATE INDEX idx_session_msg ON ai_session_message (tenant_id, session_id);
-- 工具调用观测：每次工具执行的耗时与成败
CREATE TABLE IF NOT EXISTS ai_tool_stat
(
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id  VARCHAR(64)  NULL,
    session_id VARCHAR(64)  NULL,
    tool       VARCHAR(64)  NOT NULL,
    ok         BOOLEAN      NULL,
    cost_ms    BIGINT       NULL,
    error      VARCHAR(512) NULL,
    created_at TIMESTAMP    NULL,
    PRIMARY KEY (id)
);
CREATE INDEX idx_tool_stat ON ai_tool_stat (tool, created_at);
-- 知识库文档里抽出来的图片
CREATE TABLE IF NOT EXISTS ai_kb_image
(
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    doc_id     BIGINT       NOT NULL,
    name       VARCHAR(128) NULL,
    page_no    INT          NULL,
    size_bytes BIGINT       NULL,
    created_at TIMESTAMP    NULL,
    PRIMARY KEY (id)
);
CREATE INDEX idx_kb_image_doc ON ai_kb_image (doc_id);

-- 新增表：旧知识库没有所有权记录，默认不可见，须由管理员核实后迁移。
CREATE TABLE IF NOT EXISTS ai_tenant_member (
    tenant_id VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (tenant_id, user_id),
    FOREIGN KEY (tenant_id) REFERENCES ai_tenant(tenant_id)
);

CREATE TABLE IF NOT EXISTS ai_kb_owner (
    doc_id BIGINT NOT NULL PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL,
    rag_doc_id VARCHAR(80) NOT NULL UNIQUE,
    storage_key VARCHAR(36) NOT NULL UNIQUE,
    FOREIGN KEY (doc_id) REFERENCES ai_kb_doc(id) ON DELETE CASCADE,
    FOREIGN KEY (tenant_id) REFERENCES ai_tenant(tenant_id)
);

CREATE TABLE IF NOT EXISTS ai_approval_execution (
    tenant_id VARCHAR(64) NOT NULL,
    id VARCHAR(36) NOT NULL,
    intent_hash CHAR(64) NOT NULL,
    session_id VARCHAR(255) NOT NULL,
    tool VARCHAR(100) NOT NULL,
    args LONGTEXT NOT NULL,
    actor_role VARCHAR(16) NOT NULL,
    actor_id BIGINT NULL,
    actor_session_ref CHAR(64) NULL,
    approver_id BIGINT NULL,
    state VARCHAR(16) NOT NULL,
    result LONGTEXT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    PRIMARY KEY (tenant_id, id),
    UNIQUE (tenant_id, intent_hash),
    FOREIGN KEY (tenant_id) REFERENCES ai_tenant(tenant_id)
);

-- 中台评测历史按租户和领域保存。
CREATE TABLE IF NOT EXISTS ai_eval_run (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL,
    domain VARCHAR(32) NOT NULL,
    finished_at BIGINT NOT NULL,
    result_json LONGTEXT NOT NULL,
    FOREIGN KEY (tenant_id) REFERENCES ai_tenant(tenant_id)
);
