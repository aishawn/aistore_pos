"use client";

import { AiWorkspacePage } from "@/components/AiWorkspacePage";
import { AiOnlyHome } from "@/components/AiOnlyHome";
import { useAuth } from "@/lib/auth";

export default function AiPage() {
  const { user, ready } = useAuth();
  if (!ready) {
    return <p role="status" className="p-6 text-sm text-[var(--oh-muted)]">Loading AI workspace…</p>;
  }
  if (user?.workspaceMode === "AI_ONLY") {
    return <AiOnlyHome />;
  }
  return <AiWorkspacePage />;
}
