"use client";

import { Languages } from "lucide-react";
import { useLayoutEffect } from "react";
import { getLanguage, setLanguage, useT, type Language } from "@/lib/i18n";
import { LANGUAGES } from "@/lib/i18n/languages";

/**
 * English / हिन्दी / ಕನ್ನಡ. The phone's or browser's own list opens on tap: the real select lies
 * invisibly over the icon and the short name.
 */
export function LanguageSwitcher({ className = "", compact = false }: { className?: string; compact?: boolean }) {
  const { language } = useT();
  return (
    <span
      className={`relative inline-flex shrink-0 items-center justify-center gap-1.5 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-brand ${className}`}
      title="Language · भाषा · ಭಾಷೆ"
    >
      <Languages className="size-4 shrink-0" aria-hidden="true" />
      <span className={compact ? "hidden md:inline" : ""} aria-hidden="true">
        {LANGUAGES.find((l) => l.id === language)?.short}
      </span>
      <select
        aria-label="Language · भाषा · ಭಾಷೆ"
        value={language}
        onChange={(event) => setLanguage(event.target.value as Language)}
        className="absolute inset-0 size-full cursor-pointer appearance-none text-[16px] opacity-0"
      >
        {LANGUAGES.map((l) => (
          <option key={l.id} value={l.id} lang={l.id} className="text-ink">
            {l.name}
          </option>
        ))}
      </select>
    </span>
  );
}

/** Keeps <html lang> right and shows the page once it is in the reader's language (see LANGUAGE_BOOT_SCRIPT). */
export function LanguageSync() {
  const { language } = useT();
  useLayoutEffect(() => {
    // The first pass repeats the prerendered English; the chosen language follows at once.
    if (language !== getLanguage()) return;
    document.documentElement.lang = language;
    document.documentElement.removeAttribute("data-translating");
  }, [language]);
  return null;
}
