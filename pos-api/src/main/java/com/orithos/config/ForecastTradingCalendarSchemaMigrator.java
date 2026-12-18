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
    }
}
