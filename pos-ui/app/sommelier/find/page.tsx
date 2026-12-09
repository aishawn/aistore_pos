import { redirect } from "next/navigation";

/** The old 6-step wine wizard is gone; its bookmark lands on the wine workspace. */
export default function SommelierFindRedirect() {
  redirect("/recommend?kind=wine");
}
