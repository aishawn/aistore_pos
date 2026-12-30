import { test } from "node:test";
import assert from "node:assert/strict";
import { includeLeadTimeOnSave, supplierLeadTimeNeedsConfirmation } from "./supplier-lead-time.ts";

test("saving an unrelated supplier field does not confirm a stored PO estimate", () => {
  assert.equal(
    includeLeadTimeOnSave({
      isEdit: true,
      storedLeadTimeDays: 14,
      leadTimeDays: "14",
      leadTimeConfirmed: false,
    }),
    false,
  );
});

test("the confirmation checkbox or an edited value sends the lead time", () => {
  assert.equal(
    includeLeadTimeOnSave({
      isEdit: true,
      storedLeadTimeDays: 14,
      leadTimeDays: "14",
      leadTimeConfirmed: true,
    }),
    true,
  );
  assert.equal(
    includeLeadTimeOnSave({
      isEdit: true,
      storedLeadTimeDays: 14,
      leadTimeDays: "10",
      leadTimeConfirmed: false,
    }),
    true,
  );
  assert.equal(
    includeLeadTimeOnSave({
      isEdit: true,
      storedLeadTimeDays: 14,
      leadTimeDays: "",
      leadTimeConfirmed: false,
    }),
    true,
  );
});

test("new suppliers always send their lead time and legacy values need confirmation", () => {
  assert.equal(
    includeLeadTimeOnSave({
      isEdit: false,
      storedLeadTimeDays: null,
      leadTimeDays: "",
      leadTimeConfirmed: false,
    }),
    true,
  );
  assert.equal(supplierLeadTimeNeedsConfirmation(true, 14, "DERIVED_PO_DUE_DATE"), true);
  assert.equal(supplierLeadTimeNeedsConfirmation(true, 14, null), true);
  assert.equal(supplierLeadTimeNeedsConfirmation(true, 14, "MANUAL"), false);
  assert.equal(supplierLeadTimeNeedsConfirmation(true, null, "DERIVED_PO_DUE_DATE"), false);
  assert.equal(supplierLeadTimeNeedsConfirmation(false, 14, "DERIVED_PO_DUE_DATE"), false);
});
