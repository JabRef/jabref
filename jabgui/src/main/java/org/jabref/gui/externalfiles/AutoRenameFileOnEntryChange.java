package org.jabref.gui.externalfiles;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.cleanup.RenamePdfCleanup;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.entry.field.StandardField;

import com.google.common.eventbus.Subscribe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AutoRenameFileOnEntryChange {
    private static final Logger LOGGER = LoggerFactory.getLogger(AutoRenameFileOnEntryChange.class);
    private static final Set<String> ENTRIES_WITH_PENDING_TRANSFERS = ConcurrentHashMap.newKeySet();

    private final FilePreferences filePreferences;
    private final RenamePdfCleanup renamePdfCleanup;

    public AutoRenameFileOnEntryChange(BibDatabaseContext bibDatabaseContext, FilePreferences filePreferences) {
        this.filePreferences = filePreferences;
        renamePdfCleanup = new RenamePdfCleanup(false, () -> bibDatabaseContext, filePreferences);
    }

    static void suspendForPendingTransfer(String entryId) {
        ENTRIES_WITH_PENDING_TRANSFERS.add(entryId);
    }

    static void resumeAfterPendingTransfer(String entryId) {
        ENTRIES_WITH_PENDING_TRANSFERS.remove(entryId);
    }

    @Subscribe
    public void listen(FieldChangedEvent event) {
        if (!filePreferences.shouldAutoRenameFilesOnChange()
                || filePreferences.getFileNamePattern().isEmpty()
                || filePreferences.getFileNamePattern() == null) {
            return;
        }

        if (event.getField().equals(StandardField.FILE)) {
            return;
        }

        BibEntry entry = event.getBibEntry();
        if (ENTRIES_WITH_PENDING_TRANSFERS.contains(entry.getId())) {
            return;
        }

        LOGGER.debug("Field changed for entry {}: {}", entry.getCitationKey().orElse("defaultCitationKey"), event.getField().getName());
        if (entry.getFiles().isEmpty()) {
            return;
        }
        renamePdfCleanup.cleanup(entry);
    }
}
