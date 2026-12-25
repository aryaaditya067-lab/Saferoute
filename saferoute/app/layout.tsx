import type { Metadata, Viewport } from "next";
import "@fontsource-variable/inter";
import "leaflet/dist/leaflet.css";
import "leaflet.markercluster/dist/MarkerCluster.css";
import "./globals.css";
import { AuthProvider } from "@/components/auth/AuthProvider";
import { LanguageSync } from "@/components/ui/LanguageSwitcher";
import { LANGUAGE_BOOT_SCRIPT } from "@/lib/i18n/languages";

export const metadata: Metadata = {
  title: "SafeRoute",
  description: "Search places, set your pickup and destination, and get real routes on OpenStreetMap.",
  applicationName: "SafeRoute",
  icons: { icon: "/icon.svg" },
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  viewportFit: "cover",
  themeColor: "#F8F4EC",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return (
    // The script in <head> may change lang before React starts.
    <html lang="en" suppressHydrationWarning>
      <head>
        <script dangerouslySetInnerHTML={{ __html: LANGUAGE_BOOT_SCRIPT }} />
      </head>
      <body className="font-sans">
        <LanguageSync />
        <AuthProvider>{children}</AuthProvider>
      </body>
    </html>
  );
}
