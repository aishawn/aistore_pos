import { readShopfrontOverview } from "@/lib/shopfront-integration-route";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return readShopfrontOverview(request);
}
