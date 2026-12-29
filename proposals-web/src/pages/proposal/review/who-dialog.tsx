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
 * The dialog that lists who holds one stance on the newest version.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { Avatar } from "@/pages/proposal/people.tsx";
import { useReview } from "@/pages/proposal/review/review-context.ts";
import { Modal } from "@/pages/proposal/review/modal.tsx";
import type { Stance } from "@/pages/proposal/review/review-model.ts";
import { Button } from "@/ui/button.tsx";

/**
 * The list of who holds a stance.
 *
 * @param props - the stance, and what closing does
 * @returns the dialog, or nothing outside a page that offers reviewing
 */
export function WhoDialog({ stance, onClose }: { readonly stance: Stance; readonly onClose: () => void }): ReactElement | null {
  const { t } = useTranslation();
  const context = useReview();
  if (context === null) return null;
  const { review, data } = context;
  const people = review.positions.filter((position) => position.stance === stance);

  return (
    <Modal
      title={t(`review.whoTitle_${stance}`, { version: review.revision })}
      description={null}
      onClose={onClose}
      actions={
        <Button variant="secondary" onClick={onClose}>
          {t("review.close")}
        </Button>
      }
    >
      {people.length === 0 ? (
        <p className="text-ui text-muted-foreground">{t("review.whoNone")}</p>
      ) : (
        <ul className="flex flex-col gap-2">
          {people.map((position) => (
            <li key={position.person.id} className="flex items-center gap-2.5">
              <Avatar person={position.person} size="sm" />
              <span className="text-ui font-semibold">
                {position.person.name}
                {position.person.id === data.viewer?.id ? (
                  <span className="font-normal text-muted-foreground"> · {t("review.whoYou")}</span>
                ) : null}
              </span>
              {position.carried ? (
                <span className="ml-auto text-caption text-muted-foreground">
                  {t("review.setOn", { version: position.revision })}
                </span>
              ) : null}
            </li>
          ))}
        </ul>
      )}
    </Modal>
  );
}
