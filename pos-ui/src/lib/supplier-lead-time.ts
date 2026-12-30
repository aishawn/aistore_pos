export function supplierLeadTimeNeedsConfirmation(
  isEdit: boolean,
  storedLeadTimeDays: number | null | undefined,
  leadTimeSource: string | null | undefined,
): boolean {
  return isEdit && storedLeadTimeDays != null && leadTimeSource !== "MANUAL";
}

/** Unchanged stored lead times are omitted so saving other supplier fields cannot confirm an estimate. */
export function includeLeadTimeOnSave(params: {
  isEdit: boolean;
  storedLeadTimeDays: number | null | undefined;
  leadTimeDays: string;
  leadTimeConfirmed: boolean;
}): boolean {
  if (!params.isEdit) return true;
  const stored = params.storedLeadTimeDays == null ? "" : String(params.storedLeadTimeDays);
  return params.leadTimeDays.trim() !== stored.trim() || params.leadTimeConfirmed;
}
