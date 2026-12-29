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
 * How one version of a template follows another, and how stored proposal texts follow along.
 *
 * <p>A new template version lists its {@link de.splatgames.aether.proposals.server.template.change.TemplateChange
 * changes}: which sections, fields, groups and states were renamed, and which sections, fields and groups were
 * retired. {@link de.splatgames.aether.proposals.server.template.change.TemplateEvolution} refuses a version in which
 * anything disappears without such a change; the proposal text turns the changes into data fixes that bring a text
 * written for an older version to a newer one. Retiring never deletes: the text moves to the retired part of the
 * proposal, where it stays visible.
 */
package de.splatgames.aether.proposals.server.template.change;
