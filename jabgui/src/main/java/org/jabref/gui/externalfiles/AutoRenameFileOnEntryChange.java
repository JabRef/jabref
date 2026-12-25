package org.jabref.gui.externalfiles;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.cleanup.RenamePdfCleanup;
import org.jabref.logic.externalfiles.LinkedFileHandler;
import org.jabref.logic.shared.DatabaseLocation;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.entry.field.StandardField;

import com.google.common.eventbus.Subscribe;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AutoRenameFileOnEntryChange {
    private static final Logger LOGGER = LoggerFactory.getLogger(AutoRenameFileOnEntryChange.class);
    // Import/transfer processing and entry-change events may access this shared state from different threads.
    private static final Map<String, @Nullable Boolean> PENDING_TRANSFER_EDITS = new ConcurrentHashMap<>();

    private final BibDatabaseContext bibDatabaseContext;
    private final FilePreferences filePreferences;
    private final RenamePdfCleanup renamePdfCleanup;

    public AutoRenameFileOnEntryChange(BibDatabaseContext bibDatabaseContext, FilePreferences filePreferences) {
        this.bibDatabaseContext = bibDatabaseContext;
        this.filePreferences = filePreferences;
        renamePdfCleanup = new RenamePdfCleanup(false, () -> bibDatabaseContext, filePreferences);
    }

    /// The library properties override the global preference when set (`MetaData#getAutoRenameFilesOnChange`);
    /// without a filename pattern there is nothing to rename to.
    public static boolean isEnabled(BibDatabaseContext bibDatabaseContext, FilePreferences filePreferences) {
        return !StringUtil.isBlank(filePreferences.getFileNamePattern())
                && bibDatabaseContext.getMetaData().getAutoRenameFilesOnChange().orElseGet(filePreferences::shouldAutoRenameFilesOnChange);
    }

    static void suspendForPendingTransfer(String entryId) {
        PENDING_TRANSFER_EDITS.put(entryId, false);
    }

    static void resumeAfterPendingTransfer(String entryId) {
        PENDING_TRANSFER_EDITS.remove(entryId);
    }

    static void markTransferSnapshotTaken(String entryId) {
        PENDING_TRANSFER_EDITS.replace(entryId, false);
    }

    static boolean reconcileTransferredFile(BibEntry entry, LinkedFile file, BibDatabaseContext context, FilePreferences preferences) {
        // Never true for a directory library: only listen() sets the flag, and it returns earlier for those (SidecarWriteBack renames the pair)
        if (!Boolean.TRUE.equals(PENDING_TRANSFER_EDITS.get(entry.getId())) || !isEnabled(context, preferences)) {
            return false;
        }

        try {
            return new LinkedFileHandler(file, entry, context, preferences).renameToSuggestedName();
        } catch (IOException e) {
            LOGGER.warn("Could not rename transferred file {}", file.getLink(), e);
            return false;
        }
    }

    @Subscribe
    public void listen(FieldChangedEvent event) {
        // A directory library renames its sidecar/PDF pairs in the write-back (see SidecarWriteBack)
        if (bibDatabaseContext.getLocation() == DatabaseLocation.DIRECTORY || !isEnabled(bibDatabaseContext, filePreferences)) {
            return;
        }

        if (event.getField().equals(StandardField.FILE)) {
            return;
        }

        BibEntry entry = event.getBibEntry();
        if (PENDING_TRANSFER_EDITS.replace(entry.getId(), true) != null) {
            return;
        }

        LOGGER.debug("Field changed for entry {}: {}", entry.getCitationKey().orElse("defaultCitationKey"), event.getField().getName());
        if (entry.getFiles().isEmpty()) {
            return;
        }
        renamePdfCleanup.cleanup(entry);
    }
}
