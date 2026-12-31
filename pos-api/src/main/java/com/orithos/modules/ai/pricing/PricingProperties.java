package com.orithos.modules.ai.pricing;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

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
    private boolean strategyEnabled = false;
    private double minimumMarginFloor = 0.12;
    private double maxLowerPct = 0.15;
    private double slowMovingDailyUnits = 0.25;
    private double slowMovingStockCoverDays = 60;
    private double clearanceStockCoverDays = 120;
    private int clearanceMaxSoldUnits = 1;
    private double minimumPriceChange = 0.10;
    private double roundingStep = 0.05;
    private int salesWindowDays = 28;
    private double trafficDailyUnits = 0.5;
    private Map<String, String> categoryRoles = new LinkedHashMap<>();
    private Map<String, RolePolicy> roleStrategies = new LinkedHashMap<>();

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

    /** Master switch for Phase 1 bidirectional reductions; default off. */
    public boolean isStrategyEnabled() {
        return strategyEnabled;
    }

    public void setStrategyEnabled(boolean strategyEnabled) {
        this.strategyEnabled = strategyEnabled;
    }

    public double getMinimumMarginFloor() {
        return minimumMarginFloor;
    }

    public void setMinimumMarginFloor(double minimumMarginFloor) {
        if (minimumMarginFloor > 0 && minimumMarginFloor < 1) {
            this.minimumMarginFloor = minimumMarginFloor;
        }
    }

    public double getMaxLowerPct() {
        return maxLowerPct;
    }

    public void setMaxLowerPct(double maxLowerPct) {
        if (maxLowerPct >= 0 && maxLowerPct < 1) {
            this.maxLowerPct = maxLowerPct;
        }
    }

    public double getSlowMovingDailyUnits() {
        return slowMovingDailyUnits;
    }

    public void setSlowMovingDailyUnits(double slowMovingDailyUnits) {
        if (slowMovingDailyUnits >= 0) {
            this.slowMovingDailyUnits = slowMovingDailyUnits;
        }
    }

    public double getSlowMovingStockCoverDays() {
        return slowMovingStockCoverDays;
    }

    public void setSlowMovingStockCoverDays(double slowMovingStockCoverDays) {
        if (slowMovingStockCoverDays > 0) {
            this.slowMovingStockCoverDays = slowMovingStockCoverDays;
        }
    }

    public double getClearanceStockCoverDays() {
        return clearanceStockCoverDays;
    }

    public void setClearanceStockCoverDays(double clearanceStockCoverDays) {
        if (clearanceStockCoverDays > 0) {
            this.clearanceStockCoverDays = clearanceStockCoverDays;
        }
    }

    public int getClearanceMaxSoldUnits() {
        return clearanceMaxSoldUnits;
    }

    public void setClearanceMaxSoldUnits(int clearanceMaxSoldUnits) {
        if (clearanceMaxSoldUnits >= 0) {
            this.clearanceMaxSoldUnits = clearanceMaxSoldUnits;
        }
    }

    public double getMinimumPriceChange() {
        return minimumPriceChange;
    }

    public void setMinimumPriceChange(double minimumPriceChange) {
        if (minimumPriceChange >= 0) {
            this.minimumPriceChange = minimumPriceChange;
        }
    }

    public double getRoundingStep() {
        return roundingStep;
    }

    public void setRoundingStep(double roundingStep) {
        if (roundingStep >= 0) {
            this.roundingStep = roundingStep;
        }
    }

    public int getSalesWindowDays() {
        return salesWindowDays;
    }

    public void setSalesWindowDays(int salesWindowDays) {
        if (salesWindowDays > 0) {
            this.salesWindowDays = salesWindowDays;
        }
    }

    public double getTrafficDailyUnits() {
        return trafficDailyUnits;
    }

    public void setTrafficDailyUnits(double trafficDailyUnits) {
        if (trafficDailyUnits > 0) {
            this.trafficDailyUnits = trafficDailyUnits;
        }
    }

    /**
     * Category to role map. Keys may be {@code category}, {@code vendor:category}
     * or {@code vendor:outlet:category}. Values are role names such as
     * {@code traffic}, {@code core}, {@code premium}, {@code long_tail} or
     * {@code clearance}.
     */
    public Map<String, String> getCategoryRoles() {
        return categoryRoles;
    }

    public void setCategoryRoles(Map<String, String> categoryRoles) {
        this.categoryRoles = categoryRoles == null ? new LinkedHashMap<>() : new LinkedHashMap<>(categoryRoles);
    }

    /**
     * Role strategy overrides. Keys may be {@code role}, {@code vendor:role} or
     * {@code vendor:outlet:role}. Unspecified roles keep their conservative
     * defaults; the global strategy switch still has to be enabled.
     */
    public Map<String, RolePolicy> getRoleStrategies() {
        return roleStrategies;
    }

    public void setRoleStrategies(Map<String, RolePolicy> roleStrategies) {
        this.roleStrategies = roleStrategies == null ? new LinkedHashMap<>() : new LinkedHashMap<>(roleStrategies);
    }

    /**
     * Builds the immutable engine config. Defaults intentionally allow a
     * controlled lower only after verified market evidence, and reserve
     * market-free clearance for clearance/long-tail roles.
     */
    public PricingStrategyEngine.Config strategyConfig() {
        Map<String, PricingStrategyEngine.RolePolicy> policies = new LinkedHashMap<>();
        policies.put("traffic", new PricingStrategyEngine.RolePolicy(true, false, 0.10));
        policies.put("core", new PricingStrategyEngine.RolePolicy(true, false, 0.15));
        policies.put("premium", new PricingStrategyEngine.RolePolicy(true, false, 0.12));
        policies.put("long_tail", new PricingStrategyEngine.RolePolicy(true, true, 0.20));
        policies.put("clearance", new PricingStrategyEngine.RolePolicy(true, true, 0.25));
        for (Map.Entry<String, RolePolicy> entry : roleStrategies.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            RolePolicy value = entry.getValue();
            policies.put(entry.getKey().trim().toLowerCase(Locale.ROOT),
                    new PricingStrategyEngine.RolePolicy(
                            value.isControlledLower(), value.isClearance(), value.getMaxLowerPct()));
        }
        return new PricingStrategyEngine.Config(minimumMarginFloor, maxLowerPct,
                slowMovingDailyUnits, slowMovingStockCoverDays, clearanceStockCoverDays,
                clearanceMaxSoldUnits, minimumPriceChange, roundingStep, salesWindowDays,
                trafficDailyUnits, categoryRoles, policies);
    }

    /** Mutable binding type for {@code app.pricing.role-strategies.*}. */
    public static class RolePolicy {
        private boolean controlledLower = true;
        private boolean clearance = false;
        private double maxLowerPct;

        public boolean isControlledLower() {
            return controlledLower;
        }

        public void setControlledLower(boolean controlledLower) {
            this.controlledLower = controlledLower;
        }

        public boolean isClearance() {
            return clearance;
        }

        public void setClearance(boolean clearance) {
            this.clearance = clearance;
        }

        public double getMaxLowerPct() {
            return maxLowerPct;
        }

        public void setMaxLowerPct(double maxLowerPct) {
            if (maxLowerPct >= 0 && maxLowerPct < 1) {
                this.maxLowerPct = maxLowerPct;
            }
        }
    }
}
