package org.jabref.logic.externalfiles;

import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.bibtex.FileFieldWriter;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.NotificationService;
import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.undo.UndoableFieldChange;

import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Attaches a local `file:` PDF written by a [org.jabref.logic.importer.FileSchemeFulltextFetcher]
/// (e.g. the browser-extension companion) to an entry: the file is copied into the library's file
/// directory and renamed per the file-naming pattern, as a completed HTTP download would be.
///
/// It is copied, not moved: the file belongs to the process that wrote it, which removes it itself
/// (`req~bxf.cleanup~1`).
@NullMarked
public final class LocalFulltextAttacher {

    private static final Logger LOGGER = LoggerFactory.getLogger(LocalFulltextAttacher.class);

    private LocalFulltextAttacher() {
    }

    public static void attach(URL fileUrl,
                              BibEntry entry,
                              BibDatabaseContext databaseContext,
                              FilePreferences filePreferences,
                              TaskExecutor taskExecutor,
                              NotificationService notificationService,
                              UndoManager undoManager) {
        Path sourcePath;
        try {
            sourcePath = Path.of(fileUrl.toURI());
        } catch (URISyntaxException | IllegalArgumentException e) {
            LOGGER.warn("Could not interpret fetcher-returned file URL {}", fileUrl, e);
            notificationService.notify(Localization.lang("No full text document found for entry %0.",
                    entry.getCitationKey().orElse(Localization.lang("undefined"))));
            return;
        }

        LinkedFile linkedFile = new LinkedFile("", sourcePath, StandardFileType.PDF.getName());
        if (entry.getFiles().contains(linkedFile)) {
            notificationService.notify(Localization.lang("Full text document for entry %0 already linked.",
                    entry.getCitationKey().orElse(Localization.lang("undefined"))));
            return;
        }

        LinkedFileHandler handler = new LinkedFileHandler(linkedFile, entry, databaseContext, filePreferences);

        // copyOrMoveToDefaultDirectory does blocking filesystem I/O; run it off the calling thread.
        BackgroundTask
                .wrap(() -> handler.copyOrMoveToDefaultDirectory(false, true))
                .onSuccess(copied -> {
                    if (copied) {
                        List<LinkedFile> files = new ArrayList<>(entry.getFiles());
                        files.add(linkedFile);
                        // Recorded like the link of an HTTP download, so the user can undo it.
                        undoManager.applyEdit(new UndoableFieldChange(entry, StandardField.FILE,
                                entry.getField(StandardField.FILE).orElse(""),
                                FileFieldWriter.getStringRepresentation(files)));
                    } else {
                        // No library file directory, or the source file could not be located: the link
                        // would point at the provider's temporary file, so do not persist it.
                        LOGGER.warn("Could not copy fetcher-returned file {} into the library directory", sourcePath);
                        notificationService.notify(Localization.lang("Could not copy file"));
                    }
                })
                .onFailure(e -> {
                    LOGGER.warn("Could not copy fetcher-returned file {} into the library directory",
                            sourcePath, e);
                    notificationService.notify(Localization.lang("Could not copy file"));
                })
                .executeWith(taskExecutor);
    }
}
