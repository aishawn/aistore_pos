import { testShopfrontConnection } from "@/lib/shopfront-integration-route";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function POST(request: Request) {
  return testShopfrontConnection(request);
}
