package org.jabref.gui.preferences.journals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.Set;
import java.util.stream.Collectors;

import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.stage.Window;

import org.jabref.gui.DialogService;
import org.jabref.gui.preferences.PreferenceTabViewModel;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.logic.journals.Abbreviation;
import org.jabref.logic.journals.AbbreviationPreferences;
import org.jabref.logic.journals.JournalAbbreviationLoader;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.TaskExecutor;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// This class provides a model for managing journal abbreviation lists. It provides all necessary methods to create,
/// modify or delete journal abbreviations and files. To visualize the model one can bind the properties to UI elements.
public class JournalAbbreviationsTabViewModel implements PreferenceTabViewModel {

    private final Logger LOGGER = LoggerFactory.getLogger(JournalAbbreviationsTabViewModel.class);

    private final SimpleListProperty<AbbreviationsFileViewModel> journalFiles = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final SimpleListProperty<AbbreviationViewModel> abbreviations = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final SimpleIntegerProperty abbreviationsCount = new SimpleIntegerProperty();

    private final SimpleObjectProperty<AbbreviationsFileViewModel> currentFile = new SimpleObjectProperty<>();
    private final SimpleObjectProperty<AbbreviationViewModel> currentAbbreviation = new SimpleObjectProperty<>();

    private final SimpleBooleanProperty isFileRemovable = new SimpleBooleanProperty();
    private final SimpleBooleanProperty isLoading = new SimpleBooleanProperty(false);
    private final SimpleBooleanProperty isEditableAndRemovable = new SimpleBooleanProperty(false);
    private final SimpleBooleanProperty isAbbreviationEditableAndRemovable = new SimpleBooleanProperty(false);
    private final SimpleBooleanProperty useBuiltInJournalList = new SimpleBooleanProperty(true);
    private final SimpleBooleanProperty useFJournal = new SimpleBooleanProperty(true);

    private final DialogService dialogService;
    private final TaskExecutor taskExecutor;

    private final AbbreviationPreferences abbreviationsPreferences;
    private final JournalAbbreviationRepository journalAbbreviationRepository;
    private boolean shouldWriteLists;
    private long editRevision;

    public JournalAbbreviationsTabViewModel(AbbreviationPreferences abbreviationsPreferences,
                                            @NonNull DialogService dialogService,
                                            @NonNull TaskExecutor taskExecutor,
                                            @NonNull JournalAbbreviationRepository journalAbbreviationRepository) {
        this.dialogService = dialogService;
        this.taskExecutor = taskExecutor;
        this.journalAbbreviationRepository = journalAbbreviationRepository;
        this.abbreviationsPreferences = abbreviationsPreferences;

        abbreviationsCount.bind(abbreviations.sizeProperty());
        currentAbbreviation.addListener((_, _, newValue) -> {
            boolean isAbbreviation = (newValue != null) && !newValue.isPseudoAbbreviation();
            boolean isEditableFile = (currentFile.get() != null) && !currentFile.get().isBuiltInListProperty().get();
            isEditableAndRemovable.set(isEditableFile);
            isAbbreviationEditableAndRemovable.set(isAbbreviation && isEditableFile);
        });
        currentFile.addListener((_, oldValue, newValue) -> {
            if (oldValue != null) {
                abbreviations.unbindBidirectional(oldValue.abbreviationsProperty());
                currentAbbreviation.set(null);
            }
            if (newValue != null) {
                isFileRemovable.set(!newValue.isBuiltInListProperty().get());
                abbreviations.bindBidirectional(newValue.abbreviationsProperty());
                if (!abbreviations.isEmpty()) {
                    currentAbbreviation.set(abbreviations.getLast());
                }
            } else {
                isFileRemovable.set(false);
                if (journalFiles.isEmpty()) {
                    currentAbbreviation.set(null);
                    abbreviations.clear();
                } else {
                    currentFile.set(journalFiles.getFirst());
                }
            }
        });
        journalFiles.addListener((ListChangeListener<AbbreviationsFileViewModel>) lcl -> {
            if (lcl.next()) {
                if (!lcl.wasReplaced()) {
                    if (lcl.wasAdded() && !lcl.getAddedSubList().getFirst().isBuiltInListProperty().get()) {
                        currentFile.set(lcl.getAddedSubList().getFirst());
                    }
                }
            }
        });
    }

    @Override
    public void setValues() {
        journalFiles.stream()
                    .filter(file -> file.isBuiltInListProperty().get())
                    .forEach(file -> file.enabledProperty().unbindBidirectional(useBuiltInJournalList));
        journalFiles.clear();

        createFileObjects();
        selectLastJournalFile();
        addBuiltInList();

        useFJournal.set(abbreviationsPreferences.shouldUseFJournalField());
        useBuiltInJournalList.set(abbreviationsPreferences.shouldUseBuiltInJournalList());
    }

    /// Read all saved file paths and read their abbreviations.
    public void createFileObjects() {
        abbreviationsPreferences.getExternalJournalLists().stream()
                                .map(Path::of)
                                .map(path -> path.toAbsolutePath().normalize())
                                .distinct()
                                .forEach(this::openFile);
        Set<Path> disabledPaths = abbreviationsPreferences.getDisabledExternalJournalLists().stream()
                                                          .map(Path::of)
                                                          .map(path -> path.toAbsolutePath().normalize())
                                                          .collect(Collectors.toSet());
        journalFiles.forEach(file -> file.getAbsolutePath().ifPresent(path ->
                file.enabledProperty().set(!disabledPaths.contains(path.toAbsolutePath().normalize()))));
    }

    /// This will set the `currentFile` property to the [AbbreviationsFileViewModel] object that was added to
    /// the `journalFiles` list property lastly. If there are no files in the list property this method will do
    /// nothing as the `currentFile` property is already `null`.
    public void selectLastJournalFile() {
        if (!journalFiles.isEmpty()) {
            currentFile.set(journalFilesProperty().getLast());
        }
    }

    /// This will load the built in abbreviation files and add it to the list of journal abbreviation files.
    public void addBuiltInList() {
        BackgroundTask
                .wrap(() -> JournalAbbreviationLoader.loadBuiltInRepository().getAllLoaded().stream()
                                                     .map(AbbreviationViewModel::new)
                                                     .toList())
                .onRunning(() -> isLoading.setValue(true))
                .onSuccess(builtInViewModels -> {
                    isLoading.setValue(false);
                    AbbreviationsFileViewModel builtInList = new AbbreviationsFileViewModel(builtInViewModels, Localization.lang("JabRef built in list"));
                    builtInList.enabledProperty().bindBidirectional(useBuiltInJournalList);
                    journalFiles.add(builtInList);
                    selectLastJournalFile();
                })
                .onFailure(dialogService::showErrorDialogAndWait)
                .executeWith(taskExecutor);
    }

    /// This method shall be used to add a new journal abbreviation file to the set of journal abbreviation files. It
    /// basically just calls the [#openFile(Path)] method.
    ///
    /// @param owner window the dialog belongs to
    public void addNewFile(Window owner) {
        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.CSV)
                .build();

        dialogService.showFileSaveDialog(fileDialogConfiguration, owner).ifPresent(this::openFile);
    }

    /// Checks whether the file exists or if a new file should be opened. The file will be added to the set of journal
    /// abbreviation files. If the file also exists its abbreviations will be read and written to the abbreviations
    /// property.
    ///
    /// @param filePath path to the file
    private void openFile(Path filePath) {
        Path absolutePath = filePath.toAbsolutePath().normalize();
        if (journalFiles.stream()
                        .flatMap(file -> file.getAbsolutePath().stream())
                        .map(path -> path.toAbsolutePath().normalize())
                        .anyMatch(absolutePath::equals)) {
            dialogService.showErrorDialogAndWait(Localization.lang("Duplicated Journal File"),
                    Localization.lang("Journal file %s already added", filePath.toString()));
            return;
        }
        AbbreviationsFileViewModel abbreviationsFile = new AbbreviationsFileViewModel(absolutePath);
        var pending = journalAbbreviationRepository.getPendingJournalList(absolutePath);
        if (pending.isPresent()) {
            pending.orElseThrow().stream().map(AbbreviationViewModel::new)
                   .forEach(abbreviationsFile.abbreviationsProperty()::add);
        } else if (abbreviationsFile.exists()) {
            try {
                abbreviationsFile.readAbbreviations();
            } catch (IOException e) {
                LOGGER.debug("Could not read abbreviations file", e);
            }
        }
        journalFiles.add(abbreviationsFile);
    }

    public void openFile(Window owner) {
        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.CSV)
                .build();

        dialogService.showFileOpenDialog(fileDialogConfiguration, owner).ifPresent(this::openFile);
    }

    /// This method removes the currently selected file from the set of journal abbreviation files. This will not remove
    /// existing files from the file system. The `activeFile` property will always change to the previous file in
    /// the `journalFiles` list property, except the first file is selected. If so the next file will be selected
    /// except if there are no more files than the `activeFile` property will be set to `null`.
    public void removeCurrentFile() {
        if (isFileRemovable.get()) {
            int removedIndex = journalFiles.indexOf(currentFile.get());
            journalFiles.remove(currentFile.get());
            if (journalFiles.isEmpty()) {
                currentFile.set(null);
            } else {
                currentFile.set(journalFiles.get(Math.max(0, removedIndex - 1)));
            }
        }
    }

    /// Method to add a new abbreviation to the abbreviations list property. It also sets the currentAbbreviation
    /// property to the new abbreviation.
    public void addAbbreviation(Abbreviation abbreviationObject) {
        AbbreviationViewModel abbreviationViewModel = new AbbreviationViewModel(abbreviationObject);
        if (abbreviations.contains(abbreviationViewModel)) {
            dialogService.showErrorDialogAndWait(Localization.lang("Duplicated Journal Abbreviation"),
                    Localization.lang("Abbreviation '%0' for journal '%1' already defined.", abbreviationObject.getAbbreviation(), abbreviationObject.getName()));
        } else {
            abbreviations.add(abbreviationViewModel);
            currentAbbreviation.set(abbreviationViewModel);
            shouldWriteLists = true;
            editRevision++;
        }
    }

    public void addAbbreviation() {
        addAbbreviation(new Abbreviation(
                Localization.lang("Name"),
                Localization.lang("Abbreviation"),
                Localization.lang("Shortest unique abbreviation")));
    }

    /// Method to change the currentAbbreviation property to a new abbreviation.
    void editAbbreviation(Abbreviation abbreviationObject) {
        if (isEditableAndRemovable.get()) {
            AbbreviationViewModel abbViewModel = new AbbreviationViewModel(abbreviationObject);
            if (abbreviations.contains(abbViewModel)) {
                if (abbViewModel.equals(currentAbbreviation.get())) {
                    setCurrentAbbreviationNameAndAbbreviationIfValid(abbreviationObject);
                } else {
                    dialogService.showErrorDialogAndWait(Localization.lang("Duplicated Journal Abbreviation"),
                            Localization.lang("Abbreviation '%0' for journal '%1' already defined.", abbreviationObject.getAbbreviation(), abbreviationObject.getName()));
                }
            } else {
                setCurrentAbbreviationNameAndAbbreviationIfValid(abbreviationObject);
            }
        }
    }

    private void setCurrentAbbreviationNameAndAbbreviationIfValid(Abbreviation abbreviationObject) {
        if (abbreviationObject.getName().isBlank()) {
            dialogService.showErrorDialogAndWait(Localization.lang("Name cannot be empty"));
            return;
        }
        if (abbreviationObject.getAbbreviation().isBlank()) {
            dialogService.showErrorDialogAndWait(Localization.lang("Abbreviation cannot be empty"));
            return;
        }
        AbbreviationViewModel abbreviationViewModel = currentAbbreviation.get();
        abbreviationViewModel.setName(abbreviationObject.getName());
        abbreviationViewModel.setAbbreviation(abbreviationObject.getAbbreviation());
        if (abbreviationObject.isDefaultShortestUniqueAbbreviation()) {
            abbreviationViewModel.setShortestUniqueAbbreviation("");
        } else {
            abbreviationViewModel.setShortestUniqueAbbreviation(abbreviationObject.getShortestUniqueAbbreviation());
        }
        shouldWriteLists = true;
        editRevision++;
    }

    /// Method to delete the abbreviation set in the currentAbbreviation property. The currentAbbreviationProperty will
    /// be set to the previous or next abbreviation in the abbreviations property if applicable. Else it will be set to
    /// `null` if there are no abbreviations left.
    public void deleteAbbreviation() {
        if ((currentAbbreviation.get() != null) && !currentAbbreviation.get().isPseudoAbbreviation()) {
            int index = abbreviations.indexOf(currentAbbreviation.get());
            if (index > 1) {
                currentAbbreviation.set(abbreviations.get(index - 1));
            } else if ((index + 1) < abbreviationsCount.get()) {
                currentAbbreviation.set(abbreviations.get(index + 1));
            } else {
                currentAbbreviation.set(null);
            }
            abbreviations.remove(index);
            shouldWriteLists = true;
            editRevision++;
        }
    }

    public void removeAbbreviation(@NonNull AbbreviationViewModel abbreviation) {
        if (abbreviation.isPseudoAbbreviation()) {
            return;
        }

        abbreviations.remove(abbreviation);
        shouldWriteLists = true;
        editRevision++;
    }

    /// Calls the [AbbreviationsFileViewModel#writeOrCreate()] method for each file in the journalFiles property
    /// which will overwrite the existing files with the content of the abbreviations property of the AbbreviationsFile.
    /// Non-existing files will be created.
    public void saveJournalAbbreviationFiles() {
        journalFiles.forEach(file -> {
            try {
                file.writeOrCreate();
            } catch (IOException e) {
                LOGGER.debug("Error during writing journal CSV", e);
            }
        });
    }

    /// This method first saves all external files to its internal list, then writes all abbreviations to their files and
    /// finally updates the abbreviations auto complete.
    @Override
    public void storeSettings() {
        // [impl->req~journals.disable-built-in~1]
        SequencedMap<Path, AbbreviationsFileViewModel> externalFiles = new LinkedHashMap<>();
        journalFiles.stream()
                    .filter(file -> !file.isBuiltInListProperty().get())
                    .forEach(file -> file.getAbsolutePath().ifPresent(path ->
                            externalFiles.putIfAbsent(path.toAbsolutePath().normalize(), file)));
        Map<Path, List<Abbreviation>> filesToWrite = snapshotFilesToWrite(externalFiles);
        abbreviationsPreferences.setExternalJournalLists(externalFiles.keySet().stream().map(Path::toString).toList());
        // [impl->req~journals.disable-external~1]
        abbreviationsPreferences.setDisabledExternalJournalLists(externalFiles.entrySet().stream()
                                                                              .filter(entry -> !entry.getValue().enabledProperty().get())
                                                                              .map(entry -> entry.getKey().toString())
                                                                              .toList());
        abbreviationsPreferences.setUseFJournalField(useFJournal.get());
        abbreviationsPreferences.setUseBuiltInJournalList(useBuiltInJournalList.get());
        long savedRevision = editRevision;
        journalAbbreviationRepository.saveJournalLists(filesToWrite, abbreviationsPreferences, taskExecutor,
                () -> {
                    if (savedRevision == editRevision) {
                        shouldWriteLists = false;
                    }
                }, failedPaths -> dialogService.showErrorDialogAndWait(Localization.lang("Journal abbreviations"),
                        Localization.lang("Could not save the following journal abbreviation lists:\n%0\n\nUnsaved changes will be lost when JabRef closes.",
                                failedPaths.stream().map(Path::toString).sorted().collect(Collectors.joining("\n")))));
    }

    /// Captures external list contents before background saving so later UI edits cannot change the pending write.
    private Map<Path, List<Abbreviation>> snapshotFilesToWrite(Map<Path, AbbreviationsFileViewModel> externalFiles) {
        if (!shouldWriteLists) {
            return Map.of();
        }

        return externalFiles.entrySet().stream()
                            .collect(Collectors.toMap(Map.Entry::getKey, entry -> snapshotAbbreviations(entry.getValue())));
    }

    /// Copies abbreviation values from their view models, excluding placeholder rows that must not be saved.
    private List<Abbreviation> snapshotAbbreviations(AbbreviationsFileViewModel file) {
        return file.abbreviationsProperty().stream()
                   .filter(abbreviation -> !abbreviation.isPseudoAbbreviation())
                   .map(AbbreviationViewModel::getAbbreviationObject)
                   .toList();
    }

    public SimpleBooleanProperty isLoadingProperty() {
        return isLoading;
    }

    public SimpleListProperty<AbbreviationsFileViewModel> journalFilesProperty() {
        return journalFiles;
    }

    public SimpleListProperty<AbbreviationViewModel> abbreviationsProperty() {
        return abbreviations;
    }

    public SimpleIntegerProperty abbreviationsCountProperty() {
        return abbreviationsCount;
    }

    public SimpleObjectProperty<AbbreviationsFileViewModel> currentFileProperty() {
        return currentFile;
    }

    public SimpleObjectProperty<AbbreviationViewModel> currentAbbreviationProperty() {
        return currentAbbreviation;
    }

    public SimpleBooleanProperty isEditableAndRemovableProperty() {
        return isEditableAndRemovable;
    }

    public SimpleBooleanProperty isAbbreviationEditableAndRemovable() {
        return isAbbreviationEditableAndRemovable;
    }

    public SimpleBooleanProperty isFileRemovableProperty() {
        return isFileRemovable;
    }

    public SimpleBooleanProperty useBuiltInJournalListProperty() {
        return useBuiltInJournalList;
    }

    public SimpleBooleanProperty useFJournalProperty() {
        return useFJournal;
    }
}
