import { saveShopfrontCredentials } from "@/lib/shopfront-integration-route";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function PUT(request: Request) {
  return saveShopfrontCredentials(request);
}
