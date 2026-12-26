package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Counterfactual replenishment evidence from SKU shadow totals. Never read by
 * ReplenishmentWorkspaceService and never updates purchase suggestions.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 31)
public class ReplenishmentDecisionShadowSchemaMigrator implements CommandLineRunner {
    private final JdbcTemplate jdbc;

    public ReplenishmentDecisionShadowSchemaMigrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_replenishment_shadow_run (
                    id UUID PRIMARY KEY,
                    sku_shadow_run_id UUID NOT NULL REFERENCES ai_forecast_sku_shadow_run(id) ON DELETE CASCADE,
                    vendor_id BIGINT NOT NULL,
                    outlet_id BIGINT NOT NULL,
                    origin_date DATE NOT NULL,
                    horizon_days INTEGER NOT NULL,
                    coverage_days INTEGER NOT NULL,
                    sku_shadow_model_version VARCHAR(96) NOT NULL,
                    generated_at TIMESTAMPTZ NOT NULL,
                    product_count INTEGER NOT NULL,
                    compared_count INTEGER NOT NULL,
                    baseline_suggested_units DOUBLE PRECISION NOT NULL,
                    candidate_suggested_units DOUBLE PRECISION NOT NULL,
                    baseline_positive_lines INTEGER NOT NULL,
                    candidate_positive_lines INTEGER NOT NULL,
                    CONSTRAINT uq_ai_forecast_replenishment_shadow_run
                        UNIQUE (sku_shadow_run_id, coverage_days)
                )
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_replenishment_shadow_item (
                    replenishment_shadow_run_id UUID NOT NULL
                        REFERENCES ai_forecast_replenishment_shadow_run(id) ON DELETE CASCADE,
                    product_id BIGINT NOT NULL,
                    baseline_daily_demand DOUBLE PRECISION NOT NULL,
                    candidate_daily_demand DOUBLE PRECISION NOT NULL,
                    effective_coverage_days INTEGER NOT NULL,
                    on_hand DOUBLE PRECISION NOT NULL,
                    on_order DOUBLE PRECISION NOT NULL,
                    baseline_suggested DOUBLE PRECISION NOT NULL,
                    candidate_suggested DOUBLE PRECISION NOT NULL,
                    PRIMARY KEY (replenishment_shadow_run_id, product_id)
                )
                """);
        jdbc.execute("""
                CREATE INDEX IF NOT EXISTS idx_ai_forecast_replenishment_shadow_scope
                    ON ai_forecast_replenishment_shadow_run (outlet_id, origin_date DESC, horizon_days)
                """);
    }
}