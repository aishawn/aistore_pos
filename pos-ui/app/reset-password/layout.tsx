import type { Metadata } from "next";
import { authRouteMetadata } from "@/lib/auth-metadata";

export function generateMetadata(): Promise<Metadata> {
  return authRouteMetadata("/reset-password");
}

export default function ResetPasswordLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return children;
}
