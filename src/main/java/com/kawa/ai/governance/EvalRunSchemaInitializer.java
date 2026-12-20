package com.kawa.ai.governance;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Statement;
import java.util.Locale;

/** Adds the evaluation-history table when SQL initialization is disabled for an existing database. */
@Component
public class EvalRunSchemaInitializer implements InitializingBean {

    private final JdbcTemplate jdbc;

    public EvalRunSchemaInitializer(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void afterPropertiesSet() {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            String product = connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT);
            String textType = product.contains("mysql") ? "LONGTEXT" : "CLOB";
            String createTable = "CREATE TABLE IF NOT EXISTS ai_eval_run ("
                    + "id VARCHAR(36) NOT NULL PRIMARY KEY, "
                    + "tenant_id VARCHAR(64) NOT NULL, "
                    + "domain VARCHAR(32) NOT NULL, "
                    + "finished_at BIGINT NOT NULL, "
                    + "result_json " + textType + " NOT NULL, "
                    + "FOREIGN KEY (tenant_id) REFERENCES ai_tenant(tenant_id))";
            try (Statement statement = connection.createStatement()) {
                statement.execute(createTable);
            }
            return null;
        });
    }
}
