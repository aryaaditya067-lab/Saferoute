import { LOCALES, type Language } from "./languages";
import { MESSAGES, PATTERNS, type MessageKey } from "./messages";

/** The {names} in a message. */
type Names<S extends string> = S extends `${string}{${infer Name}}${infer Rest}` ? Name | Names<Rest> : never;
type Args<K extends string> = [Names<K>] extends [never] ? [] : [values: Record<Names<K>, string | number>];

export interface Translate {
  /** t("{n} routes", { n: 3 }): the key is the English text; unknown keys and missing values don't compile. */
  <K extends MessageKey>(key: K, ...values: Args<K>): string;
  readonly language: Language;
  readonly locale: string;
  /**
   * For text that isn't written in this code's components (server messages, error texts, crime types):
   * translated when messages.ts knows it, unchanged when it doesn't.
   */
  readonly known: (text: string) => string;
}

const fill = (template: string, values: Record<string, string | number>) =>
  template.replace(/\{(\w+)\}/g, (hole, name: string) => String(values[name] ?? hole));

/** "Near {place}" -> /^Near (?<place>.+)$/ */
const matchers = PATTERNS.map((key) => ({
  key,
  regex: new RegExp(`^${key.replace(/[.*+?^$()|[\]\\]/g, "\\$&").replace(/\{(\w+)\}/g, "(?<$1>.+)")}$`),
}));

function create(language: Language): Translate {
  const lookup = (key: string): string | null => {
    // "Home|section" keeps two meanings of one English word apart; the part after | is never shown.
    if (language === "en") return key.split("|")[0] ?? key;
    if (!Object.hasOwn(MESSAGES, key)) return null;
    const [hi, kn] = MESSAGES[key as MessageKey];
    return language === "hi" ? hi : kn;
  };
  const t = (key: string, values: Record<string, string | number> = {}) => fill(lookup(key) ?? key, values);
  const known = (text: string): string => {
    if (language === "en") return text;
    const exact = lookup(text);
    if (exact !== null) return exact;
    for (const { key, regex } of matchers) {
      const found = regex.exec(text);
      if (found) return t(key, { ...found.groups });
    }
    return text;
  };
  return Object.assign(t, { language, locale: LOCALES[language], known }) as Translate;
}

/** One function per language, always the same one, so it can be an effect's dependency. */
export const TRANSLATORS: Record<Language, Translate> = { en: create("en"), hi: create("hi"), kn: create("kn") };
