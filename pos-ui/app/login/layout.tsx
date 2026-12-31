import type { Metadata } from "next";
import { authRouteMetadata } from "@/lib/auth-metadata";

export function generateMetadata(): Promise<Metadata> {
  return authRouteMetadata("/login");
}

export default function LoginLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return children;
}
