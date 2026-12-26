#!/usr/bin/env node
/**
 * Aggregate L4 sommelier blind-eval scores from a local eval set JSON.
 * Usage: node scripts/ai-eval/sommelier-blind-eval-aggregate.mjs path/to/sommelier-eval-set.json
 */
import { readFileSync } from "node:fs";

const file = process.argv[2];
if (!file) {
  console.error("Usage: node sommelier-blind-eval-aggregate.mjs <eval-set.json>");
  process.exit(1);
}

const root = JSON.parse(readFileSync(file, "utf8"));
const scenarios = root.scenarios ?? root.cases ?? [];
const thresholds = root.thresholds ?? {
  hard_filter_violations: 0,
  top3_hit_rate_min: 0.8,
  top1_zero_score_max: 0,
};

let rated = 0;
let top3Hits = 0;
let top1Zero = 0;
let hardViolations = Number(root.hard_filter_violations ?? 0);

for (const scenario of scenarios) {
  const reviews = scenario.review ?? [];
  const scores = [];
  for (const entry of reviews) {
    for (const score of entry.scores ?? []) {
      if (typeof score === "number" && Number.isFinite(score)) scores.push(score);
    }
  }
  if (scores.length === 0) continue;
  rated += 1;
  const top3 = scores.slice(0, 3);
  if (top3.some((s) => s >= 2)) top3Hits += 1;
  if (scores[0] === 0) top1Zero += 1;
}

const top3Rate = rated === 0 ? 0 : top3Hits / rated;
const report = {
  file,
  rated_scenarios: rated,
  total_scenarios: scenarios.length,
  hard_filter_violations: hardViolations,
  top1_zero_count: top1Zero,
  top3_hit_rate: Number(top3Rate.toFixed(4)),
  pass: rated > 0
    && hardViolations <= thresholds.hard_filter_violations
    && top1Zero <= thresholds.top1_zero_score_max
    && top3Rate >= thresholds.top3_hit_rate_min,
  thresholds,
};

console.log(JSON.stringify(report, null, 2));
process.exit(report.pass ? 0 : 1);