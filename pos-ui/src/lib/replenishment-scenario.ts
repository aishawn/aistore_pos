export type ReplenishmentScenarioProduct = {
  id: number;
  suggestedQuantity: number;
  unitCost?: number | null;
  leadTimeDays?: number | null;
  supplierId?: number | null;
};

export type ReplenishmentScenarioComparison = {
  currentCoverageDays: number;
  baselineCoverageDays: number;
  currentSkuCount: number;
  baselineSkuCount: number;
  currentUnits: number;
  baselineUnits: number;
  unitDelta: number;
  newlyOrderedCount: number;
  newlyOrderedUnits: number;
  noLongerOrderedCount: number;
  noLongerOrderedUnits: number;
  increasedCount: number;
  increasedUnits: number;
  decreasedCount: number;
  decreasedUnits: number;
  pricedChangedLines: number;
  unpricedChangedLines: number;
  costDelta: number;
  currentMissingLeadTimeCount: number;
  currentMissingLeadTimeUnits: number;
  baselineMissingLeadTimeCount: number;
  baselineMissingLeadTimeUnits: number;
};

function suggestedUnits(product: ReplenishmentScenarioProduct | undefined) {
  const quantity = Number(product?.suggestedQuantity);
  return Number.isFinite(quantity) && quantity > 0 ? quantity : 0;
}

function recordedCost(product: ReplenishmentScenarioProduct | undefined) {
  const cost = Number(product?.unitCost);
  return Number.isFinite(cost) && cost > 0 ? cost : null;
}

export function hasRecordedLeadTime(product: ReplenishmentScenarioProduct) {
  return typeof product.leadTimeDays === "number"
    && Number.isFinite(product.leadTimeDays)
    && product.leadTimeDays >= 0;
}

/**
 * A line needs a lead-time decision only when it is actually being recommended.
 * Zero is a confirmed same-day value; null/undefined means the supplier has not
 * supplied one and the calculation adds no lead-time days.
 */
export function needsLeadTimeReview(product: ReplenishmentScenarioProduct) {
  return !hasRecordedLeadTime(product) && suggestedUnits(product) > 0;
}

function roundMoney(value: number) {
  return Math.round((value + Number.EPSILON) * 100) / 100;
}

export function summarizeMissingLeadTime(products: readonly ReplenishmentScenarioProduct[]) {
  const supplierIds = new Set<number>();
  let count = 0;
  let units = 0;
  for (const product of products) {
    if (!needsLeadTimeReview(product)) continue;
    const quantity = suggestedUnits(product);
    count += 1;
    units += quantity;
    if (typeof product.supplierId === "number" && Number.isFinite(product.supplierId)) supplierIds.add(product.supplierId);
  }
  return { count, units, supplierIds: [...supplierIds].sort((left, right) => left - right) };
}

/**
 * Compares two plans that were requested with the same store, scope and
 * exception filter. Only coverage differs, so quantity and cost differences
 * are attributable to that choice rather than to a mixed set of products.
 */
export function compareReplenishmentScenarios(
  currentProducts: readonly ReplenishmentScenarioProduct[],
  baselineProducts: readonly ReplenishmentScenarioProduct[],
  currentCoverageDays: number,
  baselineCoverageDays: number,
): ReplenishmentScenarioComparison {
  const currentById = new Map(currentProducts.map((product) => [product.id, product]));
  const baselineById = new Map(baselineProducts.map((product) => [product.id, product]));
  const productIds = new Set([...currentById.keys(), ...baselineById.keys()]);

  let currentSkuCount = 0;
  let baselineSkuCount = 0;
  let currentUnits = 0;
  let baselineUnits = 0;
  let newlyOrderedCount = 0;
  let newlyOrderedUnits = 0;
  let noLongerOrderedCount = 0;
  let noLongerOrderedUnits = 0;
  let increasedCount = 0;
  let increasedUnits = 0;
  let decreasedCount = 0;
  let decreasedUnits = 0;
  let pricedChangedLines = 0;
  let unpricedChangedLines = 0;
  let costDelta = 0;
  const currentMissingLeadTime = summarizeMissingLeadTime(currentProducts);
  const baselineMissingLeadTime = summarizeMissingLeadTime(baselineProducts);

  for (const id of productIds) {
    const current = currentById.get(id);
    const baseline = baselineById.get(id);
    const currentQuantity = suggestedUnits(current);
    const baselineQuantity = suggestedUnits(baseline);
    const delta = currentQuantity - baselineQuantity;
    if (currentQuantity > 0) {
      currentSkuCount += 1;
      currentUnits += currentQuantity;
    }
    if (baselineQuantity > 0) {
      baselineSkuCount += 1;
      baselineUnits += baselineQuantity;
    }
    if (delta === 0) continue;

    const cost = recordedCost(current) ?? recordedCost(baseline);
    if (cost === null) unpricedChangedLines += 1;
    else {
      pricedChangedLines += 1;
      costDelta += delta * cost;
    }

    if (currentQuantity > 0 && baselineQuantity <= 0) {
      newlyOrderedCount += 1;
      newlyOrderedUnits += currentQuantity;
    } else if (currentQuantity <= 0 && baselineQuantity > 0) {
      noLongerOrderedCount += 1;
      noLongerOrderedUnits += baselineQuantity;
    } else if (delta > 0) {
      increasedCount += 1;
      increasedUnits += delta;
    } else {
      decreasedCount += 1;
      decreasedUnits += Math.abs(delta);
    }
  }

  return {
    currentCoverageDays,
    baselineCoverageDays,
    currentSkuCount,
    baselineSkuCount,
    currentUnits,
    baselineUnits,
    unitDelta: currentUnits - baselineUnits,
    newlyOrderedCount,
    newlyOrderedUnits,
    noLongerOrderedCount,
    noLongerOrderedUnits,
    increasedCount,
    increasedUnits,
    decreasedCount,
    decreasedUnits,
    pricedChangedLines,
    unpricedChangedLines,
    costDelta: roundMoney(costDelta),
    currentMissingLeadTimeCount: currentMissingLeadTime.count,
    currentMissingLeadTimeUnits: currentMissingLeadTime.units,
    baselineMissingLeadTimeCount: baselineMissingLeadTime.count,
    baselineMissingLeadTimeUnits: baselineMissingLeadTime.units,
  };
}
