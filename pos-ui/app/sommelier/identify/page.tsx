import { redirect } from "next/navigation";

/**
 * The wine label photo is now a control on the single product-identify page;
 * name and barcode search there already covered the rest of this route. This
 * only keeps old links and bookmarks working.
 */
export default function SommelierIdentifyRedirect() {
  redirect("/ai/identify");
}
