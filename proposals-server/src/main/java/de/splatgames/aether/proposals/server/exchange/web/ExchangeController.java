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


package de.splatgames.aether.proposals.server.exchange.web;

import de.splatgames.aether.proposals.server.exchange.ExchangeService;
import de.splatgames.aether.proposals.server.exchange.ExportArchive;
import de.splatgames.aether.proposals.server.exchange.ExportWarnings;
import de.splatgames.aether.proposals.server.exchange.FormatView;
import de.splatgames.aether.proposals.server.exchange.ImportReport;
import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The REST API of proposal files: the exchange format, import and export.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Exchange", description = "Proposals as Markdown files: a project's proposals are exported as a zip "
        + "archive of one file per proposal plus a generated index, and a folder of such files is imported. The "
        + "project's exchange format says how files are named and laid out; without a stored format it is derived "
        + "from the template.")
@RestController
@RequestMapping(path = "/api/v1/projects/{key}/exchange", produces = MediaType.APPLICATION_JSON_VALUE)
public class ExchangeController {

    /**
     * The media type of zip archives.
     */
    public static final String ZIP = "application/zip";

    /**
     * The response header of an export that counts its warnings.
     */
    public static final String WARNINGS = "X-Export-Warnings";

    /**
     * The 429 answer of an export.
     */
    private static final String BUSY = "Two exports ran for 10 seconds and are still running, or somebody who is "
            + "not signed in exported too often from this address; Retry-After says when to try again.";

    /**
     * Imports and exports.
     */
    @NotNull
    private final ExchangeService exchange;

    /**
     * Tells who asks.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * Bounds how many exports and imports run at once, and rates exports for anybody.
     */
    @NotNull
    private final ExchangeLoad load;

    /**
     * Creates the controller.
     *
     * @param exchange imports and exports
     * @param actors   tells who asks
     * @param load     bounds how many exports and imports run at once
     * @throws NullPointerException if an argument is {@code null}
     */
    public ExchangeController(@NotNull final ExchangeService exchange, @NotNull final CurrentActor actors,
                              @NotNull final ExchangeLoad load) {
        this.exchange = Objects.requireNonNull(exchange, "exchange");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.load = Objects.requireNonNull(load, "load");
    }

    /**
     * Returns the project's exchange format.
     *
     * @param key the project key
     * @return the format
     */
    @NotNull
    @Operation(summary = "Returns the exchange format", description = "Returns how the project's proposal files are "
            + "named and laid out: the stored format, or the one derived from the template when none is stored. "
            + "problems lists why a stored format no longer fits the template; imports and exports refuse until "
            + "it is changed.")
    @ApiResponse(responseCode = "200", description = "The format.", content = @Content(schema = @Schema(
            implementation = FormatView.class)))
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @GetMapping("/format")
    public FormatView format(@Parameter(description = "The project key.", example = "xini")
                             @PathVariable("key") @NotNull final String key) {
        return this.exchange.format(this.actor(), key);
    }

    /**
     * Stores the project's exchange format.
     *
     * @param key    the project key
     * @param format the format
     * @return the stored format
     */
    @NotNull
    @Operation(summary = "Stores the exchange format", description = "Replaces the project's exchange format. It "
            + "must map every field of the template to a header row and name states, groups and sections uniquely. "
            + "Only the project's owner changes it.")
    @ApiResponse(responseCode = "200", description = "The stored format.", content = @Content(schema = @Schema(
            implementation = FormatView.class)))
    @ApiResponse(responseCode = "400", description = "The body is not a format.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker is not the project's owner.")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "The format does not fit the template "
            + "(exchange-format-invalid, with problems).")
    @PutMapping(path = "/format", consumes = MediaType.APPLICATION_JSON_VALUE)
    public FormatView saveFormat(@Parameter(description = "The project key.", example = "xini")
                                 @PathVariable("key") @NotNull final String key,
                                 @RequestBody @NotNull final ExchangeFormat format) {
        return this.exchange.saveFormat(this.actor(), key, format);
    }

    /**
     * Imports proposal files.
     *
     * @param key           the project key
     * @param archive       the zip archive
     * @param dryRun        whether to report only
     * @param skipConflicts whether to import the rest when proposals conflict
     * @param message       what the new versions change, or {@code null}
     * @param take          the names of conflicting files whose text the person takes over the server's, or
     *                      {@code null}
     * @return the report
     */
    @NotNull
    @Operation(summary = "Imports proposal files", description = "Takes a zip archive of proposal files (a zipped "
            + "folder works; its top folder is ignored) and brings the project in line with them, all or nothing. "
            + "A file without a proposal creates one with its text as version 1 and its state; a file changed since "
            + "the last import makes a new version and sets its state; an identical file changes nothing; a file "
            + "older than its proposal is kept as the older side. A proposal changed both in its file and on the "
            + "server is a conflict and is never overwritten. Parts of a proposal that the file shows as an export "
            + "does, and text retired by template changes, stay as stored; only the parts the file really changes "
            + "change, and the report names them. A text change while the state takes only amendments needs a "
            + "message. An archive in which no file is a proposal file is refused. The index file and companion "
            + "files of the format are kept for exports; other files are ignored. The report gives the outcome of "
            + "every file. Only the project's owner imports. The body is at most 2 MiB; it unpacks to at most "
            + "2,000 entries, 4 MiB per file and 32 MiB in all.")
    @ApiResponse(responseCode = "200", description = "The report; applied tells whether it was written.",
            content = @Content(schema = @Schema(implementation = ImportReport.class)))
    @ApiResponse(responseCode = "400", description = "The body is not a readable zip archive, or a path in it "
            + "leaves the archive or is named twice (archive-invalid).")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker is not the project's owner.")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "409", description = "Files may undo changes made on the server, or belong to "
            + "proposals never exported from or imported into this server; nothing was imported (import-conflict, "
            + "with report: each conflict lists its differences and whether it can be taken).")
    @ApiResponse(responseCode = "413", description = "The body or the unpacked archive is too large "
            + "(archive-invalid for the archive).")
    @ApiResponse(responseCode = "422", description = "Files cannot be imported; nothing was imported "
            + "(import-refused, with report), or the stored format no longer fits the template "
            + "(exchange-format-invalid).")
    @ApiResponse(responseCode = "429", description = "Another import ran for 10 seconds and is still running; "
            + "Retry-After says when to try again. One import runs at a time.")
    @PostMapping(path = "/import", consumes = ZIP)
    public ImportReport importArchive(@Parameter(description = "The project key.", example = "xini")
                                      @PathVariable("key") @NotNull final String key,
                                      @Parameter(description = "Report what the import would do, writing nothing.")
                                      @RequestParam(name = "dryRun", defaultValue = "false") final boolean dryRun,
                                      @Parameter(description = "Import the other files when proposals conflict; "
                                              + "the conflicting proposals stay as they are.")
                                      @RequestParam(name = "skipConflicts", defaultValue = "false")
                                      final boolean skipConflicts,
                                      @Parameter(description = "What the new versions change, at most 2,000 "
                                              + "characters; required when a proposal's state takes only "
                                              + "amendments and its text changes. The versions keep it, followed "
                                              + "by the file it was imported from.")
                                      @RequestParam(name = "message", required = false) @Nullable
                                      final String message,
                                      @Parameter(description = "The names of conflicting files whose text the "
                                              + "person takes over the server's, after comparing both sides in "
                                              + "the report's differences; each becomes a new version, and the "
                                              + "server's text stays as the version before. Repeat the parameter "
                                              + "for several files.", example = "XIP-0006-traits.md")
                                      @RequestParam(name = "take", required = false) @Nullable
                                      final List<String> take,
                                      @RequestBody @NotNull final byte[] archive) {
        return this.load.importing(() -> this.exchange.importArchive(this.actor(), key, archive, dryRun,
                skipConflicts, message, take == null ? List.of() : take));
    }

    /**
     * Exports the project's proposals.
     *
     * @param key     the project key
     * @param numbers the numbers of the proposals to export, or {@code null} for every proposal
     * @return the zip archive
     */
    @NotNull
    @Operation(summary = "Exports proposal files", description = "Returns a zip archive with one Markdown file per "
            + "proposal (its newest version, or its draft before the first), the index file with its table written "
            + "from the proposals, and the companion files last imported. The same project gives the same bytes "
            + "every time. The header X-Export-Warnings counts what the files cannot carry back; GET "
            + "export/warnings lists it. At most two exports run at once; for somebody who is not signed in, "
            + "exports are rated per address.")
    @ApiResponse(responseCode = "200", description = "The archive.", content = @Content(mediaType = ZIP,
            schema = @Schema(type = "string", format = "binary")), headers = @Header(name = WARNINGS,
            description = "How many warnings export/warnings lists.", schema = @Schema(type = "integer")))
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "The stored format no longer fits the template "
            + "(exchange-format-invalid).")
    @ApiResponse(responseCode = "429", description = BUSY)
    @GetMapping(path = "/export", produces = {ZIP, MediaType.APPLICATION_PROBLEM_JSON_VALUE})
    public ResponseEntity<byte[]> export(@Parameter(description = "The project key.", example = "xini")
                                         @PathVariable("key") @NotNull final String key,
                                         @Parameter(description = "The numbers of the proposals to export; left "
                                                 + "out, every proposal. A selection holds only proposal files, "
                                                 + "without the index and the companion files.", example = "4")
                                         @RequestParam(name = "number", required = false) @Nullable
                                         final List<Integer> numbers) {
        final Actor actor = this.actor();
        final ExportArchive archive = this.load.export(actor, address(), () -> this.exchange.export(actor, key,
                numbers));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(ZIP))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(archive.fileName()).build().toString())
                .header(WARNINGS, Integer.toString(archive.warnings().size()))
                .body(archive.bytes());
    }

    /**
     * Lists what an export's files cannot carry back.
     *
     * @param key the project key
     * @return the warnings
     */
    @NotNull
    @Operation(summary = "Lists what an export cannot carry back", description = "Returns the warnings of the "
            + "export the project gives now: values that equal their row's empty text, which an import reads as "
            + "empty and so never changes (the stored value stays), and an archive beyond what one import takes. "
            + "A client shows them before the person edits the files.")
    @ApiResponse(responseCode = "200", description = "The warnings.",
            content = @Content(schema = @Schema(implementation = ExportWarnings.class)))
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "The stored format no longer fits the template "
            + "(exchange-format-invalid).")
    @ApiResponse(responseCode = "429", description = BUSY)
    @GetMapping("/export/warnings")
    public ExportWarnings exportWarnings(@Parameter(description = "The project key.", example = "xini")
                                         @PathVariable("key") @NotNull final String key) {
        final Actor actor = this.actor();
        return new ExportWarnings(this.load.export(actor, address(), () -> this.exchange.export(actor, key, null,
                false)).warnings());
    }

    /**
     * Returns who asks.
     *
     * @return the actor, or {@code null} if nobody is signed in
     */
    @Nullable
    private Actor actor() {
        return this.actors.current().orElse(null);
    }

    /**
     * Returns the client's address, as the trusted proxies forward it.
     *
     * @return the address, or {@code null} outside a request
     */
    @Nullable
    private static String address() {
        return RequestContextHolder.getRequestAttributes() instanceof final ServletRequestAttributes attributes
                ? attributes.getRequest().getRemoteAddr() : null;
    }
}
