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
 * The buttons of the application: one filled lime primary per view, a tonal secondary and a quiet ghost.
 *
 * @packageDocumentation
 */

import type { ButtonHTMLAttributes, ReactElement } from "react";

import { cn } from "@/lib/cn.ts";

/**
 * The look of a button.
 *
 * @remarks
 * `primary` is the action the view exists for, filled lime with deep olive text; a view has at most one. `secondary`
 * is a tonal fill with a hairline, `ghost` only text and icon with a hover tint, `danger` a hairline in the objection
 * color for a step that destroys something.
 */
export type ButtonVariant = "primary" | "secondary" | "ghost" | "danger";

/** The classes of each look. */
const VARIANTS: Readonly<Record<ButtonVariant, string>> = {
  primary: "bg-primary text-primary-foreground hover:bg-primary-hover active:brightness-95",
  secondary: "border border-border bg-glass-selected text-foreground shadow-[inset_0_1px_0_var(--glass-shine)] hover:bg-glass-hover active:bg-glass-hover",
  ghost: "text-text-secondary hover:bg-glass-hover hover:text-foreground",
  danger: "border border-state-objection-text/45 text-state-objection-text hover:bg-glass-hover active:bg-glass-hover",
};

/** The classes every button shares, whatever its look. */
const BASE =
  "inline-flex h-9 flex-none items-center justify-center gap-1.5 rounded-[8px] px-4 text-ui font-semibold whitespace-nowrap transition-[background-color,filter] duration-150 disabled:cursor-not-allowed disabled:opacity-55 aria-disabled:cursor-not-allowed aria-disabled:opacity-55";

/**
 * Gives the classes of a button's look, for a link that leads somewhere but must read as the view's action.
 *
 * @example
 * ```tsx
 * <Link to={editor} data-variant="primary" className={buttonClass("primary")}>{t("review.fill")}</Link>
 * ```
 *
 * @param variant - the look
 * @returns the classes
 */
export function buttonClass(variant: ButtonVariant): string {
  return cn(BASE, VARIANTS[variant]);
}

/**
 * A button of the application.
 *
 * @example
 * ```tsx
 * <Button variant="primary" onClick={accept}>{t("band.accept")}</Button>
 * ```
 *
 * A caller's `className` wins over the look's classes where the two conflict.
 *
 * @param props - the look, plus every attribute of a button; `type` defaults to `button`
 * @returns the button; it carries its look in `data-variant`
 */
export function Button({
  variant = "secondary",
  className,
  type = "button",
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & { readonly variant?: ButtonVariant }): ReactElement {
  return (
    <button
      type={type}
      data-variant={variant}
      className={cn(BASE, VARIANTS[variant], className)}
      {...props}
    />
  );
}
