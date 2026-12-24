package org.jabref.gui.entryeditor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyListWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import org.jabref.gui.AbstractViewModel;
import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.push.GuiPushToApplication;
import org.jabref.gui.push.GuiPushToApplications;
import org.jabref.gui.push.GuiPushToTeXstudio;
import org.jabref.gui.texparser.CitationsDisplay;
import org.jabref.gui.util.DirectoryDialogConfiguration;
import org.jabref.gui.util.DirectoryMonitor;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.integrity.ValidCitationKeyChecker;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.texparser.DefaultLatexParser;
import org.jabref.logic.texparser.LatexCitationKeyBatch;
import org.jabref.logic.util.io.FileUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.texparser.Citation;
import org.jabref.model.texparser.LatexParserResult;
import org.jabref.model.texparser.LatexParserResults;

import org.apache.commons.io.filefilter.FileFilterUtils;
import org.apache.commons.io.filefilter.IOFileFilter;
import org.apache.commons.io.monitor.FileAlterationListener;
import org.apache.commons.io.monitor.FileAlterationObserver;
import org.apache.commons.io.monitor.FileEntry;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LatexCitationsTabViewModel extends AbstractViewModel {

    public enum Status {
        IN_PROGRESS,
        CITATIONS_FOUND,
        NO_RESULTS,
        ERROR
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(LatexCitationsTabViewModel.class);
    private static final String TEX_EXT = ".tex";
    private static final IOFileFilter FILE_FILTER = FileFilterUtils.or(FileFilterUtils.suffixFileFilter(TEX_EXT), FileFilterUtils.directoryFileFilter());

    private final GuiPreferences preferences;
    private final DialogService dialogService;

    private final ObjectProperty<Path> directory = new SimpleObjectProperty<>();
    private final ObservableList<Citation> citationList = FXCollections.observableArrayList();
    private final ObjectProperty<Status> status = new SimpleObjectProperty<>(Status.IN_PROGRESS);
    private final StringProperty searchError = new SimpleStringProperty("");
    private final BooleanProperty updateStatusOnCreate = new SimpleBooleanProperty(false);

    private final DefaultLatexParser latexParser;
    private final LatexParserResults latexFiles;
    private final DirectoryMonitor directoryMonitor;
    private final FileAlterationListener listener;

    private FileAlterationObserver observer;
    private LibraryTab activeLibrary;
    private BibEntry currentEntry;
    private BibDatabaseContext currentDatabaseContext;

    public LatexCitationsTabViewModel(GuiPreferences preferences,
                                      DialogService dialogService,
                                      DirectoryMonitor directoryMonitor) {
        this.preferences = preferences;
        this.dialogService = dialogService;
        this.directoryMonitor = directoryMonitor;

        this.latexParser = new DefaultLatexParser();
        this.latexFiles = new LatexParserResults();
        this.listener = new CitationsAlterationListener();

        this.currentDatabaseContext = new BibDatabaseContext();
        this.directory.set(FileUtil.getInitialDirectory(currentDatabaseContext, preferences.getFilePreferences().getWorkingDirectory()));
    }

    public void handleMouseClick(MouseEvent event, CitationsDisplay citationsDisplay) {
        Citation selectedItem = citationsDisplay.getSelectionModel().getSelectedItem();

        if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && selectedItem != null) {
            String applicationName = preferences.getPushToApplicationPreferences()
                                                .getActiveApplicationName();
            GuiPushToApplication application = GuiPushToApplications.getGUIApplicationByName(
                                                                            applicationName,
                                                                            dialogService,
                                                                            preferences.getPushToApplicationPreferences())
                                                                    .orElseGet(() -> new GuiPushToTeXstudio(dialogService, preferences.getPushToApplicationPreferences()));
            preferences.getPushToApplicationPreferences().setActiveApplicationName(application.getDisplayName());
            application.jumpToLine(selectedItem.path(), selectedItem.line(), selectedItem.colStart());
        }
    }

    public void bindToEntry(LibraryTab libraryTab, BibEntry entry) {
        currentDatabaseContext = libraryTab.getBibDatabaseContext();

        checkAndUpdateDirectory();

        activeLibrary = libraryTab;
        currentEntry = entry;
        Optional<String> citationKey = entry.getCitationKey();

        if (citationKey.isPresent()) {
            citationList.setAll(matching(latexFiles.getCitations().entries(), citationKey.get()));
            if (status.get() != Status.IN_PROGRESS) {
                updateStatus();
            }
        } else {
            searchError.set(Localization.lang("Selected entry does not have an associated citation key."));
            status.set(Status.ERROR);
        }
    }

    public void setLatexDirectory() {
        DirectoryDialogConfiguration directoryDialogConfiguration = new DirectoryDialogConfiguration.Builder()
                .withInitialDirectory(directory.get()).build();

        dialogService.showDirectorySelectionDialog(directoryDialogConfiguration).ifPresent(selectedDirectory ->
                currentDatabaseContext.getMetaData().setLatexFileDirectory(preferences.getFilePreferences().getUserAndHost(), selectedDirectory.toAbsolutePath().toString()));

        checkAndUpdateDirectory();
    }

    private void checkAndUpdateDirectory() {
        Path newDirectory = currentDatabaseContext.getMetaData().getLatexFileDirectory(preferences.getFilePreferences().getUserAndHost())
                                                  .orElse(FileUtil.getInitialDirectory(currentDatabaseContext, preferences.getFilePreferences().getWorkingDirectory()));

        if (!newDirectory.equals(directory.get()) || observer == null) {
            status.set(Status.IN_PROGRESS);
            updateStatusOnCreate.set(false);
            citationList.clear();
            latexFiles.clear();
            directoryMonitor.removeObserver(observer);

            directory.set(newDirectory);
            setAlterationObserver();
        }
    }

    private void setAlterationObserver() {
        observer = FileAlterationObserver.builder()
                                         .setRootEntry(new FileEntry(directory.get().toFile()))
                                         .setFileFilter(FILE_FILTER)
                                         .getUnchecked();
        directoryMonitor.addObserver(observer, listener);
    }

    private void updateStatus() {
        UiTaskExecutor.runInJavaFXThread(() -> {
            if (!Files.exists(directory.get())) {
                searchError.set(Localization.lang("Current search directory does not exist: %0", directory.get()));
                status.set(Status.ERROR);
            } else if (citationList.isEmpty()) {
                status.set(Status.NO_RESULTS);
            } else {
                status.set(Status.CITATIONS_FOUND);
            }
        });
    }

    public ObjectProperty<Path> directoryProperty() {
        return directory;
    }

    public ObservableList<Citation> getCitationList() {
        return new ReadOnlyListWrapper<>(citationList);
    }

    public ObjectProperty<Status> statusProperty() {
        return status;
    }

    public StringProperty searchErrorProperty() {
        return searchError;
    }

    private class CitationsAlterationListener implements FileAlterationListener {
        @Override
        public void onStart(FileAlterationObserver observer) {
            if (!updateStatusOnCreate.get()) {
                UiTaskExecutor.runInJavaFXThread(() -> status.set(Status.IN_PROGRESS));
            }
        }

        @Override
        public void onStop(FileAlterationObserver observer) {
            if (!updateStatusOnCreate.get()) {
                updateStatusOnCreate.set(true);
                updateStatus();
            }
        }

        @Override
        public void onFileCreate(File file) {
            Path path = file.toPath();
            LatexParserResult result = latexParser.parse(path).get();
            latexFiles.add(path, result);

            Optional<String> citationKey = currentEntry.getCitationKey();
            if (citationKey.isPresent()) {
                Collection<Citation> citations = matching(result.getCitations().entries(), citationKey.get());
                UiTaskExecutor.runInJavaFXThread(() -> citationList.addAll(citations));
            }

            if (updateStatusOnCreate.get()) {
                updateStatus();
            }
        }

        @Override
        public void onFileDelete(File file) {
            LatexParserResult result = latexFiles.remove(file.toPath());

            Optional<String> citationKey = currentEntry.getCitationKey();
            if (citationKey.isPresent()) {
                Collection<Citation> citations = matching(result.getCitations().entries(), citationKey.get());
                UiTaskExecutor.runInJavaFXThread(() -> citationList.removeAll(citations));
                updateStatus();
            }
        }

        @Override
        public void onFileChange(File file) {
            onFileDelete(file);
            onFileCreate(file);
            updateStatus();
        }

        @Override
        public void onDirectoryChange(File directory) {
        }

        @Override
        public void onDirectoryCreate(File directory) {
        }

        @Override
        public void onDirectoryDelete(File directory) {
        }
    }

    public void previewCitationUpdate(@Nullable Citation citation) {
        if (citation == null) {
            return;
        }

        String originalLine = citation.lineText();

        String oldKey = originalLine.substring(
                citation.colStart(), citation.colEnd()).strip();

        dialogService.showInputDialogWithDefaultAndWait(
                             Localization.lang("Citation key"),
                             Localization.lang("Citation key"),
                             oldKey)
                     .map(String::strip)
                     .filter(key -> !key.equals(oldKey))
                     .ifPresent(newKey -> {
                         var checker = new ValidCitationKeyChecker(
                                 preferences.getCitationKeyPatternPreferences()
                                            .getUnwantedCharacters());

                         var error = checker.checkValue(newKey);

                         if (error.isPresent()) {
                             dialogService.showErrorDialogAndWait(error.get());
                             return;
                         }

                         var database = currentDatabaseContext.getDatabase();

                         if (database.getEntriesByCitationKey(oldKey).size() > 1
                                 || database.getEntryByCitationKey(newKey).isPresent()) {
                             dialogService.showErrorDialogAndWait(
                                     Localization.lang("Duplicate citation key"));
                             return;
                         }

                         confirmUpdate(citation, oldKey, newKey);
                     });
    }

    private static List<Citation> matching(Collection<java.util.Map.Entry<String, Citation>> citations, String key) {
        return citations.stream()
                        .filter(item -> item.getKey().strip().equals(key))
                        .map(item -> item.getValue())
                        .toList();
    }

    private List<Path> citationPaths() {
        return citationList.stream().map(Citation::path).distinct().sorted().toList();
    }

    private void confirmUpdate(Citation citation, String oldKey, String newKey) {
        var entry = currentEntry;
        var database = currentDatabaseContext.getDatabase();
        var library = currentDatabaseContext.getDatabasePath();
        Path root = directory.get();
        if (root == null || library.isEmpty() || status.get() != Status.CITATIONS_FOUND
                || !citationList.contains(citation) || entry.getCitationKey().filter(oldKey::equals).isEmpty()) {
            dialogService.showErrorDialogAndWait(
                    Localization.lang("Save the library and select a current citation."));
            return;
        }

        var paths = citationPaths();
        try {
            var batch = LatexCitationKeyBatch.create(root, paths, oldKey, newKey);
            if (batch.previews().isEmpty()) {
                dialogService.showInformationDialogAndWait(
                        Localization.lang("Preview"),
                        Localization.lang("No changes found."));
                return;
            }
            var message = new StringBuilder(
                    Localization.lang("Rename %0 to %1 in the open library and these %2 TeX file(s)?",
                            oldKey, newKey, batch.previews().size()));
            message.append("\n")
                   .append(Localization.lang("Save the library separately. Undo only affects the library."))
                   .append("\n");
            for (var preview : batch.previews()) {
                message.append("\n").append(preview.file()).append("\n");
                var before = preview.originalContent().lines().toList();
                var after = preview.updatedContent().lines().toList();
                for (int i = 0; i < before.size(); i++) {
                    if (!before.get(i).equals(after.get(i))) {
                        message.append(i + 1).append("  - ").append(before.get(i))
                               .append("\n   + ").append(after.get(i)).append("\n");
                    }
                }
            }
            if (!dialogService.showConfirmationDialogAndWait(
                    Localization.lang("Preview"), message.toString(), Localization.lang("Apply"))) {
                return;
            }
            if (entry != currentEntry || database != currentDatabaseContext.getDatabase()
                    || !library.equals(currentDatabaseContext.getDatabasePath())
                    || entry.getCitationKey().filter(oldKey::equals).isEmpty()
                    || database.getEntriesByCitationKey(oldKey).size() != 1
                    || database.getEntryByCitationKey(newKey).isPresent()
                    || !root.equals(directory.get()) || !paths.equals(citationPaths())
                    || status.get() != Status.CITATIONS_FOUND || !citationList.contains(citation)) {
                dialogService.showErrorDialogAndWait(
                        Localization.lang("Library or selection changed. Preview again."));
                return;
            }
            batch.save();
            entry.setCitationKey(newKey).ifPresent(change ->
                    activeLibrary.getUndoManager().addEdit(new org.jabref.model.undo.UndoableFieldChange(change)));
        } catch (IOException exception) {
            dialogService.showErrorDialogAndWait(exception);
        }
    }
}
