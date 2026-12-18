package com.orithos.config;

import com.orithos.tenant.TenantShardExecutor;
import com.orithos.tenant.TenantShardRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Creates the API token tables on the active database and, when sharding is
 * enabled, on every registered business shard.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 60)
public class ApiTokenSchemaMigrator implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(ApiTokenSchemaMigrator.class);

    private final DataSource dataSource;
    private TenantShardExecutor shardExecutor;
    private TenantShardRegistry shardRegistry;

    public ApiTokenSchemaMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Autowired(required = false)
    public void setShardExecutor(TenantShardExecutor shardExecutor) {
        this.shardExecutor = shardExecutor;
    }

    @Autowired(required = false)
    public void setShardRegistry(TenantShardRegistry shardRegistry) {
        this.shardRegistry = shardRegistry;
    }

    @Override
    public void run(String... args) {
        if (shardExecutor == null || shardRegistry == null) {
            migrate();
            return;
        }
        List<Long> vendorIds;
        try {
            vendorIds = shardRegistry.vendorIds();
        } catch (RuntimeException e) {
            log.warn("API token schema migration skipped: shard registry unavailable ({})",
                    e.getClass().getSimpleName());
            return;
        }
        Set<String> migratedShards = new LinkedHashSet<>();
        for (Long vendorId : vendorIds) {
            String shardKey = shardRegistry.findShardKey(vendorId).orElse(null);
            if (shardKey == null) {
                log.warn("API token schema migration skipped: vendorId={} has no shard assignment", vendorId);
                continue;
            }
            if (!migratedShards.add(shardKey)) {
                continue;
            }
            try {
                shardExecutor.withVendor(vendorId, this::migrate);
            } catch (RuntimeException e) {
                throw new IllegalStateException(
                        "Could not create API token tables on shard for vendor " + vendorId, e);
            }
        }
        if (migratedShards.isEmpty()) {
            log.warn("API token schema migration skipped: no registered business shards");
        }
    }

    private void migrate() {
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/migration_api_tokens.sql"));
        DatabasePopulatorUtils.execute(populator, dataSource);
    }
}
