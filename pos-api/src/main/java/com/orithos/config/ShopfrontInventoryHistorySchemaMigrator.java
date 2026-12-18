package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Full daily on-hand history imported from Shopfront's Inventory At Date reports.
 * This is deliberately separate from the POS's native capture tables so source
 * provenance and completeness can be audited independently.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 28)
public class ShopfrontInventoryHistorySchemaMigrator implements CommandLineRunner {
    private final JdbcTemplate jdbc;

    public ShopfrontInventoryHistorySchemaMigrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS shopfront_inventory_history (
                    outlet_id BIGINT NOT NULL,
                    source VARCHAR(64) NOT NULL,
                    product_id BIGINT NOT NULL,
                    business_date DATE NOT NULL,
                    quantity NUMERIC(18, 4) NOT NULL,
                    imported_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (outlet_id, source, product_id, business_date)
                )
                """);
        jdbc.execute("""
                CREATE INDEX IF NOT EXISTS idx_shopfront_inventory_history_date
                ON shopfront_inventory_history (outlet_id, source, business_date, product_id)
                """);
    }
}
