import { Suspense } from "react";
import { RecommendWorkspacePage } from "@/components/recommend/RecommendWorkspacePage";

/**
 * One recommendation workspace for wine and grocery.
 *
 * `useSearchParams` needs a Suspense boundary so the shell can prerender; the
 * workspace itself renders from the URL on the client.
 */
export default function RecommendPage() {
  return (
    <Suspense fallback={<RecommendFallback />}>
      <RecommendWorkspacePage />
    </Suspense>
  );
}

function RecommendFallback() {
  return (
    <div className="flex h-full min-h-0 flex-col overflow-y-auto">
      <div className="mx-auto w-full max-w-[1440px] p-4 md:p-6">
        <p className="text-xs font-semibold uppercase tracking-[.12em] text-[var(--oh-muted)]">Customer help</p>
        <h1 className="mt-1 text-2xl font-semibold tracking-tight text-[var(--oh-text)]">Recommend</h1>
        <p role="status" className="mt-2 text-sm text-[var(--oh-muted)]">
          Loading recommendations…
        </p>
      </div>
    </div>
  );
}
