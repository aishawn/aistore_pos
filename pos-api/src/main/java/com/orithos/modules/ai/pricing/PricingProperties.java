package com.orithos.modules.ai.pricing;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Tunable safety limits for the margin-based pricing review engine.
 *
 * <p>Defaults are deliberately conservative: a single review may not propose a
 * shelf-price raise larger than 20% without a separate human review, landed
 * cost evidence older than 90 days cannot produce an executable suggestion,
 * and a recently changed default shelf price enters a 14-day cooldown.
 */
@Component
@ConfigurationProperties(prefix = "app.pricing")
public class PricingProperties {
    private double maxRaisePct = 0.20;
    private int maxCostAgeDays = 90;
    private int cooldownDays = 14;
    private int promotionSnapshotMaxAgeHours = 24;

    public double getMaxRaisePct() {
        return maxRaisePct;
    }

    public void setMaxRaisePct(double maxRaisePct) {
        if (maxRaisePct > 0 && maxRaisePct < 5) {
            this.maxRaisePct = maxRaisePct;
        }
    }

    public int getMaxCostAgeDays() {
        return maxCostAgeDays;
    }

    public void setMaxCostAgeDays(int maxCostAgeDays) {
        if (maxCostAgeDays >= 1 && maxCostAgeDays <= 3650) {
            this.maxCostAgeDays = maxCostAgeDays;
        }
    }

    public int getCooldownDays() {
        return cooldownDays;
    }

    public void setCooldownDays(int cooldownDays) {
        if (cooldownDays >= 0 && cooldownDays <= 365) {
            this.cooldownDays = cooldownDays;
        }
    }

    public int getPromotionSnapshotMaxAgeHours() {
        return promotionSnapshotMaxAgeHours;
    }

    public void setPromotionSnapshotMaxAgeHours(int promotionSnapshotMaxAgeHours) {
        if (promotionSnapshotMaxAgeHours >= 1 && promotionSnapshotMaxAgeHours <= 720) {
            this.promotionSnapshotMaxAgeHours = promotionSnapshotMaxAgeHours;
        }
    }
}
