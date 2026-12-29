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
 * Notifications: what people watch, the inbox that tells them what happened, mail about it at once or as a daily
 * digest, and Atom feeds.
 *
 * <p>Discussion events arrive after their transaction committed ({@code delivery}); each is told to the people who
 * watch its item ({@code subscription}) as an inbox entry that folds further events about the same discussion
 * ({@code inbox}), and by mail as each person chose ({@code mail}). Public projects and proposals have Atom feeds;
 * private ones only through a person's secret feed key ({@code feed}).
 *
 * <p>Two rules hold everywhere: nobody is told about their own action, and nobody is told about a project they may
 * not read at the moment of telling: when an entry is listed, when a mail is written and when a feed is read, the
 * read permission is checked again, since a private project can lose readers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.proposals.server.notification.Readers
 */
package de.splatgames.aether.proposals.server.notification;
