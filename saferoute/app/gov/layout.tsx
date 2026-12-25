import type { Metadata } from "next";

export const metadata: Metadata = {
  title: "Government Portal · SafeRoute",
  description: "Citizen safety reports, crime news and BBMP complaints for Bengaluru's officials.",
  robots: { index: false },
};

export default function GovLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return children;
}
