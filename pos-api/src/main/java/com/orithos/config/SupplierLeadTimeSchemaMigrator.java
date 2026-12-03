package com.orithos.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/**
 * Fills supplier lead time from received purchase-order due dates.
 *
 * <p>Purchase orders imported from Shopfront carry a planned delivery date
 * ({@code due_date}). The median gap to the order date, over at least five
 * received orders, is a conservative operational lead time. Existing manual
 * values are never overwritten; the source column records the derivation.
 */
@Component
@Order(32)
public class SupplierLeadTimeSchemaMigrator implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(SupplierLeadTimeSchemaMigrator.class);
    private final DataSource dataSource;

    public SupplierLeadTimeSchemaMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        try {
            ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
            populator.addScript(new ClassPathResource("db/migration_supplier_lead_time_backfill.sql"));
            DatabasePopulatorUtils.execute(populator, dataSource);
            log.info("Supplier lead time backfill applied.");
        } catch (Exception error) {
            log.error("Supplier lead time backfill failed: {}", error.getClass().getSimpleName());
            throw new IllegalStateException("Supplier lead time backfill failed", error);
        }
    }
}
