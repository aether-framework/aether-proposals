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
 * The finder's tabs: the built-in views, the person's saved views, the search typed when it is no view, and saving it.
 *
 * @packageDocumentation
 */

import { Ellipsis, Search, Star } from "lucide-react";
import { useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { SavedView } from "@/api/types.ts";
import { Link, navigate, pathOf } from "@/app/router.tsx";
import { cn } from "@/lib/cn.ts";
import { finderQuery, type FinderView } from "@/pages/project/finder-address.ts";
import type { SavedViews } from "@/pages/project/use-saved-views.ts";
import { Button } from "@/ui/button.tsx";

/** The look of one tab. */
const TAB =
  "relative inline-flex h-[38px] flex-none items-center gap-[7px] rounded-t-[8px] px-3 text-ui whitespace-nowrap hover:bg-glass-hover";

/** The look of a tab not chosen. */
const UNCHOSEN = "font-[550] text-text-secondary";

/** The look of the chosen tab, with its moss line on the rule below. */
const CHOSEN =
  "bg-card/75 font-[650] text-foreground after:absolute after:inset-x-2 after:-bottom-px after:h-0.5 after:rounded-[2px] after:bg-accent-text";

/** What {@link FinderTabs} needs. */
export interface FinderTabsProps {
  /** The project's key. */
  readonly project: string;
  /** Every view the finder offers, built in and saved. */
  readonly views: readonly FinderView[];
  /** How many proposals each view finds, by its id; missing while counted. */
  readonly counts: Readonly<Record<string, number | null>>;
  /** The id of the view whose search runs, or `null` when the search typed is no view's. */
  readonly selected: string | null;
  /** The search that runs. */
  readonly query: string;
  /** How many proposals the search finds, or `null` while it runs. */
  readonly total: number | null;
  /** The current year, named by "decided this year". */
  readonly year: number;
  /** The saved views and their changes. */
  readonly saved: SavedViews;
}

/** A message under the tabs, with the deleted view an undo brings back. */
interface Notice {
  /** The message key. */
  readonly key: string;
  /** The view's name, for the message. */
  readonly name?: string;
  /** The deleted view and its place, while it can be brought back. */
  readonly undo?: { readonly view: SavedView; readonly position: number };
}

/**
 * The tabs above the results. Each view is a link, so the back button and a new tab work; the chosen saved view has a
 * menu to rename, move or delete it, and a search that is no view can be saved as one.
 *
 * @param props - the views, their counts, the choice and the saved views
 * @returns the tabs
 */
export function FinderTabs({ project, views, counts, selected, query, total, year, saved }: FinderTabsProps): ReactElement {
  const { t } = useTranslation();
  const [notice, setNotice] = useState<Notice | null>(null);
  const [saving, setSaving] = useState(false);
  const [menu, setMenu] = useState(false);
  const [renaming, setRenaming] = useState(false);
  const base = pathOf({ page: "project", project });
  const chosenSaved = saved.views.find((view) => String(view.number) === selected) ?? null;
  const canSave = saved.status === "ready" && selected === null && query.trim() !== "";

  const answered = (key: string | null, name?: string) => setNotice(key === null ? null : { key, name });

  const save = (name: string) => {
    saved.create(name, query).then((key) => {
      if (key !== null) {
        answered(key, name);
        return;
      }
      setSaving(false);
      setNotice({ key: "finder.viewSaved", name });
    });
  };

  const remove = (view: SavedView) => {
    const position = saved.views.findIndex((each) => each.number === view.number);
    setMenu(false);
    saved.remove(view).then((key) => {
      if (key !== null) {
        answered(key, view.name);
        return;
      }
      setNotice({ key: "finder.viewDeleted", name: view.name, undo: { view, position } });
      navigate(`${base}${finderQuery(view.query, views.filter((each) => each.saved !== view.number))}`, { replace: true });
    });
  };

  const undo = (deleted: { readonly view: SavedView; readonly position: number }) => {
    setNotice(null);
    saved.restore(deleted.view, deleted.position).then((key) => answered(key, deleted.view.name));
  };

  return (
    <div className="border-b border-border">
      <nav aria-label={t("finder.views")} className="flex items-end gap-0.5 overflow-x-auto px-2 pt-1 [scrollbar-width:none] md:px-[22px]">
        {views.map((view) => {
          const chosen = view.id === selected;
          const name = view.saved === null ? t(`finder.view-${view.id}`, { year }) : (saved.views.find((each) => each.number === view.saved)?.name ?? "");
          const count = counts[view.id];
          return (
            <span key={view.id} className="relative flex flex-none items-end">
              <Link to={`${base}${finderQuery(view.query, views, view.id)}`} aria-current={chosen ? "page" : undefined} className={`${TAB} ${chosen ? CHOSEN : UNCHOSEN}`}>
                {view.saved === null ? null : <Star className="size-3.5 text-text-secondary" aria-hidden="true" />}
                {name}
                <span className={cn("font-normal tabular-nums", view.id === "mine" ? "font-[650] text-accent-text" : "text-text-secondary")}>
                  {count === null || count === undefined ? "" : count.toLocaleString()}
                </span>
              </Link>
              {chosen && chosenSaved !== null ? (
                <button
                  type="button"
                  aria-label={t("finder.viewMenu", { name })}
                  aria-expanded={menu}
                  onClick={() => {
                    setMenu((open) => !open);
                    setRenaming(false);
                  }}
                  className="mb-1.5 ml-0.5 grid size-7 place-items-center rounded-[6px] text-text-secondary hover:bg-glass-hover hover:text-foreground"
                >
                  <Ellipsis className="size-4" aria-hidden="true" />
                </button>
              ) : null}
            </span>
          );
        })}
        {selected === null ? (
          <span aria-current="page" className={`${TAB} ${CHOSEN}`}>
            <Search className="size-3.5" aria-hidden="true" />
            {t("finder.thisSearch")}
            <span className="font-normal text-text-secondary tabular-nums">{total === null ? "" : total.toLocaleString()}</span>
          </span>
        ) : null}
        {canSave && !saving ? (
          <button type="button" onClick={() => setSaving(true)} className={`${TAB} ml-auto font-semibold text-accent-text max-md:hidden`}>
            <Star className="size-3.5" aria-hidden="true" />
            {t("finder.saveView")}
          </button>
        ) : null}
      </nav>
      {saving && canSave ? <NameForm label={t("finder.viewName")} submit={t("finder.save")} initial="" onSubmit={save} onCancel={() => setSaving(false)} /> : null}
      {menu && chosenSaved !== null ? (
        renaming ? (
          <NameForm
            label={t("finder.viewName")}
            submit={t("finder.rename")}
            initial={chosenSaved.name}
            onSubmit={(name) => {
              saved.rename(chosenSaved, name).then((key) => {
                answered(key, name);
                if (key === null) setMenu(false);
              });
            }}
            onCancel={() => setRenaming(false)}
          />
        ) : (
          <div className="flex flex-wrap items-center gap-1 px-2 py-2 md:px-[22px]">
            <Button variant="ghost" onClick={() => setRenaming(true)}>
              {t("finder.rename")}
            </Button>
            <Button variant="ghost" disabled={saved.views[0]?.number === chosenSaved.number} onClick={() => void saved.move(chosenSaved, -1).then((key) => answered(key))}>
              {t("finder.moveLeft")}
            </Button>
            <Button variant="ghost" disabled={saved.views.at(-1)?.number === chosenSaved.number} onClick={() => void saved.move(chosenSaved, 1).then((key) => answered(key))}>
              {t("finder.moveRight")}
            </Button>
            <Button variant="ghost" onClick={() => remove(chosenSaved)}>
              {t("finder.deleteView")}
            </Button>
          </div>
        )
      ) : null}
      <p role="status" className={notice === null ? "sr-only" : "flex items-center gap-2 px-2 pb-2 text-caption text-text-secondary md:px-[22px]"}>
        {notice === null ? "" : t(notice.key, { name: notice.name ?? "" })}
        {notice?.undo ? (
          <button type="button" className="rounded-[4px] font-semibold text-accent-text underline underline-offset-[3px]" onClick={() => notice.undo && undo(notice.undo)}>
            {t("finder.undo")}
          </button>
        ) : null}
      </p>
    </div>
  );
}

/**
 * A one-line form for a view's name.
 *
 * @param props - the field's label, the button's word, the name to start from and what saving and canceling do
 * @returns the form
 */
function NameForm({
  label,
  submit,
  initial,
  onSubmit,
  onCancel,
}: {
  readonly label: string;
  readonly submit: string;
  readonly initial: string;
  readonly onSubmit: (name: string) => void;
  readonly onCancel: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const [name, setName] = useState(initial);
  const send = (event: FormEvent) => {
    event.preventDefault();
    if (name.trim() !== "") onSubmit(name.trim());
  };
  return (
    <form onSubmit={send} className="flex flex-wrap items-center gap-2 px-2 py-2 md:px-[22px]">
      <label className="flex min-w-0 items-center gap-2 text-ui">
        <span className="text-text-secondary">{label}</span>
        <input
          autoFocus
          value={name}
          maxLength={80}
          onChange={(event) => setName(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === "Escape") {
              event.stopPropagation();
              onCancel();
            }
          }}
          className="h-8 w-56 rounded-[8px] border border-field-edge bg-card/85 px-3 text-ui text-foreground placeholder:text-muted-foreground"
        />
      </label>
      <Button type="submit" disabled={name.trim() === ""}>
        {submit}
      </Button>
      <Button variant="ghost" type="button" onClick={onCancel}>
        {t("finder.cancel")}
      </Button>
    </form>
  );
}
