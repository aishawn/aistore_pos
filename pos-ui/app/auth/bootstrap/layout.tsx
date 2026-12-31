import type { Metadata } from "next";
import { authRouteMetadata } from "@/lib/auth-metadata";

export function generateMetadata(): Promise<Metadata> {
  return authRouteMetadata("/auth/bootstrap");
}

export default function AuthBootstrapLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return children;
}
