import assert from "node:assert/strict";
import test from "node:test";
import { evaluationGateStatus, evaluationStatusFromEvidence } from "./ai-evaluation-gates.ts";

test("keeps an evaluation blocked when evidence or required inputs are missing", () => {
  assert.equal(evaluationGateStatus({ evidenceAvailable: false, blockers: [], passed: true }), "DATA_INSUFFICIENT");
  assert.equal(evaluationGateStatus({ evidenceAvailable: true, blockers: ["NO_RECEIPT_EVENTS"], passed: true }), "DATA_INSUFFICIENT");
});

test("distinguishes a measured failure from a data blocker", () => {
  assert.equal(evaluationGateStatus({ evidenceAvailable: true, blockers: [], passed: false }), "FAIL");
  assert.equal(evaluationGateStatus({ evidenceAvailable: true, blockers: [], passed: true }), "PASS");
});

test("does not treat scenario-only or unknown artifacts as a passed evaluation", () => {
  assert.equal(evaluationStatusFromEvidence(["SCENARIO_ONLY"], []), "DATA_INSUFFICIENT");
  assert.equal(evaluationStatusFromEvidence(["PASS"], []), "PASS");
  assert.equal(evaluationStatusFromEvidence(["FAIL"], []), "FAIL");
  assert.equal(evaluationStatusFromEvidence(["PASS", "DATA_INSUFFICIENT"], []), "DATA_INSUFFICIENT");
  assert.equal(evaluationStatusFromEvidence(["PASS"], ["COST_TAX_UNVERIFIED"]), "DATA_INSUFFICIENT");
});
