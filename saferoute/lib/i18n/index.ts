/** The reader's language: kept in this browser, shared by every component and by the Leaflet map code. */

import { useSyncExternalStore } from "react";
import { isLanguage, LANGUAGE_KEY, type Language } from "./languages";
import { TRANSLATORS, type Translate } from "./translate";

export type { Language, Translate };
export type { MessageKey } from "./messages";

const listeners = new Set<() => void>();
let current: Language | null = null;

function stored(): Language {
  try {
    const value = window.localStorage.getItem(LANGUAGE_KEY);
    return isLanguage(value) ? value : "en";
  } catch {
    return "en";
  }
}

export function getLanguage(): Language {
  if (typeof window === "undefined") return "en";
  return (current ??= stored());
}

export function setLanguage(language: Language) {
  current = language;
  try {
    window.localStorage.setItem(LANGUAGE_KEY, language);
  } catch {
    // Storage blocked: the choice lasts until the page is closed.
  }
  listeners.forEach((listener) => listener());
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  // Another tab changed it.
  const onStorage = (event: StorageEvent) => {
    if (event.key !== LANGUAGE_KEY) return;
    current = stored();
    listener();
  };
  window.addEventListener("storage", onStorage);
  return () => {
    listeners.delete(listener);
    window.removeEventListener("storage", onStorage);
  };
}

/** The translate function for the chosen language; the component redraws when it changes. */
export function useT(): Translate {
  return TRANSLATORS[useSyncExternalStore(subscribe, getLanguage, () => "en" as const)];
}

/** The same outside React (map popups, which are built when they open). */
export function currentT(): Translate {
  return TRANSLATORS[getLanguage()];
}
