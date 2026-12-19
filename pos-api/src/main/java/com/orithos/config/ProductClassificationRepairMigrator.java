package com.orithos.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;

/**
 * Repairs legacy product category/tag links that point at another outlet and
 * fixes the historical CONFECTIONRY category spelling. The repair is idempotent
 * and only runs when one of those conditions is present.
 */
@Component
@Order(40)
public class ProductClassificationRepairMigrator implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(ProductClassificationRepairMigrator.class);
    private final DataSource dataSource;

    public ProductClassificationRepairMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        try {
            if (!needsRepair()) return;
            log.info("Applying product classification repair migration...");
            ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
            populator.setContinueOnError(false);
            populator.addScript(new ClassPathResource("db/migration_product_classification_repair_postgres.sql"));
            populator.execute(dataSource);
            log.info("Product classification repair migration applied.");
        } catch (Exception e) {
            log.warn("Skipped product classification repair migration: {}", e.getMessage());
        }
    }

    private boolean needsRepair() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("postgresql")) {
                return false;
            }
            return exists(connection, """
                    SELECT 1 FROM product p JOIN category c ON c.id = p.category_id
                    WHERE p.deleted_at IS NULL AND c.outlet_id <> p.outlet_id LIMIT 1
                    """)
                    || exists(connection, """
                    SELECT 1 FROM product_tag pt
                    JOIN product p ON p.id = pt.product_id AND p.deleted_at IS NULL
                    JOIN tag t ON t.id = pt.tag_id
                    WHERE t.outlet_id <> p.outlet_id LIMIT 1
                    """)
                    || exists(connection, "SELECT 1 FROM category WHERE upper(btrim(name)) = 'CONFECTIONRY' LIMIT 1");
        }
    }

    private static boolean exists(Connection connection, String sql) throws Exception {
        try (var ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next();
        }
    }
}
