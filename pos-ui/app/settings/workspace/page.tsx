import { redirect } from "next/navigation";

/** Old address for Store mode; keep bookmarks and previously shared links working. */
export default function LegacyWorkspaceSettingsPage() {
  redirect("/settings/store-mode");
}
