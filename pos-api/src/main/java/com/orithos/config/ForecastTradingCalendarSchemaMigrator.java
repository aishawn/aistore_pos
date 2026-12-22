package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Explicit outlet closure calendar used to keep closed days out of demand training
 * and to return zero forecasts for known future closures. Rows are maintained
 * independently from sales; an absent row means the outlet is treated as open.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 27)
public class ForecastTradingCalendarSchemaMigrator implements CommandLineRunner {
    private final JdbcTemplate jdbc;

    public ForecastTradingCalendarSchemaMigrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_trading_closure (
                    outlet_id BIGINT NOT NULL,
                    calendar_date DATE NOT NULL,
                    source VARCHAR(64) NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (outlet_id, calendar_date)
                )
                """);
        // Point-in-time promotion calendar history for future feature
        // validation. The live snapshot table keeps only its latest row.
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_promotion_calendar_snapshot (
                    outlet_id BIGINT NOT NULL,
                    observed_at TIMESTAMPTZ NOT NULL,
                    promotion_id TEXT NOT NULL,
                    promotion_name VARCHAR(240),
                    active BOOLEAN NOT NULL,
                    starts_at TIMESTAMPTZ,
                    ends_at TIMESTAMPTZ,
                    criteria_count INTEGER NOT NULL,
                    item_count INTEGER NOT NULL,
                    PRIMARY KEY (outlet_id, observed_at, promotion_id)
                )
                """);
        jdbc.execute("""
                CREATE INDEX IF NOT EXISTS idx_ai_forecast_promotion_calendar_outlet
                    ON ai_forecast_promotion_calendar_snapshot (outlet_id, observed_at)
                """);
    }
}
