package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/**
 * Adds the initial-data mode column and the durable sample seed status table.
 * The script is idempotent and runs on every configured business shard.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 35)
public class TenantSampleDataSchemaMigrator implements CommandLineRunner {

    private final DataSource dataSource;

    public TenantSampleDataSchemaMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        for (DataSource target : ConnectorSchemaMigrator.migrationTargets(dataSource)) {
            ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
            populator.setContinueOnError(false);
            populator.addScript(new ClassPathResource("db/migration_tenant_sample_data.sql"));
            DatabasePopulatorUtils.execute(populator, target);
        }
    }
}
