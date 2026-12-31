package com.orithos.modules.ai.pricing;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PricingStrategyEngineTest {

    private static final Map<String, PricingStrategyEngine.RolePolicy> POLICIES = Map.of(
            "traffic", new PricingStrategyEngine.RolePolicy(true, false, 0.10),
            "core", new PricingStrategyEngine.RolePolicy(true, false, 0.15),
            "premium", new PricingStrategyEngine.RolePolicy(true, false, 0.12),
            "long_tail", new PricingStrategyEngine.RolePolicy(true, true, 0.20),
            "clearance", new PricingStrategyEngine.RolePolicy(true, true, 0.25));

    private static PricingStrategyEngine.Config config(Map<String, String> categoryRoles,
                                                       Map<String, PricingStrategyEngine.RolePolicy> policies) {
        return new PricingStrategyEngine.Config(0.12, 0.15, 0.25, 60, 120, 1,
                0.10, 0.05, 28, 0.5, categoryRoles, policies);
    }

    private static PricingStrategyEngine.Market market(double referencePrice, int sourceCount, String status) {
        return new PricingStrategyEngine.Market(referencePrice, sourceCount, status);
    }

    private static PricingStrategyEngine.Input input(double currentPrice, Double cost, double onHand,
                                                     double soldUnits, PricingStrategyEngine.Market market,
                                                     boolean priceLocked, boolean promotionActive,
                                                     boolean promotionLookupFailed, boolean cooldownActive) {
        return new PricingStrategyEngine.Input(1L, 87L, "Wine", currentPrice, cost, 10.0,
                onHand, soldUnits, market, priceLocked, promotionActive, promotionLookupFailed,
                cooldownActive);
    }

    @Test
    void clearanceIsBoundedByTheRoleStepAndMarginFloor() {
        PricingStrategyEngine.Decision decision = PricingStrategyEngine.decide(
                input(20.0, 8.0, 100, 0, null, false, false, false, false),
                config(Map.of(), POLICIES));

        assertEquals("clearance", decision.status());
        assertTrue(decision.actionable());
        assertEquals(15.0, decision.suggestedPrice());
        assertEquals("clearance", decision.role());
        assertTrue(decision.reasonCodes().contains("STRATEGY_CLEARANCE"));
        assertTrue(decision.reasonCodes().contains("DEAD_OR_EXCESS_STOCK"));
        assertTrue(decision.suggestedMargin() >= 0.12);
    }

    @Test
    void slowMovingLowerRequiresVerifiedMarketAndIsCappedByTheRoleStep() {
        PricingStrategyEngine.Config config = config(Map.of(), POLICIES);
        PricingStrategyEngine.Decision missingMarket = PricingStrategyEngine.decide(
                input(20.0, 8.0, 8, 3, null, false, false, false, false), config);
        PricingStrategyEngine.Decision staleMarket = PricingStrategyEngine.decide(
                input(20.0, 8.0, 8, 3, market(15.0, 2, "STALE"), false, false, false, false), config);
        PricingStrategyEngine.Decision oneSource = PricingStrategyEngine.decide(
                input(20.0, 8.0, 8, 3, market(15.0, 1, "OK"), false, false, false, false), config);
        assertEquals("none", missingMarket.status());
        assertEquals("none", staleMarket.status());
        assertEquals("none", oneSource.status());

        PricingStrategyEngine.Decision lower = PricingStrategyEngine.decide(
                input(20.0, 8.0, 8, 3, market(15.0, 2, "OK"), false, false, false, false), config);
        assertEquals("lower", lower.status());
        assertTrue(lower.actionable());
        assertEquals(16.0, lower.suggestedPrice());
        assertEquals("long_tail", lower.role());
        assertTrue(lower.reasonCodes().contains("STRATEGY_SLOW_MOVING"));
        assertTrue(lower.reasonCodes().contains("MARKET_REFERENCE_LOWER"));
    }

    @Test
    void aNearMarketReferenceDoesNotTriggerAnUnnecessaryCut() {
        PricingStrategyEngine.Decision decision = PricingStrategyEngine.decide(
                input(20.0, 8.0, 8, 3, market(19.95, 2, "OK"), false, false, false, false),
                config(Map.of(), POLICIES));
        assertEquals("none", decision.status());
    }

    @Test
    void locksPromotionsUnknownPromotionStateAndCooldownAllHoldTheCurrentPrice() {
        PricingStrategyEngine.Config config = config(Map.of(), POLICIES);
        PricingStrategyEngine.Market verified = market(15.0, 2, "OK");
        assertEquals("none", PricingStrategyEngine.decide(
                input(20.0, 8.0, 100, 0, verified, true, false, false, false), config).status());
        assertEquals("none", PricingStrategyEngine.decide(
                input(20.0, 8.0, 100, 0, verified, false, true, false, false), config).status());
        assertEquals("none", PricingStrategyEngine.decide(
                input(20.0, 8.0, 100, 0, verified, false, false, true, false), config).status());
        assertEquals("none", PricingStrategyEngine.decide(
                input(20.0, 8.0, 100, 0, verified, false, false, false, true), config).status());
    }

    @Test
    void floorAndMinimumStepHoldWhenThereIsNoRoomAboveMinimumMargin() {
        PricingStrategyEngine.Config config = config(Map.of(), POLICIES);
        PricingStrategyEngine.Decision floor = PricingStrategyEngine.decide(
                input(20.0, 18.0, 100, 0, null, false, false, false, false), config);
        assertEquals("none", floor.status());
        PricingStrategyEngine.Decision tinyStep = PricingStrategyEngine.decide(
                input(10.05, 8.0, 100, 0, null, false, false, false, false), config);
        assertEquals("none", tinyStep.status());
        assertEquals("none", PricingStrategyEngine.decide(
                input(20.0, null, 100, 0, null, false, false, false, false), config).status());
    }

    @Test
    void categoryRoleMappingAndScopedRoleOverridesAreApplied() {
        PricingStrategyEngine.Config config = config(
                Map.of("Wine", "traffic"),
                Map.of("1:87:traffic", new PricingStrategyEngine.RolePolicy(true, false, 0.05)));
        PricingStrategyEngine.Decision mapped = PricingStrategyEngine.decide(
                input(20.0, 8.0, 8, 3, market(15.0, 2, "OK"), false, false, false, false), config);
        assertEquals("lower", mapped.status());
        assertEquals("traffic", mapped.role());
        assertEquals(19.0, mapped.suggestedPrice());

        PricingStrategyEngine.Config disabled = config(
                Map.of("Wine", "traffic"),
                Map.of("TRAFFIC", new PricingStrategyEngine.RolePolicy(false, false, 0.05)));
        assertEquals("none", PricingStrategyEngine.decide(
                input(20.0, 8.0, 8, 3, market(15.0, 2, "OK"), false, false, false, false),
                disabled).status());
    }

    @Test
    void rolesThatDoNotOptIntoClearanceStillNeedAMarketReference() {
        PricingStrategyEngine.Config config = config(
                Map.of("Wine", "core"),
                Map.of("core", new PricingStrategyEngine.RolePolicy(true, false, 0.15)));
        PricingStrategyEngine.Decision decision = PricingStrategyEngine.decide(
                input(20.0, 8.0, 100, 0, null, false, false, false, false), config);
        assertEquals("none", decision.status());
        assertFalse(decision.actionable());

        PricingStrategyEngine.Decision withMarket = PricingStrategyEngine.decide(
                input(20.0, 8.0, 100, 0, market(15.0, 2, "OK"), false, false, false, false), config);
        assertEquals("lower", withMarket.status());
        assertEquals("core", withMarket.role());
        assertEquals(17.0, withMarket.suggestedPrice());
    }
}
