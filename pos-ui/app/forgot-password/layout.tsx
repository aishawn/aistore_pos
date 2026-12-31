import type { Metadata } from "next";
import { authRouteMetadata } from "@/lib/auth-metadata";

export function generateMetadata(): Promise<Metadata> {
  return authRouteMetadata("/forgot-password");
}

export default function ForgotPasswordLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return children;
}
