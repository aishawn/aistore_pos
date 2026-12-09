import { redirect } from "next/navigation";

type SearchParams = Record<string, string | string[] | undefined>;

/**
 * The wine hub page was a second chooser between the same tasks. It now lands on
 * the wine tab of the single workspace. The wine tool pages (`/sommelier/wine`,
 * `/catalogue`, `/profiles`, `/identify`) keep their own routes.
 */
export default async function SommelierRedirect({ searchParams }: { searchParams: Promise<SearchParams> }) {
  const params = await searchParams;
  const query = new URLSearchParams({ kind: "wine" });
  for (const [key, value] of Object.entries(params)) {
    if (key === "kind" || value == null) continue;
    const first = Array.isArray(value) ? value[0] : value;
    if (first) query.set(key, first);
  }
  redirect(`/recommend?${query.toString()}`);
}
