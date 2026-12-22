import assert from "node:assert/strict";
import test from "node:test";
import { joinForecastToActual, niceChartAxis } from "./sales-forecast-chart.ts";

const lastActual = { date: "2026-12-21", x: 820, y: 130 };
const forecast = [
  { date: "2026-12-22", x: 840, y: 170 },
  { date: "2026-12-23", x: 860, y: 150 },
];

test("joinForecastToActual starts the forecast path at the last actual point", () => {
  const joined = joinForecastToActual(lastActual, forecast);

  assert.equal(joined.length, forecast.length + 1);
  assert.deepEqual(joined[0], lastActual);
  assert.deepEqual(joined.slice(1), forecast);
});

test("joinForecastToActual keeps forecast-only data and an empty outlook safe", () => {
  assert.deepEqual(joinForecastToActual(undefined, forecast), forecast);
  assert.deepEqual(joinForecastToActual(lastActual, []), []);
});

test("joinForecastToActual never duplicates a point when dates overlap", () => {
  const overlapping = [{ ...lastActual, y: 160 }, ...forecast.slice(1)];

  assert.deepEqual(joinForecastToActual(lastActual, overlapping), overlapping);
});

test("niceChartAxis keeps every tick evenly spaced and readable in net sales and units", () => {
  assert.deepEqual(niceChartAxis(9177), { max: 10000, ticks: [0, 2500, 5000, 7500, 10000] });
  assert.deepEqual(niceChartAxis(1100), { max: 1500, ticks: [0, 500, 1000, 1500] });
  assert.deepEqual(niceChartAxis(0), { max: 1, ticks: [0, 0.25, 0.5, 0.75, 1] });
});
