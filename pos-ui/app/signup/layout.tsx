import type { Metadata } from "next";
import { authRouteMetadata } from "@/lib/auth-metadata";

export function generateMetadata(): Promise<Metadata> {
  return authRouteMetadata("/signup");
}

export default function SignupLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return children;
}
