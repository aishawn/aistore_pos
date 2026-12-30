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
 * Ensures the supplier lead-time provenance columns exist.
 *
 * <p>This migrator is schema-only. It deliberately does not derive or clear
 * lead times on application startup: a purchase-order due date is not proof
 * that a person confirmed a supplier's fulfilment lead time.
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
            populator.addScript(new ClassPathResource("db/migration_supplier_lead_time_schema.sql"));
            DatabasePopulatorUtils.execute(populator, dataSource);
            log.info("Supplier lead time schema check applied.");
        } catch (Exception error) {
            log.error("Supplier lead time schema check failed: {}", error.getClass().getSimpleName());
            throw new IllegalStateException("Supplier lead time schema check failed", error);
        }
    }
}
