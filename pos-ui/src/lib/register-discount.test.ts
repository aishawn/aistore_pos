import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { parseRegisterDiscount } from "./register-discount.ts";

describe("parseRegisterDiscount", () => {
  it("accepts a percentage in the documented range", () => {
    assert.deepEqual(parseRegisterDiscount("10", "percent", 20), { ok: true, percent: 10 });
    assert.deepEqual(parseRegisterDiscount("10%", "percent", 20), { ok: true, percent: 10 });
  });

  it("converts a dollar amount to the equivalent percentage", () => {
    const result = parseRegisterDiscount("$5", "amount", 20);
    assert.equal(result.ok, true);
    if (result.ok) assert.equal(result.percent, 25);
  });

  it("rejects text, empty input, and out-of-range values", () => {
    const cases: Array<[string, "percent" | "amount", number]> = [
      ["abc", "percent", 20],
      ["", "percent", 20],
      ["   ", "percent", 20],
      ["101", "percent", 20],
      ["-5", "percent", 20],
      ["5.123", "percent", 20],
      ["25", "amount", 20],
      ["0", "amount", 20],
    ];
    for (const [input, mode, total] of cases) {
      const result = parseRegisterDiscount(input, mode, total);
      assert.equal(result.ok, false, `${mode}:${input} must be rejected`);
    }
  });
});
