package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.Collection;
import java.util.List;

/** Creates the username/password connector control-plane and staging tables. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 31)
public class ConnectorSchemaMigrator implements CommandLineRunner {
    private final DataSource dataSource;

    public ConnectorSchemaMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        for (DataSource target : migrationTargets(dataSource)) {
            ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
            populator.setContinueOnError(false);
            populator.setSeparator(";");
            populator.addScript(new ClassPathResource("db/migration_connector_sources.sql"));
            populator.addScript(new ClassPathResource("db/migration_connector_import.sql"));
            populator.addScript(new ClassPathResource("db/migration_shopfront_ai_connection.sql"));
            populator.addScript(new ClassPathResource("db/backfill_connector_inventory_normalization.sql"));
            DatabasePopulatorUtils.execute(populator, target);
        }
    }

    static Collection<? extends DataSource> migrationTargets(DataSource dataSource) {
        return dataSource instanceof ShardRoutingDataSource routed
                ? routed.businessShardDataSources().values()
                : List.of(dataSource);
    }
}
