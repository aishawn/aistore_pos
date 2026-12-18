package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Stores verified historical stockout days imported from Shopfront's Inventory At Date
 * reports. The native inventory snapshot tables remain the source for the POS's own
 * end-of-day captures; imported source history is kept separate so its provenance and
 * coverage are explicit.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 26)
public class ForecastStockoutHistorySchemaMigrator implements CommandLineRunner {
    private final JdbcTemplate jdbc;

    public ForecastStockoutHistorySchemaMigrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_stockout_source_day (
                    outlet_id BIGINT NOT NULL,
                    source VARCHAR(64) NOT NULL,
                    business_date DATE NOT NULL,
                    complete BOOLEAN NOT NULL,
                    imported_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (outlet_id, source, business_date)
                )
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_stockout_day (
                    outlet_id BIGINT NOT NULL,
                    source VARCHAR(64) NOT NULL,
                    product_id BIGINT NOT NULL,
                    business_date DATE NOT NULL,
                    imported_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (outlet_id, source, product_id, business_date)
                )
                """);
        jdbc.execute("""
                CREATE INDEX IF NOT EXISTS idx_ai_forecast_stockout_day_date
                ON ai_forecast_stockout_day (outlet_id, source, business_date, product_id)
                """);
    }
}
