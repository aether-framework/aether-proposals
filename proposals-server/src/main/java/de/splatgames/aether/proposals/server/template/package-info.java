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
 * Templates: what a project's proposals consist of and how they move. A template names header fields, sections and
 * groups, the states a proposal can be in (each of a fixed {@link
 * de.splatgames.aether.proposals.server.template.StateKind kind} under a name the project chooses), and the
 * transitions between them with who may make them and the guards they must pass.
 *
 * <p>Templates are data, versioned per project: a project has one current version, and every proposal text records the
 * version it was written against. The sub-package {@code change} describes how one version follows another and moves
 * stored texts along; {@code preset} holds the ready-made templates a new project starts from.
 */
package de.splatgames.aether.proposals.server.template;
