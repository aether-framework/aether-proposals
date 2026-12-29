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
 * The exchange format: how a project writes its proposals as Markdown files, kept as data per project so that every
 * project can describe its own, with XINI's files as the first case.
 *
 * <p>{@link de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat} is the description,
 * {@link de.splatgames.aether.proposals.server.exchange.format.ExchangeFormatValidator} checks that it fits a template
 * so nothing is lost on the way out and back,
 * {@link de.splatgames.aether.proposals.server.exchange.format.ExchangeFormats} derives a default from a template, and
 * {@link de.splatgames.aether.proposals.server.exchange.format.ExchangeFormatCodec} stores it as versioned JSON.
 */
package de.splatgames.aether.proposals.server.exchange.format;
