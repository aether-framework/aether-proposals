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
 * The editors of a template's states and the moves between them, read as a flow: each state with the states it can
 * move to, who makes each move and what the move checks. And the decision settings: which states are decisions, who
 * takes them, and whether a decision closes the discussion.
 *
 * @packageDocumentation
 */

import { ArrowDown, ArrowRight, ArrowUp, Check as CheckMark, Plus, RotateCcw, Trash2 } from "lucide-react";
import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { StateKind } from "@/api/types.ts";
import type { FullTemplate, TemplateTransition, TextPolicy, TransitionRole } from "@/api/settings-client.ts";
import { Link, pathOf } from "@/app/router.tsx";
import { FlowSummary } from "@/pages/project-settings/flow-summary.tsx";
import { Check, Labeled, SELECT } from "@/pages/project-settings/settings-ui.tsx";
import { TechnicalName } from "@/pages/project-settings/technical-name.tsx";
import {
  DECIDED_KINDS,
  NO_GUARDS,
  moved,
  withMove,
  withMoveChange,
  withNewState,
  withoutMove,
  withoutState,
  withStateKey,
  type TemplateDraft,
} from "@/pages/project-settings/template-model.ts";
import { Button } from "@/ui/button.tsx";
import { FIELD } from "@/ui/plain-page.tsx";

/** What the flow editors get. */
export interface FlowProps {
  /** The working copy. */
  readonly draft: TemplateDraft;
  /** The published definition. */
  readonly published: FullTemplate;
  /** Called with the changed copy. */
  readonly onDraft: (draft: TemplateDraft) => void;
}

const KINDS: readonly StateKind[] = ["draft", "review", "parked", "accepted", "delivered", "closed"];
const POLICIES: readonly TextPolicy[] = ["editable", "amendment", "frozen"];
const ROLES: readonly TransitionRole[] = ["owner", "author", "decider", "participant"];

/**
 * A row of toggle buttons, one per role.
 *
 * @param props - the label, the chosen roles and what to do on change
 * @returns the toggles
 */
function RoleToggles({ label, value, onChange }: { readonly label: string; readonly value: readonly TransitionRole[]; readonly onChange: (roles: TransitionRole[]) => void }): ReactElement {
  const { t } = useTranslation();
  return (
    <div role="group" aria-label={label} className="flex flex-wrap items-center gap-1.5">
      <span className="mr-1 text-caption text-text-secondary">{label}</span>
      {ROLES.map((role) => {
        const on = value.includes(role);
        return (
          <button
            key={role}
            type="button"
            aria-pressed={on}
            onClick={() => onChange(on ? value.filter((item) => item !== role) : [...value, role])}
            className={`inline-flex h-7 items-center gap-1 rounded-full border px-2.5 text-caption font-semibold transition-colors ${on ? "border-accent-text bg-glass-selected text-foreground" : "border-dashed border-border text-text-secondary hover:bg-glass-hover"}`}
          >
            {on ? <CheckMark className="size-3.5 text-accent-text" aria-hidden="true" /> : null}
            {t(`flow.role_${role}`)}
          </button>
        );
      })}
    </div>
  );
}

/**
 * One move of the flow: its target, who makes it, who may ask for it and what it checks. The least time under discussion
 * is offered only on a move out of a step where proposals are discussed, or where it is already set.
 *
 * @param props - the move, the target's name, whether it leaves a discussion step and what to do
 * @returns the move
 */
function Move({
  move,
  target,
  fromDiscussion,
  onChange,
  onRemove,
}: {
  readonly move: TemplateTransition;
  readonly target: string;
  readonly fromDiscussion: boolean;
  readonly onChange: (change: Partial<TemplateTransition>) => void;
  readonly onRemove: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const guards = move.guards ?? NO_GUARDS;
  const guard = (change: Partial<typeof guards>) => {
    const next = { ...guards, ...change };
    onChange({ guards: next.requiredFilled || next.decisionNote || next.noOpenObjections || next.minimumReviewDays > 0 ? next : null });
  };
  return (
    <li className="flex flex-col gap-2 rounded-[10px] border border-border bg-card/50 px-3 py-2.5">
      <div className="flex items-center gap-2">
        <ArrowRight className="size-4 flex-none text-text-secondary" aria-hidden="true" />
        <span className="min-w-0 flex-1 truncate text-ui font-semibold">{t("flow.to", { state: target })}</span>
        <Button variant="ghost" className="size-8 px-0!" aria-label={t("flow.removeMove", { state: target })} onClick={onRemove}>
          <Trash2 className="size-4" aria-hidden="true" />
        </Button>
      </div>
      <RoleToggles label={t("flow.who")} value={move.who} onChange={(who) => onChange({ who })} />
      <RoleToggles label={t("flow.ask")} value={move.ask} onChange={(ask) => onChange({ ask })} />
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1.5">
        <Check label={t("flow.requiredFilled")} checked={guards.requiredFilled} onChange={(requiredFilled) => guard({ requiredFilled })} />
        <Check label={t("flow.decisionNote")} checked={guards.decisionNote} onChange={(decisionNote) => guard({ decisionNote })} />
        <Check label={t("flow.noOpenObjections")} checked={guards.noOpenObjections} onChange={(noOpenObjections) => guard({ noOpenObjections })} />
        {fromDiscussion || guards.minimumReviewDays > 0 ? (
          <label className="inline-flex items-center gap-2 text-ui">
            {t("flow.minimumReviewDays")}
            <input
              type="number"
              min={0}
              max={365}
              className={`${FIELD} h-8 w-20`}
              value={guards.minimumReviewDays}
              onChange={(event) => guard({ minimumReviewDays: Math.max(0, Math.min(365, Number(event.target.value) || 0)) })}
            />
          </label>
        ) : null}
      </div>
    </li>
  );
}

/**
 * The states and moves editor.
 *
 * @param props - the working copy and the published definition
 * @returns the editor
 */
export function FlowEditor({ draft, published, onDraft }: FlowProps): ReactElement {
  const { t } = useTranslation();
  const [newState, setNewState] = useState("");
  const [newKind, setNewKind] = useState<StateKind>("review");
  const [targets, setTargets] = useState<Readonly<Record<string, string>>>({});
  const nameOf = (key: string) => draft.states.find((state) => state.item.key === key)?.item.name ?? key;
  const removed = published.states.filter((state) => !draft.states.some((part) => part.origin === state.key));
  const set = (index: number, change: Partial<TemplateDraft["states"][number]["item"]>) =>
    onDraft({ ...draft, states: draft.states.map((part, at) => (at === index ? { ...part, item: { ...part.item, ...change } } : part)) });

  return (
    <div className="flex flex-col gap-4">
      <div className="rounded-[10px] bg-card/50 px-3 py-2" aria-live="polite">
        <FlowSummary states={draft.states.map((part) => part.item)} />
      </div>
      <ol className="flex flex-col gap-4">
        {draft.states.map((part, index) => {
          const state = part.item;
          const moves = draft.transitions.filter((move) => move.from === state.key);
          const open = draft.states.filter((other) => other.item.key !== state.key && !moves.some((move) => move.to === other.item.key));
          const chosen = targets[state.key] ?? open[0]?.item.key ?? "";
          return (
            <li key={part.origin ?? `new-${String(index)}`} className="flex flex-col gap-3 rounded-[14px] border border-border bg-card/40 p-3 sm:p-4">
              <div className="flex items-start gap-2">
                <div className="grid min-w-0 flex-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
                  <Labeled label={t("flow.stateName")}>
                    {(id) => <input id={id} className={FIELD} value={state.name} onChange={(event) => set(index, { name: event.target.value })} />}
                  </Labeled>
                  <Labeled label={t("flow.kind")}>
                    {(id) => (
                      <select id={id} className={SELECT} value={state.kind} onChange={(event) => set(index, { kind: event.target.value as StateKind })}>
                        {KINDS.map((kind) => (
                          <option key={kind} value={kind}>
                            {t(`flow.kind_${kind}`)}
                          </option>
                        ))}
                      </select>
                    )}
                  </Labeled>
                  <Labeled label={t("flow.text")}>
                    {(id) => (
                      <select id={id} className={SELECT} value={state.text} onChange={(event) => set(index, { text: event.target.value as TextPolicy })}>
                        {POLICIES.map((policy) => (
                          <option key={policy} value={policy}>
                            {t(`flow.text_${policy}`)}
                          </option>
                        ))}
                      </select>
                    )}
                  </Labeled>
                  <TechnicalName origin={part.origin} value={state.key} renamedHint={t("flow.renamedFrom", { from: part.origin ?? "" })} onChange={(key) => onDraft(withStateKey(draft, index, key))} />
                </div>
                <div className="flex flex-none items-center gap-0.5">
                  <Button variant="ghost" className="size-9 px-0!" disabled={index === 0} aria-label={t("template.moveUp", { name: state.name })} onClick={() => onDraft({ ...draft, states: moved(draft.states, index, -1) })}>
                    <ArrowUp className="size-4" aria-hidden="true" />
                  </Button>
                  <Button variant="ghost" className="size-9 px-0!" disabled={index === draft.states.length - 1} aria-label={t("template.moveDown", { name: state.name })} onClick={() => onDraft({ ...draft, states: moved(draft.states, index, 1) })}>
                    <ArrowDown className="size-4" aria-hidden="true" />
                  </Button>
                  <Button variant="ghost" className="size-9 px-0!" aria-label={t("template.remove", { name: state.name })} onClick={() => onDraft(withoutState(draft, index))}>
                    <Trash2 className="size-4" aria-hidden="true" />
                  </Button>
                </div>
              </div>
              {moves.length === 0 ? (
                <p className="text-ui text-text-secondary">{DECIDED_KINDS.has(state.kind) ? t("flow.endState") : t("flow.noMoves")}</p>
              ) : (
                <ul className="flex flex-col gap-2" aria-label={t("flow.movesFrom", { state: state.name })}>
                  {moves.map((move) => (
                    <Move
                      key={move.to}
                      move={move}
                      target={nameOf(move.to)}
                      fromDiscussion={state.kind === "review"}
                      onChange={(change) => onDraft(withMoveChange(draft, move.from, move.to, change))}
                      onRemove={() => onDraft(withoutMove(draft, move.from, move.to))}
                    />
                  ))}
                </ul>
              )}
              {open.length === 0 ? null : (
                <div className="flex flex-wrap items-center gap-2">
                  <select
                    aria-label={t("flow.addMoveFrom", { state: state.name })}
                    className={`${SELECT} h-9 w-auto`}
                    value={chosen}
                    onChange={(event) => setTargets({ ...targets, [state.key]: event.target.value })}
                  >
                    {open.map((other) => (
                      <option key={other.item.key} value={other.item.key}>
                        {other.item.name}
                      </option>
                    ))}
                  </select>
                  <Button variant="secondary" onClick={() => onDraft(withMove(draft, state.key, chosen))} disabled={chosen === ""}>
                    <Plus className="size-4" aria-hidden="true" />
                    {t("flow.addMove")}
                  </Button>
                </div>
              )}
            </li>
          );
        })}
      </ol>
      {removed.length === 0 ? null : (
        <div className="flex flex-col gap-2 rounded-[12px] border border-dashed border-border px-3 py-3">
          <p className="text-ui text-text-secondary">{t("flow.removedLead")}</p>
          <ul className="flex flex-col gap-1">
            {removed.map((state) => (
              <li key={state.key} className="flex items-center gap-3">
                <span className="min-w-0 flex-1 truncate text-ui">{state.name}</span>
                <Button variant="ghost" onClick={() => onDraft({ ...draft, states: [...draft.states, { origin: state.key, item: state }], transitions: [...draft.transitions, ...published.transitions.filter((move) => (move.from === state.key || move.to === state.key) && draft.states.some((part) => part.item.key === (move.from === state.key ? move.to : move.from)))] })}>
                  <RotateCcw className="size-4" aria-hidden="true" />
                  {t("template.restore")}
                </Button>
              </li>
            ))}
          </ul>
        </div>
      )}
      <form
        className="flex flex-wrap gap-2"
        onSubmit={(event) => {
          event.preventDefault();
          if (newState.trim() === "") return;
          onDraft(withNewState(draft, newState.trim(), newKind));
          setNewState("");
        }}
      >
        <input aria-label={t("flow.newState")} placeholder={t("flow.newState")} className={`${FIELD} min-w-0 flex-1`} value={newState} onChange={(event) => setNewState(event.target.value)} />
        <select aria-label={t("flow.kind")} className={`${SELECT} w-auto`} value={newKind} onChange={(event) => setNewKind(event.target.value as StateKind)}>
          {KINDS.map((kind) => (
            <option key={kind} value={kind}>
              {t(`flow.kind_${kind}`)}
            </option>
          ))}
        </select>
        <Button type="submit" variant="secondary" className="h-10" disabled={newState.trim() === ""}>
          <Plus className="size-4" aria-hidden="true" />
          {t("flow.addState")}
        </Button>
      </form>
    </div>
  );
}

/**
 * The decision settings: the decided states with who takes each decision, whether a decision closes the discussion,
 * and where the numbering is set.
 *
 * @param props - the working copy, the project and its numbering example
 * @returns the editor
 */
export function DecisionsEditor({ draft, onDraft, project, numbering }: FlowProps & { readonly project: string; readonly numbering: string }): ReactElement {
  const { t } = useTranslation();
  const decided = draft.states.filter((state) => DECIDED_KINDS.has(state.item.kind));
  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-3">
        <h3 className="text-ui font-semibold">{t("decisions.statesTitle")}</h3>
        {decided.length === 0 ? (
          <p className="text-ui text-text-secondary">{t("decisions.none")}</p>
        ) : (
          <ul className="flex flex-col gap-2">
            {decided.map((part) => {
              const into = draft.transitions.filter((move) => move.to === part.item.key);
              const roles = [...new Set(into.flatMap((move) => move.who))];
              return (
                <li key={part.item.key} className="flex flex-col gap-2 rounded-[10px] border border-border bg-card/50 px-3 py-2.5">
                  <p className="text-ui">
                    <span className="font-semibold">{part.item.name}</span>{" "}
                    <span className="text-text-secondary">
                      {t(`flow.kind_${part.item.kind}`)} · {into.length === 0 ? t("decisions.unreachable") : t("decisions.reachedFrom", { states: into.map((move) => draft.states.find((state) => state.item.key === move.from)?.item.name ?? move.from).join(", ") })}
                    </span>
                  </p>
                  {into.length === 0 ? null : (
                    <RoleToggles
                      label={t("decisions.who")}
                      value={roles}
                      onChange={(who) => {
                        let next = draft;
                        for (const move of into) next = withMoveChange(next, move.from, move.to, { who });
                        onDraft(next);
                      }}
                    />
                  )}
                </li>
              );
            })}
          </ul>
        )}
        <p className="text-caption text-text-secondary">
          {t("decisions.decidersNote")}{" "}
          <Link to={pathOf({ page: "settings", project, section: "deciders" })} className="font-semibold text-accent-text underline underline-offset-[3px]">
            {t("projectSettings.section_deciders")}
          </Link>
        </p>
      </div>
      <fieldset className="flex flex-col gap-2">
        <legend className="mb-1.5 text-ui font-semibold">{t("decisions.discussionTitle")}</legend>
        {(["open", "closed"] as const).map((value) => (
          <label key={value} className={`flex cursor-pointer items-start gap-3 rounded-[10px] border px-3 py-2.5 ${draft.afterDecision === value ? "border-accent-text/60 bg-glass-selected" : "border-border hover:bg-glass-hover"}`}>
            <input type="radio" name="after-decision" className="mt-1 size-4 accent-[var(--accent-text)]" checked={draft.afterDecision === value} onChange={() => onDraft({ ...draft, afterDecision: value })} />
            <span className="flex flex-col gap-0.5">
              <span className="text-ui font-semibold">{t(`decisions.after_${value}`)}</span>
              <span className="text-caption text-text-secondary">{t(`decisions.afterHint_${value}`)}</span>
            </span>
          </label>
        ))}
      </fieldset>
      <div className="flex flex-col gap-1">
        <h3 className="text-ui font-semibold">{t("decisions.numberingTitle")}</h3>
        <p className="text-ui text-text-secondary">
          {t("decisions.numbering", { number: numbering })}{" "}
          <Link to={pathOf({ page: "settings", project, section: "general" })} className="font-semibold text-accent-text underline underline-offset-[3px]">
            {t("projectSettings.section_general")}
          </Link>
        </p>
      </div>
    </div>
  );
}
