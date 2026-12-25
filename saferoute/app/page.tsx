import type { Metadata, Viewport } from "next";
import { HomePage } from "@/components/site/HomePage";

export const metadata: Metadata = {
  title: "SafeRoute: the safer way there",
  description:
    "SafeRoute compares Fastest, Balanced and Safest routes using reported crime areas, street lighting, main roads and nearby help.",
};

export const viewport: Viewport = { themeColor: "#eef1f4" };

export default function Page() {
  return <HomePage year={new Date().getFullYear()} />;
}
