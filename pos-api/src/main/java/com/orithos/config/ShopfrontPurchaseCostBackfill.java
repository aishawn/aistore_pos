package com.orithos.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/**
 * Rebuilds Shopfront purchase-history cost observations with the source's inventory-unit
 * semantics and seeds cost rows for outlets whose Shopfront orders predate the ledger import.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 27)
public class ShopfrontPurchaseCostBackfill implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(ShopfrontPurchaseCostBackfill.class);
    static final String REPAIR_KEY = "shopfront-purchase-cost-units-v1";

    private final DataSource dataSource;
    private final JdbcTemplate jdbc;

    public ShopfrontPurchaseCostBackfill(DataSource dataSource, JdbcTemplate jdbc) {
        this.dataSource = dataSource;
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        try {
            Integer completed = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM product_cost_ledger_repair WHERE repair_key = ?",
                    Integer.class, REPAIR_KEY);
            if (completed != null && completed > 0) {
                return;
            }
            ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
            populator.setContinueOnError(false);
            populator.addScript(new ClassPathResource("db/backfill_shopfront_purchase_cost.sql"));
            DatabasePopulatorUtils.execute(populator, dataSource);
            jdbc.update("""
                    INSERT INTO product_cost_ledger_repair (repair_key)
                    VALUES (?)
                    ON CONFLICT (repair_key) DO NOTHING
                    """, REPAIR_KEY);
            log.info("Shopfront purchase-cost ledger rebuilt with inventory-unit observations.");
        } catch (Exception e) {
            // Leave the marker unset so a subsequent restart retries after the schema and
            // data conditions are corrected. POS availability is not blocked by cost repair.
            log.error("Shopfront purchase-cost ledger repair failed: {}", e.toString());
        }
    }
}
