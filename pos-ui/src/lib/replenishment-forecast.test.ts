import assert from "node:assert/strict";
import test from "node:test";
import { forecastModelLabel, forecastWarningLabel, trailingAverage } from "./replenishment-forecast.ts";

const point = (date: string, units: number, extra: Partial<{ isComplete: boolean; isStockout: boolean; isClosed: boolean }> = {}) => ({
  date, units, isComplete: true, isStockout: false, isClosed: false, ...extra,
});

test("trailing average ignores today's in-progress observation", () => {
  const points = [
    point("2026-12-19", 2), point("2026-12-20", 4), point("2026-12-21", 6),
    point("2026-12-22", 1, { isComplete: false }),
  ];
  assert.deepEqual(trailingAverage(points, 2), [2, 3, 5, null]);
});

test("trailing average does not impute demand on stockout or closed days", () => {
  const points = [
    point("2026-12-18", 4), point("2026-12-19", 0, { isStockout: true }),
    point("2026-12-20", 6, { isClosed: true }), point("2026-12-21", 2),
  ];
  assert.deepEqual(trailingAverage(points, 2), [4, 2, null, 2]);
});

test("forecast labels keep the raw model visible but give operators readable names", () => {
  assert.equal(forecastModelLabel("seasonal_naive_ew_v1"), "Seasonal pattern + recent demand");
  assert.equal(forecastModelLabel("recency_weighted_mean_v1"), "Recent demand average");
  assert.equal(forecastModelLabel("unknown_model"), "unknown_model");
  assert.equal(forecastWarningLabel("RULES_FALLBACK")?.includes("rules-based"), true);
  assert.equal(forecastWarningLabel("STOCKOUT_ADJUSTED")?.includes("under-recorded"), true);
  assert.equal(forecastWarningLabel("NOT_A_CODE"), null);
});
