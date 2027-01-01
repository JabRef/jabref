package org.jabref.gui.entryeditor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyListWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressIndicator;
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

        activeLibrary = libraryTab;
        // The directory monitor can report files as soon as checkAndUpdateDirectory registers the observer.
        // Setting the entry and its known citations first avoids a missing entry and duplicate citations.
        currentEntry = entry;
        Optional<String> citationKey = entry.getCitationKey();
        citationKey.ifPresent(key -> citationList.setAll(matching(latexFiles.getCitations().entries(), key)));

        checkAndUpdateDirectory();

        if (citationKey.isPresent()) {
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
        directoryMonitor.addObserver(observer, new CitationsAlterationListener());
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
        private final FileAlterationObserver source = observer;

        @Override
        public void onStart(FileAlterationObserver observer) {
            // The initial scan is marked in progress when the observer is installed.
        }

        @Override
        public void onStop(FileAlterationObserver observer) {
            UiTaskExecutor.runInJavaFXThread(() -> {
                if (source == LatexCitationsTabViewModel.this.observer && !updateStatusOnCreate.get()) {
                    updateStatusOnCreate.set(true);
                    updateStatus();
                }
            });
        }

        @Override
        public void onFileCreate(File file) {
            Path path = file.toPath();
            var parsed = latexParser.parse(path);
            UiTaskExecutor.runInJavaFXThread(() -> replaceFile(path, parsed));
        }

        @Override
        public void onFileDelete(File file) {
            UiTaskExecutor.runInJavaFXThread(() -> replaceFile(file.toPath(), Optional.empty()));
        }

        private void replaceFile(Path path, Optional<LatexParserResult> parsed) {
            if (source != observer) {
                return;
            }
            latexFiles.remove(path);
            citationList.removeIf(hit -> hit.path().equals(path));
            parsed.ifPresent(result -> {
                latexFiles.add(path, result);
                currentEntry.getCitationKey().ifPresent(key ->
                        citationList.addAll(matching(result.getCitations().entries(), key)));
            });
            if (updateStatusOnCreate.get()) {
                updateStatus();
            }
        }

        @Override
        public void onFileChange(File file) {
            onFileCreate(file);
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
        var libraryTab = activeLibrary;
        try {
            var preview = runFileTask(Localization.lang("Preview"), () -> {
                var batch = LatexCitationKeyBatch.create(root, paths, oldKey, newKey);
                return new RenamePreview(batch, changedLines(batch));
            });
            var batch = preview.batch();
            if (batch.previews().isEmpty()) {
                dialogService.showInformationDialogAndWait(
                        Localization.lang("Preview"),
                        Localization.lang("No changes found."));
                return;
            }
            if (!showPreview(preview, oldKey, newKey)) {
                return;
            }
            if (libraryTab != activeLibrary || entry != currentEntry || database != currentDatabaseContext.getDatabase()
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
            runFileTask(Localization.lang("Saving"), () -> {
                batch.save();
                return null;
            });
            entry.setCitationKey(newKey).ifPresent(change ->
                    libraryTab.getUndoManager().addEdit(new org.jabref.model.undo.UndoableFieldChange(change)));
            if (entry == currentEntry && libraryTab == activeLibrary) {
                citationList.setAll(matching(latexFiles.getCitations().entries(), newKey));
                updateStatus();
            }
        } catch (IOException exception) {
            dialogService.showErrorDialogAndWait(exception);
        }
    }

    private record RenamePreview(LatexCitationKeyBatch batch, List<String> lines) {
    }

    static List<String> changedLines(LatexCitationKeyBatch batch) {
        List<String> rows = new ArrayList<>();
        for (var preview : batch.previews()) {
            rows.add(preview.file().toString());
            var before = preview.originalContent().lines().iterator();
            var after = preview.updatedContent().lines().iterator();
            int number = 0;
            while (before.hasNext() && after.hasNext()) {
                number++;
                String original = before.next();
                String updated = after.next();
                if (!original.equals(updated)) {
                    rows.add(number + "  - " + original);
                    rows.add("   + " + updated);
                }
            }
        }
        return rows;
    }

    private boolean showPreview(RenamePreview preview, String oldKey, String newKey) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(Localization.lang("Preview"));
        dialog.setResizable(true);
        dialog.setHeaderText(Localization.lang("Rename %0 to %1 in the open library and these %2 TeX file(s)?",
                oldKey, newKey, preview.batch().previews().size()) + "\n"
                + Localization.lang("Save the library separately. Undo only affects the library."));
        ListView<String> rows = new ListView<>(FXCollections.observableList(preview.lines()));
        rows.setPrefSize(720, 400);
        dialog.getDialogPane().setContent(rows);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.APPLY, ButtonType.CANCEL);
        return dialogService.showCustomDialogAndWait(dialog).filter(ButtonType.APPLY::equals).isPresent();
    }

    /// Keep the JavaFX event loop running but prevent edits or cancellation during a batch write.
    private <T> T runFileTask(String title, Callable<T> work) throws IOException {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        Dialog<ButtonType> progress = new Dialog<>();
        progress.setTitle(title);
        progress.setHeaderText(Localization.lang("Please wait..."));
        progress.getDialogPane().setContent(new ProgressIndicator());
        progress.setOnCloseRequest(event -> {
            if (!task.isDone()) {
                event.consume();
            }
        });
        progress.setOnShown(event -> Thread.startVirtualThread(task));
        task.setOnSucceeded(event -> progress.setResult(ButtonType.OK));
        task.setOnFailed(event -> progress.setResult(ButtonType.CLOSE));
        dialogService.showCustomDialogAndWait(progress);
        try {
            return task.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException(exception);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof IOException cause) {
                throw cause;
            }
            throw new IOException(exception.getCause());
        }
    }
}
