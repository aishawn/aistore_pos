import assert from "node:assert/strict";
import test from "node:test";
import {
  isValidHorizon,
  normalizeStoreSalesForecast,
  normalizeStoreSalesForecastExplanation,
} from "./store-sales-forecast.ts";

const validPayload = {
  status: "VALID",
  model: "store_weekday_harmonic_ridge_v4",
  modelVersion: "store-weekly-4",
  currency: "AUD",
  timezone: "Australia/Melbourne",
  generatedAt: "2026-12-22T06:30:00Z",
  completeThrough: "2026-12-21",
  forecastStartDate: "2026-12-23",
  forecastEndDate: "2026-12-29",
  horizonDays: 7,
  historyDaysUsed: 143,
  dataQuality: "VALID",
  confidence: "MEDIUM",
  history: [{ date: "2026-12-21", netRevenue: 4270.4, units: 180 }],
  today: { date: "2026-12-22", netRevenueSoFar: 1515.1, unitsSoFar: 42 },
  forecast: [{
    date: "2026-12-23", netRevenueP50: 4200, netRevenueP80: 4900, netRevenueP90: 5300,
    unitsP50: 170, unitsP80: 190, unitsP90: 210, closed: false,
  }],
  weeks: [{ index: 1, startDate: "2026-12-23", endDate: "2026-12-29", netRevenueP50: 28000, unitsP50: 1100 }],
  categories: [{ category: "Beer", share: 0.42, recentNetRevenue: 10000, forecastNetRevenueP50: 11760 }],
  totals: {
    netRevenue: { p50: 28000, p80: 31000, p90: 33000 },
    units: { p50: 1100, p80: 1200, p90: 1300 },
  },
  backtest: {
    folds: 12, minimumTrainingDays: 56, firstOrigin: "2026-10-01", lastOrigin: "2026-12-10",
    netRevenue: { wape: 0.061, bias: -0.02 }, units: { wape: null, bias: null },
  },
  comparisons: {
    previousPeriod: {
      available: true, from: "2026-12-09", to: "2026-12-15", netRevenue: 27000, units: 1050,
      netRevenueChangePct: 3.7, unitsChangePct: 4.8,
    },
    yearAgo: {
      available: false, from: "2025-12-24", to: "2025-12-30", netRevenue: null, units: null,
      netRevenueChangePct: null, unitsChangePct: null,
    },
  },
  limitations: ["No public holiday calendar."],
};

test("store sales forecast normalizes the valid response and its nullable accuracy metrics", () => {
  const result = normalizeStoreSalesForecast(validPayload);
  assert.ok(result);
  assert.equal(result.status, "VALID");
  assert.equal(result.currency, "AUD");
  assert.equal(result.totals?.netRevenue.p50, 28000);
  assert.equal(result.totals?.units.p90, 1300);
  assert.equal(result.forecast[0].netRevenueP90, 5300);
  assert.equal(result.backtest.netRevenue.wape, 0.061);
  assert.equal(result.backtest.units.wape, null);
  assert.equal(result.comparisons.previousPeriod.available, true);
  assert.equal(result.comparisons.yearAgo.netRevenue, null);
  assert.equal(result.today.netRevenueSoFar, 1515.1);
  assert.deepEqual(result.limitations, ["No public holiday calendar."]);
  assert.equal(result.publication.finalized, false);
  assert.equal(result.publication.trigger, "PROVISIONAL");
  assert.equal(result.publication.revision, 0);
});

test("a frozen daily publication keeps its business date and revision, and cannot be faked without a positive revision", () => {
  const frozen = normalizeStoreSalesForecast({
    ...validPayload,
    publication: {
      finalized: true,
      publicationDate: "2026-12-22",
      revision: 2,
      finalizedAt: "2026-12-22T20:15:00Z",
      trigger: "MANUAL_REVISION",
    },
  });
  assert.ok(frozen);
  assert.deepEqual(frozen.publication, {
    finalized: true,
    publicationDate: "2026-12-22",
    revision: 2,
    finalizedAt: "2026-12-22T20:15:00Z",
    trigger: "MANUAL_REVISION",
  });
  const notFinal = normalizeStoreSalesForecast({
    ...validPayload,
    publication: { finalized: true, publicationDate: "2026-12-22", revision: 0 },
  });
  assert.ok(notFinal);
  assert.equal(notFinal.publication.finalized, false);
});

test("insufficient history is a valid non-numeric response, not an error", () => {
  const result = normalizeStoreSalesForecast({
    status: "INSUFFICIENT_HISTORY",
    horizonDays: 7,
    historyDaysUsed: 12,
    currency: "AUD",
    timezone: "Australia/Melbourne",
    history: [],
    forecast: [],
    weeks: [],
    categories: [],
    totals: null,
    limitations: [],
  });
  assert.ok(result);
  assert.equal(result.status, "INSUFFICIENT_HISTORY");
  assert.equal(result.totals, null);
  assert.deepEqual(result.forecast, []);
  assert.equal(result.backtest.netRevenue.wape, null);
  assert.equal(result.comparisons.previousPeriod.available, false);
});

test("unknown response statuses are rejected and only 7/28 day horizons are selected", () => {
  assert.equal(normalizeStoreSalesForecast({ ...validPayload, status: "READY" }), null);
  assert.equal(isValidHorizon(7), true);
  assert.equal(isValidHorizon(28), true);
  assert.equal(isValidHorizon(14), false);
  assert.equal(isValidHorizon("28"), false);
});

const validExplanation = {
  source: "LLM_GENERATED",
  scope: "HORIZON",
  forecastDate: null,
  model: "store_weekday_harmonic_ridge_v4",
  modelVersion: "store-weekly-4",
  horizonDays: 7,
  completeThrough: "2026-12-21",
  cached: false,
  explanation: {
    headline: "Recent momentum and seasonal pattern",
    summary: "Recent sales and the approaching calendar peak give weight to the outlook.",
    drivers: [{
      title: "Recent momentum",
      detail: "Recent completed sales receive more weight.",
      evidenceIds: ["e1", "e2"],
    }],
  },
  evidence: [
    { id: "e1", label: "Median forecast", value: "$27,171.05 for the next 7 days", context: "Net sales ex GST." },
    { id: "e2", label: "Recent momentum", value: "+3.2%", context: "Last 7 vs prior 7 completed days." },
  ],
  disclaimer: "This is not a promise and does not use weather.",
};

test("forecast explanation keeps verified evidence and referenced AI drivers", () => {
  const result = normalizeStoreSalesForecastExplanation(validExplanation);
  assert.ok(result);
  assert.equal(result.source, "LLM_GENERATED");
  assert.equal(result.explanation?.drivers[0].title, "Recent momentum");
  assert.equal(result.evidence[0].value, "$27,171.05 for the next 7 days");
  assert.equal(result.cached, false);
});

test("explanation fallback is explicit and a narrative citing nonexistent evidence is rejected", () => {
  const fallback = normalizeStoreSalesForecastExplanation({
    ...validExplanation, source: "EVIDENCE_ONLY", explanation: null,
  });
  assert.ok(fallback);
  assert.equal(fallback.explanation, null);
  assert.equal(normalizeStoreSalesForecastExplanation({
    ...validExplanation,
    explanation: { ...validExplanation.explanation, drivers: [{ title: "Other", detail: "Unsupported.", evidenceIds: ["e99"] }] },
  }), null);
  assert.equal(normalizeStoreSalesForecastExplanation({
    ...validExplanation, source: "EVIDENCE_ONLY", explanation: null, evidence: [],
  }), null);
});
