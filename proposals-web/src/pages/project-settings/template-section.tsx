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
 * The template's settings: one part of the template at a time, and below it the publishing step. Publishing first asks
 * the server what the new version would do to the existing proposals and shows that in plain sentences; only then can
 * the owner publish.
 *
 * @packageDocumentation
 */

import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { problemLines } from "@/api/problem-text.ts";
import type { FullTemplateVersion, SettingsClient, TemplateImpact, TransitionRole } from "@/api/settings-client.ts";
import type { SettingsSection } from "@/app/router.tsx";
import { Check, Problems, Saved, SectionFrame } from "@/pages/project-settings/settings-ui.tsx";
import type { TemplateWork } from "@/pages/project-settings/settings-page.tsx";
import { DecisionsEditor, FlowEditor } from "@/pages/project-settings/state-flow.tsx";
import { changesOf, definitionOf, draftOf, flowChangesOf, isChanged, type FlowChange, type TemplateDraft } from "@/pages/project-settings/template-model.ts";
import { FieldsEditor, GroupsEditor, SectionsEditor } from "@/pages/project-settings/template-parts.tsx";
import { Button } from "@/ui/button.tsx";

/** The props of {@link TemplateSection}. */
export interface TemplateSectionProps {
  /** The project management client. */
  readonly client: SettingsClient;
  /** The project key. */
  readonly project: string;
  /** The part of the template to show. */
  readonly part: Exclude<SettingsSection, "general" | "members" | "deciders" | "exchange">;
  /** The template being edited. */
  readonly work: TemplateWork;
  /** How a proposal number looks, for the decision settings. */
  readonly numbering: string;
  /** A failure to reload the template, or null. */
  readonly error: unknown;
  /** Called with the changed working copy. */
  readonly onDraft: (draft: TemplateDraft) => void;
  /** Called with the version after publishing. */
  readonly onPublished: (version: FullTemplateVersion) => void;
  /** Reloads the published template, dropping the edits. */
  readonly onReload: () => void;
}

/**
 * The template section.
 *
 * @param props - the client, the part and the template being edited
 * @returns the section
 */
export function TemplateSection({ client, project, part, work, numbering, error, onDraft, onPublished, onReload }: TemplateSectionProps): ReactElement {
  const { t } = useTranslation();
  const [impact, setImpact] = useState<TemplateImpact | null>(null);
  const [retiredValues, setRetiredValues] = useState<readonly string[]>([]);
  const [failure, setFailure] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const [saved, setSaved] = useState<string | null>(null);
  const published = work.published.definition;
  const changed = isChanged(work.draft, published);

  const edit = (draft: TemplateDraft) => {
    setImpact(null);
    setSaved(null);
    onDraft(draft);
  };
  const measure = (values: readonly string[]) => {
    setBusy(true);
    setFailure(null);
    client.impact(project, work.published.version, definitionOf(work.draft), changesOf(work.draft, published, values)).then(
      (found) => {
        setBusy(false);
        setImpact(found);
      },
      (problem: unknown) => {
        setBusy(false);
        setFailure(problem);
      },
    );
  };
  const publish = () => {
    setBusy(true);
    setFailure(null);
    client.publish(project, work.published.version, definitionOf(work.draft), changesOf(work.draft, published, retiredValues)).then(
      (version) => {
        setBusy(false);
        setImpact(null);
        setRetiredValues([]);
        setSaved(t("template.published", { version: version.version }));
        onPublished(version);
      },
      (problem: unknown) => {
        setBusy(false);
        setFailure(problem);
      },
    );
  };

  const props = { draft: work.draft, published, onDraft: edit };
  const editor = () => {
    switch (part) {
      case "sections":
        return <SectionsEditor {...props} />;
      case "fields":
        return <FieldsEditor {...props} />;
      case "flow":
        return <FlowEditor {...props} />;
      case "decisions":
        return <DecisionsEditor {...props} project={project} numbering={numbering} />;
      case "groups":
        return <GroupsEditor {...props} />;
    }
  };

  return (
    <SectionFrame title={t(`projectSettings.section_${part}`)} lead={t(`template.lead_${part}`)}>
      <Problems error={error} />
      {editor()}
      <div className="sticky bottom-3 z-10 flex flex-col gap-3 rounded-[14px] border border-border bg-glass-solid/95 p-3 shadow-[0_8px_24px_rgb(0_0_0/0.12)] backdrop-blur sm:p-4">
        {impact === null ? (
          <div className="flex flex-wrap items-center gap-3">
            <p className="min-w-0 flex-1 text-ui text-text-secondary">
              {changed ? t("template.unpublished", { version: work.published.version }) : t("template.current", { version: work.published.version })}
            </p>
            {changed ? (
              <Button variant="ghost" onClick={() => edit(draftOf(published))} disabled={busy}>
                {t("template.discard")}
              </Button>
            ) : null}
            <Button variant="primary" disabled={!changed || busy} onClick={() => measure(retiredValues)}>
              {busy ? t("template.checking") : t("template.review")}
            </Button>
          </div>
        ) : (
          <ImpactPanel
            impact={impact}
            work={work}
            retiredValues={retiredValues}
            busy={busy}
            onRetiredValues={(values) => {
              setRetiredValues(values);
              measure(values);
            }}
            onPublish={publish}
            onBack={() => setImpact(null)}
            onReload={onReload}
          />
        )}
        <Problems error={failure} />
      </div>
      <Saved text={saved} />
    </SectionFrame>
  );
}

/**
 * What publishing would do, in sentences, with the step that publishes.
 *
 * @param props - the impact, the edits and the actions
 * @returns the panel
 */
export function ImpactPanel({
  impact,
  work,
  retiredValues,
  busy,
  onRetiredValues,
  onPublish,
  onBack,
  onReload,
}: {
  readonly impact: TemplateImpact;
  readonly work: TemplateWork;
  readonly retiredValues: readonly string[];
  readonly busy: boolean;
  readonly onRetiredValues: (values: readonly string[]) => void;
  readonly onPublish: () => void;
  readonly onBack: () => void;
  readonly onReload: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const published = work.published.definition;
  const flow = flowChangesOf(work.draft, published);
  const roles = (who: readonly TransitionRole[]) =>
    who.length === 0 ? t("impact.flowNobody") : new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(who.map((role) => t(`flow.role_${role}`)));
  const flowLine = (change: FlowChange) => {
    switch (change.kind) {
      case "step-added":
        return t("impact.flowStepAdded", { step: change.step });
      case "step-removed":
        return t("impact.flowStepRemoved", { step: change.step });
      case "step-renamed":
        return t("impact.flowStepRenamed", { from: change.from, to: change.to });
      case "move-added":
        return t("impact.flowMoveAdded", { from: change.from, to: change.to, who: roles(change.who) });
      case "move-removed":
        return t("impact.flowMoveRemoved", { from: change.from, to: change.to });
      case "who-changed":
        return t("impact.flowWhoChanged", { from: change.from, to: change.to, who: roles(change.who) });
      case "ask-changed":
        return t("impact.flowAskChanged", { from: change.from, to: change.to, who: roles(change.ask) });
      case "checks-changed":
        return t("impact.flowChecksChanged", { from: change.from, to: change.to });
    }
  };
  const stateName = (key: string | null) =>
    key === null ? "" : (work.draft.states.find((state) => state.item.key === key)?.item.name ?? published.states.find((state) => state.key === key)?.name ?? key);
  const retiredName = (kind: string, key: string) => {
    if (kind === "retire-section") return t("impact.retireSection", { name: published.sections.find((item) => item.key === key)?.title ?? key });
    if (kind === "retire-field") return t("impact.retireField", { name: published.fields.find((item) => item.key === key)?.name ?? key });
    if (kind === "retire-group") return t("impact.retireGroup", { name: published.groups.find((item) => item.key === key)?.name ?? key });
    return t("impact.retireValues", { name: published.fields.find((item) => item.key === key)?.name ?? key });
  };
  return (
    <div className="flex flex-col gap-3" aria-live="polite">
      <h3 className="text-ui font-semibold">{t("impact.title", { next: impact.nextVersion, current: impact.currentVersion })}</h3>
      {impact.stale ? (
        <div className="flex flex-col items-start gap-2">
          <p className="text-ui">{t("impact.stale")}</p>
          <Button variant="secondary" onClick={onReload}>
            {t("impact.reload")}
          </Button>
        </div>
      ) : null}
      <ul className="flex list-disc flex-col gap-1.5 pl-5 text-ui">
        <li>{t("impact.proposals", { count: impact.proposals })}</li>
        {impact.stateMoves.map((move) => {
          const from = published.states.find((state) => state.key === move.from)?.name ?? move.from;
          const to = stateName(move.to);
          return (
            <li key={move.from}>
              {from === to ? t("impact.stateRenamed", { count: move.proposals, state: from, key: move.to ?? "" }) : t("impact.stateMove", { count: move.proposals, from, to })}
            </li>
          );
        })}
        {impact.retirements.map((change) => (
          <li key={`${change.kind}:${change.from}`}>{retiredName(change.kind, change.from)}</li>
        ))}
        {flow.map((change, index) => (
          <li key={`flow-${String(index)}`}>{flowLine(change)}</li>
        ))}
        {(impact.reviewChanges ?? []).map((change) => {
          const list = (items: readonly string[]) => new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(items);
          const held = (change.held ?? []).map((proposal) => {
            const what = [
              ...(proposal.openObjections > 0 ? [t("impact.heldObjections", { count: proposal.openObjections })] : []),
              ...(proposal.missing.length > 0 ? [t("impact.heldMissing", { count: proposal.missing.length, parts: list(proposal.missing) })] : []),
            ];
            return t("impact.stillHeld", { proposal: proposal.proposal, what: list(what) });
          });
          return (
            <li key={`review-${change.from}-${change.to}`}>
              {t("impact.reviewDays", { from: stateName(change.from), to: stateName(change.to), before: change.before, after: change.after })}
              {change.readyNow.length === 0 ? null : ` ${t("impact.readyNow", { count: change.readyNow.length, proposals: list(change.readyNow) })}`}
              {held.map((line) => ` ${line}`).join("")}
            </li>
          );
        })}
        {impact.stateMoves.length === 0 && impact.retirements.length === 0 && impact.blockedStates.length === 0 && impact.invalidatedProposals.length === 0 ? <li>{t("impact.nothingMoves")}</li> : null}
      </ul>
      {impact.blockedStates.length === 0 ? null : (
        <ul className="flex flex-col gap-1 text-ui text-state-objection-text">
          {impact.blockedStates.map((state) => (
            <li key={state.from}>{t("impact.blocked", { count: state.proposals, state: stateName(state.from) })}</li>
          ))}
        </ul>
      )}
      {impact.invalidatedFields.length === 0 ? null : (
        <div className="flex flex-col gap-2">
          <p className="text-ui">
            {t("impact.invalidated", {
              fields: impact.invalidatedFields.map((key) => published.fields.find((field) => field.key === key)?.name ?? key).join(", "),
              proposals: impact.invalidatedProposals.join(", "),
            })}
          </p>
          <Check
            label={t("impact.retireInvalid")}
            checked={impact.invalidatedFields.every((key) => retiredValues.includes(key))}
            disabled={busy}
            onChange={(on) => onRetiredValues(on ? [...new Set([...retiredValues, ...impact.invalidatedFields])] : retiredValues.filter((key) => !impact.invalidatedFields.includes(key)))}
          />
        </div>
      )}
      {impact.problems.length === 0 ? null : (
        <div className="flex flex-col gap-1">
          <p className="text-ui font-semibold text-state-objection-text">{t("impact.problems")}</p>
          <ul className="list-disc pl-5 text-ui text-text-secondary">
            {problemLines(impact.problems, impact.rules, t).map((problem) => (
              <li key={problem}>{problem}</li>
            ))}
          </ul>
        </div>
      )}
      <p className="text-caption text-text-secondary">{t("impact.safety")}</p>
      <div className="flex flex-wrap items-center justify-end gap-2">
        <Button variant="ghost" onClick={onBack} disabled={busy}>
          {t("impact.back")}
        </Button>
        <Button variant="primary" onClick={onPublish} disabled={!impact.publishable || busy}>
          {t("impact.publish", { version: impact.nextVersion })}
        </Button>
      </div>
    </div>
  );
}
