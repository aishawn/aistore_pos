import { redirect } from "next/navigation";

type SearchParams = Record<string, string | string[] | undefined>;

/**
 * Legacy grocery entry point. Kept as a redirect so existing links, the AI
 * assistant card and bookmarks keep working while `/recommend?kind=grocery` is
 * the single canonical URL. Query values are carried over.
 */
export default async function RecommendGroceryRedirect({
  searchParams,
}: {
  searchParams: Promise<SearchParams>;
}) {
  const params = await searchParams;
  const query = new URLSearchParams({ kind: "grocery" });
  for (const [key, value] of Object.entries(params)) {
    if (key === "kind" || value == null) continue;
    const first = Array.isArray(value) ? value[0] : value;
    if (first) query.set(key, first);
  }
  redirect(`/recommend?${query.toString()}`);
}
