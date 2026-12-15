package com.orithos.modules.integration.connector;

import com.orithos.tenant.TenantShardExecutor;
import com.orithos.tenant.TenantShardRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Runs connector background work for every business shard. When sharding is
 * disabled both providers are empty and the work runs once on the sole
 * datasource; with sharding enabled each vendor gets its routed datasource.
 */
@Component
public class ConnectorTenantExecutor {
    private final ObjectProvider<TenantShardExecutor> executors;
    private final ObjectProvider<TenantShardRegistry> registries;

    public ConnectorTenantExecutor(ObjectProvider<TenantShardExecutor> executors,
                                   ObjectProvider<TenantShardRegistry> registries) {
        this.executors = executors;
        this.registries = registries;
    }

    public <T> T withVendor(Long vendorId, Supplier<T> work) {
        TenantShardExecutor executor = vendorId == null ? null : executors.getIfAvailable();
        if (executor == null) return work.get();
        return executor.withVendor(vendorId, work);
    }

    public void forEachVendor(Consumer<Long> work) {
        TenantShardExecutor executor = executors.getIfAvailable();
        TenantShardRegistry registry = registries.getIfAvailable();
        if (executor == null || registry == null) {
            work.accept(null);
            return;
        }
        for (Long vendorId : registry.vendorIds()) {
            executor.withVendor(vendorId, () -> work.accept(vendorId));
        }
    }
}
