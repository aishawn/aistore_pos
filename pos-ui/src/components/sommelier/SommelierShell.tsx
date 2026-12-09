"use client";

import { RecommendPageHeader } from "@/components/recommend/RecommendPageHeader";

/**
 * Shared frame for the wine tool pages (catalogue, knowledge profiles, label
 * identify, bottle detail). The old centred title band duplicated the store
 * chrome; the app's page-header convention is used instead and the wine tab of
 * the recommendation workspace is always one click away.
 */
export function SommelierShell({
  children,
  title,
  subtitle,
}: {
  children: React.ReactNode;
  title?: string;
  subtitle?: string;
}) {
  return (
    <div className="flex h-full min-h-0 flex-col overflow-y-auto">
      <div className="mx-auto w-full max-w-5xl p-4 md:p-6">
        <RecommendPageHeader
          eyebrow="Wine tools"
          title={title ?? "Wine recommendations"}
          subtitle={subtitle}
          back={{ href: "/recommend?kind=wine", label: "Recommend · Wine" }}
        />
        <div className="mt-5">{children}</div>
      </div>
    </div>
  );
}
