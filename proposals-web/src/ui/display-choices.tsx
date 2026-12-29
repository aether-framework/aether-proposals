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
 * The language and the theme, chosen from the menu at the end of every bar.
 *
 * @packageDocumentation
 */

import { Settings2 } from "lucide-react";
import { useId, useSyncExternalStore, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { changeLanguage, LANGUAGES } from "@/i18n/i18n.ts";
import { activeThemeChoice, setThemeChoice, subscribeTheme, type ThemeChoice } from "@/theme/theme.ts";

/** The parts of {@link ChoiceGroup}. */
export interface ChoiceGroupProps<Value extends string> {
  /** The name the group's radio buttons share. */
  readonly name: string;
  /** The group's heading, which a screen reader announces with every choice. */
  readonly legend: string;
  /** The choices in their order, each with its value and what it shows. */
  readonly choices: readonly { readonly value: Value; readonly label: ReactNode }[];
  /** The chosen value. */
  readonly value: Value;
  /**
   * Chooses a value.
   *
   * @param value - the value chosen
   */
  readonly onChange: (value: Value) => void;
}

/**
 * A group of choices in a menu, as radio buttons under a heading.
 *
 * @example
 * ```tsx
 * <ChoiceGroup name="viewer" legend={t("account.viewAs")} value={id} onChange={setId} choices={people} />
 * ```
 *
 * @param props - the group's name, its heading, its choices, the chosen one and what choosing does
 * @returns the group
 */
export function ChoiceGroup<Value extends string>({ name, legend, choices, value, onChange }: ChoiceGroupProps<Value>): ReactElement {
  return (
    <fieldset className="border-t border-border px-1 pt-2.5 pb-2 first:border-t-0 first:pt-1">
      <legend className="float-left mb-1 w-full px-2 text-caption font-semibold text-muted-foreground">{legend}</legend>
      {choices.map((choice) => (
        <label
          key={choice.value}
          className="flex h-8 cursor-pointer items-center gap-2.5 rounded-[7px] px-2 text-ui text-foreground hover:bg-glass-hover has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-ring"
        >
          <input
            type="radio"
            name={name}
            value={choice.value}
            checked={choice.value === value}
            onChange={() => onChange(choice.value)}
            className="size-3.5 accent-[var(--accent-text)] focus-visible:outline-none"
          />
          {choice.label}
        </label>
      ))}
    </fieldset>
  );
}

/**
 * The language and the theme as two groups of choices, the same in every menu that offers them.
 *
 * @remarks
 * Each group's radio buttons get a name of their own per use, so two menus on one page never share a group.
 *
 * @example
 * ```tsx
 * <div popover="auto">
 *   <DisplayChoices />
 * </div>
 * ```
 *
 * @returns the two groups
 */
export function DisplayChoices(): ReactElement {
  const { t, i18n } = useTranslation();
  const theme = useSyncExternalStore(subscribeTheme, activeThemeChoice, () => "system" as ThemeChoice);
  const id = useId().replace(/:/gu, "");
  return (
    <>
      <ChoiceGroup
        name={`language-${id}`}
        legend={t("account.language")}
        value={LANGUAGES.some((language) => language.code === i18n.language) ? i18n.language : "en"}
        onChange={(code) => void changeLanguage(code)}
        choices={LANGUAGES.map((language) => ({ value: language.code, label: <span lang={language.code}>{language.name}</span> }))}
      />
      <ChoiceGroup<ThemeChoice>
        name={`theme-${id}`}
        legend={t("account.theme")}
        value={theme}
        onChange={setThemeChoice}
        choices={[
          { value: "system", label: t("account.themeSystem") },
          { value: "light", label: t("account.themeLight") },
          { value: "dark", label: t("account.themeDark") },
        ]}
      />
    </>
  );
}

/**
 * The menu of the language and the theme for somebody not signed in: a round button at the end of the bar opens
 * {@link DisplayChoices}, as the person's menu does for somebody signed in.
 *
 * @example
 * ```tsx
 * <AppBar end={<><DisplayMenu /><SignInLink to="/sign-in" /></>} />
 * ```
 *
 * @returns the button and its menu
 */
export function DisplayMenu(): ReactElement {
  const { t } = useTranslation();
  const id = `display-${useId().replace(/:/gu, "")}`;
  return (
    <>
      <button
        type="button"
        popoverTarget={id}
        aria-label={t("account.display")}
        className="inline-grid size-9 flex-none place-items-center rounded-full text-muted-foreground hover:bg-glass-hover hover:text-foreground"
      >
        <Settings2 className="size-4" strokeWidth={1.75} aria-hidden="true" />
      </button>
      <div
        id={id}
        popover="auto"
        className="fixed inset-[60px_16px_auto_auto] m-0 max-h-[calc(100dvh-76px)] w-[248px] overflow-y-auto rounded-[12px] border border-border bg-card p-1.5 text-foreground shadow-[0_12px_32px_rgb(0_0_0/0.18)]"
      >
        <DisplayChoices />
      </div>
    </>
  );
}
