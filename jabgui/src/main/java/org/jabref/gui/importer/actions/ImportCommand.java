package org.jabref.gui.importer.actions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import java.util.stream.Collectors;

import javafx.stage.FileChooser;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.SimpleCommand;
import org.jabref.gui.importer.GrobidUseDialogHelper;
import org.jabref.gui.importer.ImportEntriesDialog;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.gui.util.FileFilterConverter;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.importer.ImportException;
import org.jabref.logic.importer.ImportFormatReader;
import org.jabref.logic.importer.ImportFormatReader.ImportResult;
import org.jabref.logic.importer.Importer;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.fileformat.pdf.PdfGrobidImporter;
import org.jabref.logic.importer.fileformat.pdf.PdfMergeMetadataImporter;
import org.jabref.logic.importer.util.ImportResultsMerger;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.FileUtil;
import org.jabref.model.util.FileUpdateMonitor;

import com.google.common.annotations.VisibleForTesting;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.jabref.gui.actions.ActionHelper.needsDatabase;

/// Perform an import action
public class ImportCommand extends SimpleCommand {
    private static final Logger LOGGER = LoggerFactory.getLogger(ImportCommand.class);

    public enum ImportMethod { AS_NEW, TO_EXISTING }

    private final LibraryTabContainer tabContainer;
    private final ImportMethod importMethod;

    private final DialogService dialogService;
    private final CliPreferences preferences;
    private final FileUpdateMonitor fileUpdateMonitor;
    private final TaskExecutor taskExecutor;

    public ImportCommand(LibraryTabContainer tabContainer,
                         ImportMethod importMethod,
                         CliPreferences preferences,
                         StateManager stateManager,
                         FileUpdateMonitor fileUpdateMonitor,
                         TaskExecutor taskExecutor,
                         DialogService dialogService) {
        this.tabContainer = tabContainer;
        this.importMethod = importMethod;
        this.preferences = preferences;
        this.fileUpdateMonitor = fileUpdateMonitor;
        this.taskExecutor = taskExecutor;
        this.dialogService = dialogService;

        if (importMethod == ImportMethod.TO_EXISTING) {
            this.executable.bind(needsDatabase(stateManager));
        }
    }

    @Override
    public void execute() {
        ImportFormatReader importFormatReader = new ImportFormatReader(
                preferences.getImporterPreferences(),
                preferences.getImportFormatPreferences(),
                preferences.getCitationKeyPatternPreferences(),
                fileUpdateMonitor
        );

        SortedSet<Importer> importers = importFormatReader.getImporters();

        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(FileFilterConverter.ANY_FILE)
                .addExtensionFilter(FileFilterConverter.forAllImporters(importers))
                .addExtensionFilter(FileFilterConverter.importerToExtensionFilter(importers))
                .withInitialDirectory(preferences.getImporterPreferences().getImportWorkingDirectory())
                .build();

        List<Path> selectedFiles = dialogService.showFileOpenDialogAndGetMultipleFiles(fileDialogConfiguration);

        if (selectedFiles.isEmpty()) {
            return; // User canceled or no files selected
        }

        importMultipleFiles(selectedFiles, importers, fileDialogConfiguration.getSelectedExtensionFilter());
    }

    private void importMultipleFiles(List<Path> files, SortedSet<Importer> importers, FileChooser.ExtensionFilter selectedExtensionFilter) {
        List<Path> nonExistentFiles = files.stream()
                                           .filter(file -> !Files.exists(file))
                                           .toList();
        if (!nonExistentFiles.isEmpty()) {
            String fileNames = nonExistentFiles.stream()
                                               .map(path -> path.getFileName().toString())
                                               .collect(Collectors.joining(", "));
            dialogService.showErrorDialogAndWait(
                    Localization.lang("Import"),
                    Localization.lang("File(s) %0 not found.", fileNames));
            return;
        }

        Optional<Importer> format;
        boolean isGeneralFilter = selectedExtensionFilter == FileFilterConverter.ANY_FILE
                || "Available import formats".equals(selectedExtensionFilter.getDescription());

        if (!isGeneralFilter) {
            // User picked a specific format
            format = FileFilterConverter.getImporter(selectedExtensionFilter, importers);
        } else if (files.size() == 1) {
            // Infer if only one file and no specific filter
            selectedExtensionFilter = FileFilterConverter.determineExtensionFilter(files.getFirst());
            format = FileFilterConverter.getImporter(selectedExtensionFilter, importers);
        } else {
            format = Optional.empty();
        }

        BackgroundTask<ParserResult> task;
        task = BackgroundTask.wrap(() -> doImport(files, format.orElse(null)));

        LibraryTab tab = tabContainer.getCurrentLibraryTab();

        // If there is no open library tab, we fall back to importing as new
        // This prevents a crash in case the user selects "Import into current library"
        // while no library is currently open.
        if (importMethod == ImportMethod.AS_NEW || tab == null) {
            task.onSuccess(parserResult -> {
                    tabContainer.addTab(parserResult.getDatabaseContext(), true);
                    dialogService.notify(Localization.lang("%0 entry(s) imported", parserResult.getDatabase().getEntries().size()));
                })
                .onFailure(ex -> {
                    LOGGER.error("Error importing", ex);
                    dialogService.notify(Localization.lang("Error from import: %0", ex.getLocalizedMessage()));
                })
                .executeWith(taskExecutor);
        } else {
            ImportEntriesDialog dialog = new ImportEntriesDialog(tab.getBibDatabaseContext(), task);
            dialog.setTitle(Localization.lang("Import"));
            dialogService.showCustomDialogAndWait(dialog);
        }

        // Set last working dir for import
        preferences.getImporterPreferences().setImportWorkingDirectory(files.getLast().getParent());
    }

    /// @throws IOException of a specified importer
    @VisibleForTesting
    @NullMarked
    ParserResult doImport(List<Path> files, @Nullable Importer importFormat) throws IOException {
        Optional<Importer> importer = Optional.ofNullable(importFormat);

        ImportFormatReader importFormatReader = new ImportFormatReader(
                preferences.getImporterPreferences(),
                preferences.getImportFormatPreferences(),
                preferences.getCitationKeyPatternPreferences(),
                fileUpdateMonitor
        );

        List<@Nullable ImportResult> imports = new ArrayList<>();

        // We import all files and collect their results
        for (Path filename : files) {
            try {
                if (importer.isEmpty()) {
                    // Unknown format
                    UiTaskExecutor.runAndWaitInJavaFXThread(() -> {
                        if (FileUtil.isPDFFile(filename) && GrobidUseDialogHelper.showAndWaitIfUserIsUndecided(dialogService, preferences.getGrobidPreferences())) {
                            importFormatReader.reset();
                        }
                        dialogService.notify(Localization.lang("Importing file %0 as unknown format", filename.getFileName().toString()));
                    });
                    // This import method never throws an IOException
                    imports.add(importFormatReader.importWithAutoDetection(filename));
                } else {
                    UiTaskExecutor.runAndWaitInJavaFXThread(() -> {
                        if (((importer.get() instanceof PdfGrobidImporter) || (importer.get() instanceof PdfMergeMetadataImporter))
                                && GrobidUseDialogHelper.showAndWaitIfUserIsUndecided(dialogService, preferences.getGrobidPreferences())) {
                            importFormatReader.reset();
                        }
                        dialogService.notify(Localization.lang("Importing in %0 format", importer.get().getName()) + "...");
                    });
                    // Specific importer
                    ParserResult pr = importer.get().importDatabase(filename);
                    if (pr.isInvalid()) {
                        throw new ImportException(filename.getFileName() + ": " + pr.getErrorMessage());
                    }
                    imports.add(new ImportResult(importer.get().getName(), pr));
                }
            } catch (ImportException ex) {
                LOGGER.warn("Could not import file {}", filename, ex);
                // Keep warning numbers aligned with the original file selection.
                imports.add(null);
                UiTaskExecutor.runAndWaitInJavaFXThread(
                        () -> dialogService.showWarningDialogAndWait(
                                Localization.lang("Import error"),
                                Localization.lang("Please check your library file for wrong syntax.")
                                        + "\n\n"
                                        + ex.getLocalizedMessage()));
            }
        }

        if (imports.stream().allMatch(Objects::isNull)) {
            throw new IOException(Localization.lang("No entries found. Please make sure you are using the correct import filter."));
        }

        return ImportResultsMerger.mergeImportResults(imports, preferences.getBibEntryPreferences().getKeywordSeparator(), preferences.getOwnerPreferences(), preferences.getTimestampPreferences());
    }
}
