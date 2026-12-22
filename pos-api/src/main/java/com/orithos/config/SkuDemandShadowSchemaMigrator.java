package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Read-only-to-operations SKU demand shadow evidence. These tables are never
 * read by ReplenishmentWorkspaceService or used to form purchase quantities.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class SkuDemandShadowSchemaMigrator implements CommandLineRunner {
    private final JdbcTemplate jdbc;

    public SkuDemandShadowSchemaMigrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_sku_shadow_run (
                    id UUID PRIMARY KEY,
                    vendor_id BIGINT NOT NULL,
                    outlet_id BIGINT NOT NULL,
                    origin_date DATE NOT NULL,
                    horizon_days INTEGER NOT NULL CHECK (horizon_days IN (7, 28)),
                    model_name VARCHAR(96) NOT NULL,
                    model_version VARCHAR(96) NOT NULL,
                    baseline_model VARCHAR(160),
                    baseline_version VARCHAR(160),
                    generated_at TIMESTAMPTZ NOT NULL,
                    item_count INTEGER NOT NULL,
                    candidate_applied_count INTEGER NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    CONSTRAINT uq_ai_forecast_sku_shadow_run
                        UNIQUE (outlet_id, origin_date, horizon_days, model_version)
                )
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_sku_shadow_item (
                    run_id UUID NOT NULL REFERENCES ai_forecast_sku_shadow_run(id) ON DELETE CASCADE,
                    product_id BIGINT NOT NULL,
                    baseline_p50_total DOUBLE PRECISION NOT NULL,
                    candidate_p50_total DOUBLE PRECISION NOT NULL,
                    model_multiplier DOUBLE PRECISION NOT NULL,
                    blended_multiplier DOUBLE PRECISION NOT NULL,
                    segment VARCHAR(32) NOT NULL,
                    PRIMARY KEY (run_id, product_id)
                )
                """);
        jdbc.execute("""
                CREATE INDEX IF NOT EXISTS idx_ai_forecast_sku_shadow_run_scope
                    ON ai_forecast_sku_shadow_run (outlet_id, origin_date DESC, horizon_days)
                """);
    }
}
