import assert from "node:assert/strict";
import test from "node:test";
import {
  aggregateBacktestCycles,
  niceErrorLimit,
  normalizeStoreSalesBacktest,
  sliceBacktestSeries,
  summarizeBacktest,
  type StoreSalesBacktestPoint,
} from "./store-sales-backtest.ts";

function point(date: string, actual: number, predicted: number, unitsActual: number, unitsPredicted: number, cycle: number, leadDays = 1): StoreSalesBacktestPoint {
  return {
    date, actualNetRevenue: actual, actualUnits: unitsActual,
    predictedNetRevenueP50: predicted, predictedUnitsP50: unitsPredicted,
    leadDays, cycle, closed: actual === 0,
  };
}

function closeTo(actual: number | null, expected: number) {
  assert.ok(actual != null);
  assert.ok(Math.abs(actual - expected) < 1e-9, `${actual} should be close to ${expected}`);
}

test("normalizes a valid backtest series and rejects unsupported horizons", () => {
  const result = normalizeStoreSalesBacktest({
    status: "VALID", model: "store_weekday_harmonic_ridge_v4", modelVersion: "store-weekly-4",
    currency: "AUD", timezone: "Australia/Melbourne", generatedAt: "2026-12-23T00:00:00Z",
    completeThrough: "2026-12-23", evaluatedThrough: "2026-12-22", horizonDays: 28, cycles: 2,
    series: [
      { date: "2026-12-02", actualNetRevenue: 120, actualUnits: 12, predictedNetRevenueP50: 118, predictedUnitsP50: 11, leadDays: 2, cycle: 2, closed: false },
      { date: "2026-12-01", actualNetRevenue: 100, actualUnits: 10, predictedNetRevenueP50: 105, predictedUnitsP50: 12, leadDays: 1, cycle: 2, closed: false },
    ],
    limitations: ["Backtest only."],
  });

  assert.ok(result);
  assert.equal(result.horizonDays, 28);
  assert.equal(result.cycles, 2);
  assert.equal(result.completeThrough, "2026-12-23");
  assert.equal(result.evaluatedThrough, "2026-12-22");
  assert.deepEqual(result.series.map((item) => item.date), ["2026-12-01", "2026-12-02"]);
  assert.deepEqual(result.limitations, ["Backtest only."]);
  assert.equal(normalizeStoreSalesBacktest({ status: "VALID", horizonDays: 14, series: [] }), null);
  assert.equal(normalizeStoreSalesBacktest({ status: "READY", horizonDays: 7, series: [] }), null);
});

test("slices 3, 6, 12 month ranges relative to the completed date and keeps all for the all option", () => {
  const series = [
    point("2025-12-23", 100, 100, 10, 10, 1),
    point("2026-06-26", 100, 100, 10, 10, 2),
    point("2026-09-24", 100, 100, 10, 10, 3),
    point("2026-12-22", 100, 100, 10, 10, 4),
  ];

  assert.deepEqual(sliceBacktestSeries(series, "3m", "2026-12-22").map((item) => item.date), ["2026-09-24", "2026-12-22"]);
  assert.deepEqual(sliceBacktestSeries(series, "6m", "2026-12-22").map((item) => item.date), ["2026-06-26", "2026-09-24", "2026-12-22"]);
  assert.deepEqual(sliceBacktestSeries(series, "12m", "2026-12-22").map((item) => item.date), ["2025-12-23", "2026-06-26", "2026-09-24", "2026-12-22"]);
  assert.deepEqual(sliceBacktestSeries(series, "all", "2026-12-22"), series);
});

test("summary scores complete forecast cycles only, with cycle-total WAPE and signed bias for both metrics", () => {
  const points = [
    point("2026-12-17", 100, 110, 10, 12, 1, 1),
    point("2026-12-18", 200, 170, 20, 19, 1, 2),
    point("2026-12-19", 300, 360, 30, 36, 2, 1),
    point("2026-12-20", 100, 100, 10, 10, 2, 2),
    point("2026-12-21", 50, 50, 5, 5, 3, 1),
  ];

  const revenue = summarizeBacktest(points, "revenue", 2);
  closeTo(revenue.wape, 80 / 700);
  closeTo(revenue.bias, 40 / 700);
  closeTo(revenue.within10Pct, 0.5);
  assert.equal(revenue.days, 5);
  assert.equal(revenue.within10Cycles, 1);
  assert.equal(revenue.cycles, 2);
  assert.equal(revenue.partialCycles, 1);

  const units = summarizeBacktest(points, "units", 2);
  closeTo(units.wape, 7 / 70);
  closeTo(units.bias, 7 / 70);
  closeTo(units.within10Pct, 0.5);
});

test("summary reports null accuracy when complete cycles have no actual sales denominator", () => {
  assert.deepEqual(summarizeBacktest([point("2026-12-24", 0, 0, 0, 0, 1, 1), point("2026-12-25", 0, 0, 0, 0, 1, 2)], "revenue", 2), {
    wape: null, bias: null, within10Pct: null, days: 2, within10Cycles: 0, cycles: 0, partialCycles: 0,
  });
});

test("aggregates daily rows into complete and partial cycles for the cycle-total view", () => {
  const points = [
    point("2026-12-17", 100, 110, 10, 12, 1, 1),
    point("2026-12-18", 200, 170, 20, 19, 1, 2),
    point("2026-12-19", 300, 360, 30, 36, 2, 1),
    point("2026-12-20", 100, 100, 10, 10, 2, 2),
    point("2026-12-21", 50, 50, 5, 5, 3, 1),
  ];

  const cycles = aggregateBacktestCycles(points, 2);

  assert.equal(cycles.length, 3);
  assert.deepEqual(cycles[0], {
    cycle: 1, from: "2026-12-17", to: "2026-12-18", days: 2, complete: true,
    actualNetRevenue: 300, actualUnits: 30, predictedNetRevenueP50: 280, predictedUnitsP50: 31,
  });
  assert.deepEqual(cycles[1], {
    cycle: 2, from: "2026-12-19", to: "2026-12-20", days: 2, complete: true,
    actualNetRevenue: 400, actualUnits: 40, predictedNetRevenueP50: 460, predictedUnitsP50: 46,
  });
  assert.equal(cycles[2].complete, false);
  assert.equal(cycles[2].days, 1);
});

test("niceErrorLimit keeps at least a plus/minus ten percent tolerance lane and adds headroom", () => {
  assert.equal(niceErrorLimit(0.05), 0.2);
  assert.equal(niceErrorLimit(0.25), 0.3);
  assert.equal(niceErrorLimit(0.6), 0.75);
  assert.equal(niceErrorLimit(4), 5);
});
