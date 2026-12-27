package org.jabref.logic.cleanup;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.jabref.logic.bibtex.FileFieldWriter;
import org.jabref.model.FieldChange;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.field.StandardField;

final class FileFieldCleanupUpdater {

    private FileFieldCleanupUpdater() {
    }

    static List<FieldChange> updateFileField(BibEntry entry,
                                             List<LinkedFile> files,
                                             Consumer<Runnable> mutationScheduler) {
        String newValue = FileFieldWriter.getStringRepresentation(files);
        if (entry.getField(StandardField.FILE).filter(newValue::equals).isPresent()) {
            return List.of();
        }

        List<FieldChange> changes = new ArrayList<>();
        mutationScheduler.accept(() -> entry.setField(StandardField.FILE, newValue).ifPresent(changes::add));
        return changes;
    }
}
