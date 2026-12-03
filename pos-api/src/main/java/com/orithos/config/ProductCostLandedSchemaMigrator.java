package com.orithos.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 25)
public class ProductCostLandedSchemaMigrator implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(ProductCostLandedSchemaMigrator.class);
    private final DataSource dataSource;

    public ProductCostLandedSchemaMigrator(DataSource dataSource) { this.dataSource = dataSource; }

    @Override
    public void run(String... args) {
        try {
            ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
            populator.addScript(new ClassPathResource("db/migration_product_cost_landed.sql"));
            DatabasePopulatorUtils.execute(populator, dataSource);
            log.info("Landed product cost schema applied.");
        } catch (Exception e) {
            log.error("Landed product cost schema migration failed: {}", e.getClass().getSimpleName());
            throw new IllegalStateException("Landed product cost schema migration failed", e);
        }
    }
}
