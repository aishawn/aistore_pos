package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Durable daily store-sales publications. A business date and horizon can have
 * several immutable revisions, but at most one current row. The response and
 * the exact history/calendar evidence used to generate it are retained.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 29)
public class ForecastStoreSalesPublicationSchemaMigrator implements CommandLineRunner {
    private final JdbcTemplate jdbc;

    public ForecastStoreSalesPublicationSchemaMigrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_store_sales_final (
                    id UUID PRIMARY KEY,
                    vendor_id BIGINT NOT NULL,
                    outlet_id BIGINT NOT NULL,
                    publication_date DATE NOT NULL,
                    horizon_days INTEGER NOT NULL CHECK (horizon_days BETWEEN 1 AND 90),
                    revision INTEGER NOT NULL CHECK (revision > 0),
                    is_current BOOLEAN NOT NULL DEFAULT TRUE,
                    trigger_code VARCHAR(40) NOT NULL,
                    finalized_by VARCHAR(120) NOT NULL,
                    source_version TEXT NOT NULL,
                    model_name TEXT NOT NULL,
                    model_version TEXT NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    data_quality VARCHAR(32) NOT NULL,
                    generated_at TIMESTAMPTZ NOT NULL,
                    finalized_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    evidence_json JSONB NOT NULL,
                    response_json JSONB NOT NULL,
                    CONSTRAINT uq_ai_forecast_store_sales_final_revision
                        UNIQUE (vendor_id, outlet_id, publication_date, horizon_days, revision)
                )
                """);
        jdbc.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS uq_ai_forecast_store_sales_final_current
                    ON ai_forecast_store_sales_final (outlet_id, publication_date, horizon_days)
                    WHERE is_current = TRUE
                """);
        jdbc.execute("""
                CREATE INDEX IF NOT EXISTS idx_ai_forecast_store_sales_final_lookup
                    ON ai_forecast_store_sales_final (vendor_id, outlet_id, publication_date DESC, horizon_days, revision DESC)
                """);
    }
}
