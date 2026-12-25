/** The languages the site can be read in. English is the text in the code; see messages.ts for the others. */

export type Language = "en" | "hi" | "kn";

export const LANGUAGES: Array<{ id: Language; name: string; short: string }> = [
  { id: "en", name: "English", short: "EN" },
  { id: "hi", name: "हिन्दी", short: "हिं" },
  { id: "kn", name: "ಕನ್ನಡ", short: "ಕ" },
];

/** For dates and numbers. */
export const LOCALES: Record<Language, string> = { en: "en-IN", hi: "hi-IN", kn: "kn-IN" };

export const LANGUAGE_KEY = "saferoute.language";

export function isLanguage(value: unknown): value is Language {
  return LANGUAGES.some((l) => l.id === value);
}

/**
 * Runs in <head> before the page is drawn. Pages are prerendered in English, so for a reader of another
 * language they stay hidden (globals.css) until LanguageSync has put the translation in; never longer
 * than 3 seconds, in case the scripts don't load.
 */
export const LANGUAGE_BOOT_SCRIPT = `try{var l=localStorage.getItem("${LANGUAGE_KEY}");if(l==="hi"||l==="kn"){var h=document.documentElement;h.lang=l;h.setAttribute("data-translating","");setTimeout(function(){h.removeAttribute("data-translating")},3000)}}catch(e){}`;
