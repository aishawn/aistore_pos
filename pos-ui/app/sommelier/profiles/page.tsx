"use client";

import { Suspense } from "react";
import { WineKnowledgeProfilesPage } from "@/components/sommelier/WineKnowledgeProfilesPage";

// The page reads ?q= to pre-fill the product search, so the client tree that
// calls useSearchParams must sit inside a Suspense boundary.
export default function Page() {
  return (
    <Suspense fallback={null}>
      <WineKnowledgeProfilesPage />
    </Suspense>
  );
}
