package com.orithos.modules.ai.pricing;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Tunable safety limits for the margin-based pricing review engine.
 *
 * <p>Defaults are deliberately conservative: a single review may not propose a
 * shelf-price raise larger than 20% without a separate human review.
 */
@Component
@ConfigurationProperties(prefix = "app.pricing")
public class PricingProperties {
    private double maxRaisePct = 0.20;

    public double getMaxRaisePct() {
        return maxRaisePct;
    }

    public void setMaxRaisePct(double maxRaisePct) {
        if (maxRaisePct > 0 && maxRaisePct < 5) {
            this.maxRaisePct = maxRaisePct;
        }
    }
}
