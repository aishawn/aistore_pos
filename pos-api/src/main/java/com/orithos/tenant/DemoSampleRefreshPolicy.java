package com.orithos.tenant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Opt-in policy for the *shared* demo stores that should return to the sample
 * baseline on a schedule. Ordinary user sample copies are never in this set.
 */
@Component
public class DemoSampleRefreshPolicy {

    private final boolean enabled;
    private final Set<String> subdomains;
    private final String label;

    public DemoSampleRefreshPolicy(
            @Value("${app.demo-sample-refresh.enabled:true}") boolean enabled,
            @Value("${app.demo-sample-refresh.subdomains:demo}") String subdomains,
            @Value("${app.demo-sample-refresh.label:Daily around 03:30 (Australia/Melbourne)}") String label) {
        this.enabled = enabled;
        this.subdomains = Arrays.stream((subdomains == null ? "" : subdomains).split(","))
                .map(String::trim)
                .map(value -> value.toLowerCase(Locale.ROOT))
                .filter(value -> !value.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        this.label = label == null ? "" : label.trim();
    }

    public boolean enabled() {
        return enabled;
    }

    public Set<String> subdomains() {
        return subdomains;
    }

    public String label() {
        return label;
    }

    public boolean appliesTo(String subdomain) {
        return enabled && subdomain != null
                && subdomains.contains(subdomain.trim().toLowerCase(Locale.ROOT));
    }
}
