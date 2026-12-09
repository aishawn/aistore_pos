import { redirect } from "next/navigation";

/**
 * Wine knowledge had its own page and a separate submit/review flow that
 * depended on the store's external wine-knowledge service. The catalogue is now
 * the single wine data page; this route only keeps old links working.
 */
export default function WineKnowledgeRedirect() {
  redirect("/sommelier/catalogue");
}
