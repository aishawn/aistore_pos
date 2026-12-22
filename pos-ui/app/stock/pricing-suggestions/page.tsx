export const dynamic = "force-dynamic";
export const fetchCache = "force-no-store";

import { Suspense } from "react";
import { AiShadowPage } from "@/components/ai/AiShadowPage";

export default function PricingSuggestionsRoute() {
  return (
    <Suspense fallback={<div className="grid h-full place-items-center p-8 text-sm text-[var(--oh-muted)]">Loading pricing suggestions…</div>}>
      <AiShadowPage pricingOnly />
    </Suspense>
  );
}
