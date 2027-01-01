package org.jabref.gui.preferences.libraries;

import java.nio.file.Path;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ListProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.stage.Window;

import org.jabref.gui.DialogService;
import org.jabref.gui.preferences.PreferenceTabViewModel;
import org.jabref.gui.util.DirectoryDialogConfiguration;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.LibraryPreferences;
import org.jabref.model.database.BibDatabaseMode;

import org.jspecify.annotations.NullMarked;

/// How new libraries are created and how libraries are saved: the default library mode, reformatting,
/// autosave and backups.
@NullMarked
public class LibrariesTabViewModel implements PreferenceTabViewModel {

    private final ListProperty<BibDatabaseMode> bibliographyModeListProperty = new SimpleListProperty<>(FXCollections.observableArrayList(BibDatabaseMode.values()));
    private final ObjectProperty<BibDatabaseMode> selectedBiblatexModeProperty = new SimpleObjectProperty<>();

    private final BooleanProperty alwaysReformatBibProperty = new SimpleBooleanProperty();
    private final BooleanProperty autosaveLocalLibraries = new SimpleBooleanProperty();

    private final BooleanProperty synchronizeLocalLibraries = new SimpleBooleanProperty();
    private final BooleanProperty mergeConflictedCopies = new SimpleBooleanProperty();

    private final BooleanProperty createBackupProperty = new SimpleBooleanProperty();
    private final StringProperty backupDirectoryProperty = new SimpleStringProperty("");

    private final DialogService dialogService;
    private final LibraryPreferences libraryPreferences;
    private final FilePreferences filePreferences;

    public LibrariesTabViewModel(DialogService dialogService, LibraryPreferences libraryPreferences, FilePreferences filePreferences) {
        this.dialogService = dialogService;
        this.libraryPreferences = libraryPreferences;
        this.filePreferences = filePreferences;
    }

    @Override
    public void setValues() {
        selectedBiblatexModeProperty.setValue(libraryPreferences.getDefaultBibDatabaseMode());

        alwaysReformatBibProperty.setValue(libraryPreferences.shouldAlwaysReformatOnSave());
        autosaveLocalLibraries.setValue(libraryPreferences.shouldAutoSave());
        synchronizeLocalLibraries.setValue(libraryPreferences.shouldSynchronizeWithFile());
        mergeConflictedCopies.setValue(libraryPreferences.shouldMergeConflictedCopies());

        createBackupProperty.setValue(filePreferences.shouldCreateBackup());
        backupDirectoryProperty.setValue(filePreferences.getBackupDirectory().toString());
    }

    @Override
    public void storeSettings() {
        libraryPreferences.setDefaultBibDatabaseMode(selectedBiblatexModeProperty.getValue());

        libraryPreferences.setAlwaysReformatOnSave(alwaysReformatBibProperty.getValue());
        libraryPreferences.setAutoSave(autosaveLocalLibraries.getValue());
        libraryPreferences.setSynchronizeWithFile(synchronizeLocalLibraries.getValue());
        libraryPreferences.setMergeConflictedCopies(mergeConflictedCopies.getValue());

        filePreferences.setCreateBackup(createBackupProperty.getValue());
        filePreferences.setBackupDirectory(Path.of(backupDirectoryProperty.getValue()));
    }

    public ListProperty<BibDatabaseMode> biblatexModeListProperty() {
        return bibliographyModeListProperty;
    }

    public ObjectProperty<BibDatabaseMode> selectedBiblatexModeProperty() {
        return selectedBiblatexModeProperty;
    }

    public BooleanProperty alwaysReformatBibProperty() {
        return alwaysReformatBibProperty;
    }

    public BooleanProperty autosaveLocalLibrariesProperty() {
        return autosaveLocalLibraries;
    }

    public BooleanProperty synchronizeLocalLibrariesProperty() {
        return synchronizeLocalLibraries;
    }

    public BooleanProperty mergeConflictedCopiesProperty() {
        return mergeConflictedCopies;
    }

    public BooleanProperty createBackupProperty() {
        return createBackupProperty;
    }

    public StringProperty backupDirectoryProperty() {
        return backupDirectoryProperty;
    }

    public void backupFileDirBrowse(Window owner) {
        DirectoryDialogConfiguration dirDialogConfiguration =
                new DirectoryDialogConfiguration.Builder().withInitialDirectory(Path.of(backupDirectoryProperty.getValue())).build();
        dialogService.showDirectorySelectionDialog(dirDialogConfiguration, owner)
                     .ifPresent(dir -> backupDirectoryProperty.setValue(dir.toString()));
    }
}
