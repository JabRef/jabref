package org.jabref.logic.preferences;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import org.jabref.logic.util.io.FileHistory;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public class LastFilesOpenedPreferences {

    // the last libraries that were open when jabref closes and should be reopened on startup
    private final ObservableList<Path> lastFilesOpened;

    private final ObjectProperty<@Nullable Path> lastFocusedFile;

    // citation keys of the entries selected in lastFilesOpened (same index); empty string: nothing to restore
    private final ObservableList<String> lastSelectedEntries;

    // shared databases (by their id in SharedDatabasePreferences) that were connected without a local file when jabref closed
    private final ObservableList<String> lastSharedDatabasesOpened;

    // observable list last files opened in the file menu
    private final FileHistory fileHistory;

    private LastFilesOpenedPreferences() {
        this(
                List.of(),                // No last files opened on startup
                List.of(),                // No last selected entries
                null,                     // No last focused file
                List.of(),                // No shared databases connected
                FileHistory.of(List.of()) // Empty file history
        );
    }

    public LastFilesOpenedPreferences(List<Path> lastFilesOpened,
                                      List<String> lastSelectedEntries,
                                      @Nullable Path lastFocusedFile,
                                      List<String> lastSharedDatabasesOpened,
                                      FileHistory fileHistory) {
        this.lastFilesOpened = FXCollections.observableArrayList(lastFilesOpened);
        this.lastSelectedEntries = FXCollections.observableArrayList(lastSelectedEntries);
        this.lastFocusedFile = new SimpleObjectProperty<>(lastFocusedFile);
        this.lastSharedDatabasesOpened = FXCollections.observableArrayList(lastSharedDatabasesOpened);
        this.fileHistory = fileHistory;
    }

    public static LastFilesOpenedPreferences getDefault() {
        return new LastFilesOpenedPreferences();
    }

    public ObservableList<Path> getLastFilesOpened() {
        return lastFilesOpened;
    }

    public void setLastFilesOpened(List<Path> files) {
        lastFilesOpened.setAll(files);
    }

    public ObservableList<String> getLastSelectedEntries() {
        return lastSelectedEntries;
    }

    public void setLastSelectedEntries(List<String> citationKeys) {
        lastSelectedEntries.setAll(citationKeys);
    }

    public Optional<String> getLastSelectedEntry(Path file) {
        int index = lastFilesOpened.indexOf(file);
        if ((index < 0) || (index >= lastSelectedEntries.size())) {
            return Optional.empty();
        }
        return Optional.of(lastSelectedEntries.get(index)).filter(key -> !key.isEmpty());
    }

    public @Nullable Path getLastFocusedFile() {
        return lastFocusedFile.get();
    }

    public ObjectProperty<@Nullable Path> lastFocusedFileProperty() {
        return lastFocusedFile;
    }

    public void setLastFocusedFile(@Nullable Path lastFocusedFile) {
        this.lastFocusedFile.set(lastFocusedFile);
    }

    public ObservableList<String> getLastSharedDatabasesOpened() {
        return lastSharedDatabasesOpened;
    }

    public void setLastSharedDatabasesOpened(List<String> sharedDatabaseIds) {
        lastSharedDatabasesOpened.setAll(sharedDatabaseIds);
    }

    public FileHistory getFileHistory() {
        return fileHistory;
    }
}
