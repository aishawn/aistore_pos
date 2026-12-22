export const dynamic = "force-dynamic";
export const fetchCache = "force-no-store";

import { redirect } from "next/navigation";

/** Compatibility alias from the retired platform-pricing operator entry. */
export default function LegacyPricingSuggestionsRoute() {
  redirect("/stock/price-suggestions");
}
