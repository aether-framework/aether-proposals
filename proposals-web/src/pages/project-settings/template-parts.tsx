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
 * The editors of a template's text sections, header fields and groups: one row per part, with its order, its key and
 * its help. A changed key is shown as a rename and a removed part as a retirement that can be undone until publishing.
 *
 * @packageDocumentation
 */

import { ArrowDown, ArrowUp, Plus, RotateCcw, Trash2 } from "lucide-react";
import { useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import type { FieldType, FullTemplate, TemplateField, TemplateGroup, TemplateSection } from "@/api/settings-client.ts";
import { AREA, Labeled, SELECT } from "@/pages/project-settings/settings-ui.tsx";
import { TechnicalName } from "@/pages/project-settings/technical-name.tsx";
import { keyFor, moved, type TemplateDraft, type Tracked } from "@/pages/project-settings/template-model.ts";
import { Button } from "@/ui/button.tsx";
import { FIELD } from "@/ui/plain-page.tsx";

/** What the part editors get. */
export interface PartsProps {
  /** The working copy. */
  readonly draft: TemplateDraft;
  /** The published definition. */
  readonly published: FullTemplate;
  /** Called with the changed copy. */
  readonly onDraft: (draft: TemplateDraft) => void;
}

const FIELD_TYPES: readonly FieldType[] = ["text", "choice", "person", "date", "version", "proposal"];

/**
 * The buttons that move a part up or down or remove it.
 *
 * @param props - the position, the count, the part's name and what to do
 * @returns the buttons
 */
function RowTools({ index, count, name, onMove, onRemove }: { readonly index: number; readonly count: number; readonly name: string; readonly onMove: (delta: -1 | 1) => void; readonly onRemove: () => void }): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="flex flex-none items-center gap-0.5">
      <Button variant="ghost" className="size-9 px-0!" disabled={index === 0} aria-label={t("template.moveUp", { name })} onClick={() => onMove(-1)}>
        <ArrowUp className="size-4" aria-hidden="true" />
      </Button>
      <Button variant="ghost" className="size-9 px-0!" disabled={index === count - 1} aria-label={t("template.moveDown", { name })} onClick={() => onMove(1)}>
        <ArrowDown className="size-4" aria-hidden="true" />
      </Button>
      <Button variant="ghost" className="size-9 px-0!" aria-label={t("template.remove", { name })} onClick={onRemove}>
        <Trash2 className="size-4" aria-hidden="true" />
      </Button>
    </div>
  );
}

/**
 * The technical name of a part, folded away, with the rename it means.
 *
 * @param props - the part's origin, its key and what to do on change
 * @returns the disclosure
 */
function KeyInput({ origin, value, onChange }: { readonly origin: string | null; readonly value: string; readonly onChange: (key: string) => void }): ReactElement {
  const { t } = useTranslation();
  return <TechnicalName origin={origin} value={value} renamedHint={t("template.renamedFrom", { from: origin ?? "" })} onChange={onChange} />;
}

/**
 * A select of the state from which a part must be filled.
 *
 * @param props - the working copy, the value and what to do on change
 * @returns the select
 */
function RequiredFrom({ draft, value, onChange }: { readonly draft: TemplateDraft; readonly value: string | null; readonly onChange: (state: string | null) => void }): ReactElement {
  const { t } = useTranslation();
  return (
    <Labeled label={t("template.requiredFrom")}>
      {(id) => (
        <select id={id} className={SELECT} value={value ?? ""} onChange={(event) => onChange(event.target.value === "" ? null : event.target.value)}>
          <option value="">{t("template.optional")}</option>
          {draft.states.map((state) => (
            <option key={state.item.key} value={state.item.key}>
              {t("template.requiredIn", { state: state.item.name })}
            </option>
          ))}
        </select>
      )}
    </Labeled>
  );
}

/**
 * The parts removed since the published version, each with an undo.
 *
 * @param props - the removed parts' names and keys, and the restore action
 * @returns the list, or null if nothing was removed
 */
function Removed({ items, onRestore }: { readonly items: readonly { readonly key: string; readonly name: string }[]; readonly onRestore: (key: string) => void }): ReactElement | null {
  const { t } = useTranslation();
  if (items.length === 0) return null;
  return (
    <div className="flex flex-col gap-2 rounded-[12px] border border-dashed border-border px-3 py-3">
      <p className="text-ui text-text-secondary">{t("template.retiredLead")}</p>
      <ul className="flex flex-col gap-1">
        {items.map((item) => (
          <li key={item.key} className="flex items-center gap-3">
            <span className="min-w-0 flex-1 truncate text-ui">
              {item.name} <span className="font-mono text-caption text-text-secondary">{item.key}</span>
            </span>
            <Button variant="ghost" onClick={() => onRestore(item.key)}>
              <RotateCcw className="size-4" aria-hidden="true" />
              {t("template.restore")}
            </Button>
          </li>
        ))}
      </ul>
    </div>
  );
}

/**
 * A form line that adds a part by its name.
 *
 * @param props - the label and what to do with the name
 * @returns the form
 */
function AddLine({ label, onAdd }: { readonly label: string; readonly onAdd: (name: string) => void }): ReactElement {
  const [name, setName] = useState("");
  return (
    <form
      className="flex gap-2"
      onSubmit={(event) => {
        event.preventDefault();
        if (name.trim() === "") return;
        onAdd(name.trim());
        setName("");
      }}
    >
      <input aria-label={label} placeholder={label} className={FIELD} value={name} onChange={(event) => setName(event.target.value)} />
      <Button type="submit" variant="secondary" className="h-10" disabled={name.trim() === ""}>
        <Plus className="size-4" aria-hidden="true" />
        <span className="max-sm:sr-only">{label}</span>
      </Button>
    </form>
  );
}

const replaceAt = <Item,>(items: readonly Tracked<Item>[], index: number, change: Partial<Item>): Tracked<Item>[] =>
  items.map((part, at) => (at === index ? { ...part, item: { ...part.item, ...change } } : part));

const removedOf = <Item extends { readonly key: string }>(parts: readonly Tracked<Item>[], published: readonly Item[], name: (item: Item) => string) =>
  published.filter((item) => !parts.some((part) => part.origin === item.key)).map((item) => ({ key: item.key, name: name(item) }));

/**
 * One card of the part list.
 *
 * @param props - the content
 * @returns the card
 */
function Card({ children }: { readonly children: ReactNode }): ReactElement {
  return <li className="flex flex-col gap-3 rounded-[12px] border border-border bg-card/40 p-3">{children}</li>;
}

/**
 * The text sections editor.
 *
 * @param props - the working copy and the published definition
 * @returns the editor
 */
export function SectionsEditor({ draft, published, onDraft }: PartsProps): ReactElement {
  const { t } = useTranslation();
  const set = (sections: readonly Tracked<TemplateSection>[]) => onDraft({ ...draft, sections });
  return (
    <div className="flex flex-col gap-4">
      <ol className="flex flex-col gap-3">
        {draft.sections.map((part, index) => (
          <Card key={part.origin ?? `new-${String(index)}`}>
            <div className="flex items-start gap-2">
              <div className="grid min-w-0 flex-1 gap-3 sm:grid-cols-2">
                <Labeled label={t("template.sectionTitle")}>
                  {(id) => <input id={id} className={FIELD} value={part.item.title} onChange={(event) => set(replaceAt(draft.sections, index, { title: event.target.value }))} />}
                </Labeled>
                <KeyInput origin={part.origin} value={part.item.key} onChange={(key) => set(replaceAt(draft.sections, index, { key }))} />
              </div>
              <RowTools index={index} count={draft.sections.length} name={part.item.title} onMove={(delta) => set(moved(draft.sections, index, delta))} onRemove={() => set(draft.sections.filter((_, at) => at !== index))} />
            </div>
            <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_14rem]">
              <Labeled label={t("template.help")}>
                {(id) => <textarea id={id} className={AREA} value={part.item.help ?? ""} onChange={(event) => set(replaceAt(draft.sections, index, { help: event.target.value === "" ? null : event.target.value }))} />}
              </Labeled>
              <RequiredFrom draft={draft} value={part.item.requiredFrom} onChange={(requiredFrom) => set(replaceAt(draft.sections, index, { requiredFrom }))} />
            </div>
          </Card>
        ))}
      </ol>
      <Removed
        items={removedOf(draft.sections, published.sections, (item) => item.title)}
        onRestore={(key) => {
          const item = published.sections.find((section) => section.key === key);
          if (item !== undefined) set([...draft.sections, { origin: key, item }]);
        }}
      />
      <AddLine
        label={t("template.addSection")}
        onAdd={(title) => set([...draft.sections, { origin: null, item: { key: keyFor(title, draft.sections.map((part) => part.item.key)), title, help: null, requiredFrom: null } }])}
      />
    </div>
  );
}

/**
 * The header fields editor.
 *
 * @param props - the working copy and the published definition
 * @returns the editor
 */
export function FieldsEditor({ draft, published, onDraft }: PartsProps): ReactElement {
  const { t } = useTranslation();
  const set = (fields: readonly Tracked<TemplateField>[]) => onDraft({ ...draft, fields });
  return (
    <div className="flex flex-col gap-4">
      <ol className="flex flex-col gap-3">
        {draft.fields.map((part, index) => (
          <Card key={part.origin ?? `new-${String(index)}`}>
            <div className="flex items-start gap-2">
              <div className="grid min-w-0 flex-1 gap-3 sm:grid-cols-2">
                <Labeled label={t("template.fieldName")}>
                  {(id) => <input id={id} className={FIELD} value={part.item.name} onChange={(event) => set(replaceAt(draft.fields, index, { name: event.target.value }))} />}
                </Labeled>
                <Labeled label={t("template.fieldType")}>
                  {(id) => (
                    <select id={id} className={SELECT} value={part.item.type} onChange={(event) => set(replaceAt(draft.fields, index, { type: event.target.value as FieldType }))}>
                      {FIELD_TYPES.map((type) => (
                        <option key={type} value={type}>
                          {t(`template.type_${type}`)}
                        </option>
                      ))}
                    </select>
                  )}
                </Labeled>
                <KeyInput origin={part.origin} value={part.item.key} onChange={(key) => set(replaceAt(draft.fields, index, { key }))} />
              </div>
              <RowTools index={index} count={draft.fields.length} name={part.item.name} onMove={(delta) => set(moved(draft.fields, index, delta))} onRemove={() => set(draft.fields.filter((_, at) => at !== index))} />
            </div>
            {part.item.type === "choice" ? (
              <Labeled label={t("template.choices")} hint={t("template.choicesHint")}>
                {(id, hint) => (
                  <input
                    id={id}
                    aria-describedby={hint}
                    className={FIELD}
                    value={part.item.choices.join(", ")}
                    onChange={(event) => set(replaceAt(draft.fields, index, { choices: event.target.value.split(",").map((choice) => choice.trim()).filter((choice, at, all) => choice !== "" || at === all.length - 1) }))}
                  />
                )}
              </Labeled>
            ) : null}
            <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_14rem]">
              <Labeled label={t("template.help")}>
                {(id) => <input id={id} className={FIELD} value={part.item.help ?? ""} onChange={(event) => set(replaceAt(draft.fields, index, { help: event.target.value === "" ? null : event.target.value }))} />}
              </Labeled>
              <RequiredFrom draft={draft} value={part.item.requiredFrom} onChange={(requiredFrom) => set(replaceAt(draft.fields, index, { requiredFrom }))} />
            </div>
          </Card>
        ))}
      </ol>
      <Removed
        items={removedOf(draft.fields, published.fields, (item) => item.name)}
        onRestore={(key) => {
          const item = published.fields.find((field) => field.key === key);
          if (item !== undefined) set([...draft.fields, { origin: key, item }]);
        }}
      />
      <AddLine
        label={t("template.addField")}
        onAdd={(name) => set([...draft.fields, { origin: null, item: { key: keyFor(name, draft.fields.map((part) => part.item.key)), name, type: "text", choices: [], requiredFrom: null, help: null } }])}
      />
    </div>
  );
}

/**
 * The groups editor.
 *
 * @param props - the working copy and the published definition
 * @returns the editor
 */
export function GroupsEditor({ draft, published, onDraft }: PartsProps): ReactElement {
  const { t } = useTranslation();
  const set = (groups: readonly Tracked<TemplateGroup>[]) => onDraft({ ...draft, groups });
  return (
    <div className="flex flex-col gap-4">
      {draft.groups.length === 0 ? <p className="text-ui text-text-secondary">{t("template.noGroups")}</p> : null}
      <ol className="flex flex-col gap-3">
        {draft.groups.map((part, index) => (
          <Card key={part.origin ?? `new-${String(index)}`}>
            <div className="flex items-start gap-2">
              <div className="grid min-w-0 flex-1 gap-3 sm:grid-cols-2">
                <Labeled label={t("template.groupName")}>
                  {(id) => <input id={id} className={FIELD} value={part.item.name} onChange={(event) => set(replaceAt(draft.groups, index, { name: event.target.value }))} />}
                </Labeled>
                <KeyInput origin={part.origin} value={part.item.key} onChange={(key) => set(replaceAt(draft.groups, index, { key }))} />
              </div>
              <RowTools index={index} count={draft.groups.length} name={part.item.name} onMove={(delta) => set(moved(draft.groups, index, delta))} onRemove={() => set(draft.groups.filter((_, at) => at !== index))} />
            </div>
            <Labeled label={t("template.groupDescription")}>
              {(id) => <input id={id} className={FIELD} value={part.item.description ?? ""} onChange={(event) => set(replaceAt(draft.groups, index, { description: event.target.value === "" ? null : event.target.value }))} />}
            </Labeled>
          </Card>
        ))}
      </ol>
      <Removed
        items={removedOf(draft.groups, published.groups, (item) => item.name)}
        onRestore={(key) => {
          const item = published.groups.find((group) => group.key === key);
          if (item !== undefined) set([...draft.groups, { origin: key, item }]);
        }}
      />
      <AddLine
        label={t("template.addGroup")}
        onAdd={(name) => set([...draft.groups, { origin: null, item: { key: keyFor(name, draft.groups.map((part) => part.item.key)), name, description: null } }])}
      />
    </div>
  );
}
