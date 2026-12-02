import assert from "node:assert/strict";
import test from "node:test";
import { parseEvaluationBundle } from "./ai-evaluation-bundle.ts";

const validBundle = {
  bundleVersion: "retail_evaluation_bundle_v1",
  status: "RESEARCH_ONLY",
  generatedAt: "2026-12-03T00:00:00Z",
  sourceSha: "e".repeat(40),
  dataset: { store: "skr", datasetVersion: "native-v1", writeRequests: [] },
  inputs: { manifest: { fileName: "manifest.json", sha256: "a".repeat(64) } },
  modules: Object.fromEntries(["dataQuality", "forecast", "replenishment", "pricing"].map((key) =>
    [key, { status: "DATA_INSUFFICIENT", reasonCodes: ["EVIDENCE_MISSING"], evidence: {} }],
  )),
  businessOutcomeValidated: false,
};

test("accepts a versioned four-module research bundle and preserves its outlet scope", () => {
  const bundle = parseEvaluationBundle(validBundle);
  assert.equal(bundle.dataset.store, "skr");
  assert.equal(bundle.modules.forecast.status, "DATA_INSUFFICIENT");
});

test("rejects missing modules, unknown statuses, and bundles claiming business outcomes", () => {
  assert.throws(() => parseEvaluationBundle({ ...validBundle, modules: {} }), /four evaluation modules/);
  const invalidStatus = structuredClone(validBundle) as typeof validBundle;
  invalidStatus.modules.forecast.status = "SCENARIO_ONLY";
  assert.throws(() => parseEvaluationBundle(invalidStatus), /unsupported gate status/);
  assert.throws(() => parseEvaluationBundle({ ...validBundle, businessOutcomeValidated: true }), /research-only/);
  const nestedOutcomeClaim = structuredClone(validBundle) as typeof validBundle;
  (nestedOutcomeClaim.modules.forecast as Record<string, unknown>).businessOutcomeValidated = true;
  assert.throws(() => parseEvaluationBundle(nestedOutcomeClaim), /research-only/);
  const unsupportedPass = structuredClone(validBundle) as typeof validBundle;
  unsupportedPass.modules.forecast.status = "PASS";
  unsupportedPass.modules.forecast.reasonCodes = [];
  assert.throws(() => parseEvaluationBundle(unsupportedPass), /inconsistent gate status and evidence/);
  const blockerless = structuredClone(validBundle) as typeof validBundle;
  blockerless.modules.pricing.reasonCodes = [];
  assert.throws(() => parseEvaluationBundle(blockerless), /missing blocker reason codes/);
  const unexplainedFailure = structuredClone(validBundle) as typeof validBundle;
  unexplainedFailure.modules.forecast.status = "FAIL";
  unexplainedFailure.modules.forecast.reasonCodes = [];
  assert.throws(() => parseEvaluationBundle(unexplainedFailure), /missing failure reason codes/);
});

test("requires traceable input file names and SHA-256 values", () => {
  assert.throws(() => parseEvaluationBundle({ ...validBundle, inputs: {} }), /input file hashes/);
  assert.throws(() => parseEvaluationBundle({ ...validBundle, inputs: { source: { fileName: "sales.csv", sha256: "unknown" } } }), /input file hashes/);
});
