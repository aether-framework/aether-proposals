/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * The translation setup of the application: English and German, both complete.
 *
 * @remarks
 * The language is the one the person chose before, else the first of the browser's preferred languages the application
 * speaks, else English. The choice is remembered in the browser and written to the `lang` attribute of the page, so
 * screen readers and line breaking follow it.
 *
 * @packageDocumentation
 */

import i18next from "i18next";
import { initReactI18next } from "react-i18next";

import { de } from "@/i18n/locales/de.ts";
import { en } from "@/i18n/locales/en.ts";

/**
 * A language the application speaks.
 */
export interface Language {
  /** The BCP 47 code, for example `de`. */
  readonly code: string;
  /** The name of the language in that language, for example `Deutsch`. */
  readonly name: string;
}

/**
 * The languages the application speaks, in the order a language menu lists them.
 */
export const LANGUAGES: readonly Language[] = [
  { code: "en", name: "English" },
  { code: "de", name: "Deutsch" },
];

/** The browser storage key of the chosen language. */
const STORAGE_KEY = "aether-proposals.language";

/**
 * Picks the language to start with.
 *
 * @returns the code of a language in {@link LANGUAGES}
 */
function initialLanguage(): string {
  const known = new Set(LANGUAGES.map((language) => language.code));
  try {
    const stored = window.localStorage.getItem(STORAGE_KEY);
    if (stored !== null && known.has(stored)) {
      return stored;
    }
  } catch {
    // Storage can be blocked; the browser's preference decides then.
  }
  for (const preferred of navigator.languages) {
    const base = preferred.toLowerCase().split("-")[0] ?? "";
    if (known.has(base)) {
      return base;
    }
  }
  return "en";
}

/**
 * Switches the language of the application and remembers the choice.
 *
 * @param code - the code of a language in {@link LANGUAGES}
 * @returns when the texts are switched
 */
export async function changeLanguage(code: string): Promise<void> {
  try {
    window.localStorage.setItem(STORAGE_KEY, code);
  } catch {
    // Without storage the choice lasts until the page is reloaded.
  }
  await i18next.changeLanguage(code);
}

i18next.on("languageChanged", (code) => {
  document.documentElement.lang = code;
});

// The catalogs are bundled, so initialization completes synchronously and no screen renders without texts.
void i18next.use(initReactI18next).init({
  resources: { en: { translation: en }, de: { translation: de } },
  lng: initialLanguage(),
  fallbackLng: "en",
  interpolation: { escapeValue: false },
  returnNull: false,
});
document.documentElement.lang = i18next.language;

/**
 * The configured i18next instance, for code outside React; components use `useTranslation`.
 */
export const i18n = i18next;
