package org.jabref.gui.externalfiles;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import javafx.application.Platform;
import javafx.scene.input.TransferMode;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.duplicationFinder.DuplicateResolverDialog;
import org.jabref.gui.fieldeditors.LinkedFileViewModel;
import org.jabref.gui.importer.actions.AddGroupImportEntriesAction;
import org.jabref.gui.libraryproperties.constants.ConstantsItemModel;
import org.jabref.gui.mergeentries.multiwaymerge.MultiMergeEntriesView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.DragDrop;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.citationkeypattern.CitationKeyGenerator;
import org.jabref.logic.database.DuplicateCheck;
import org.jabref.logic.externalfiles.ExternalFilesContentImporter;
import org.jabref.logic.externalfiles.LinkedFileTransferHelper;
import org.jabref.logic.importer.CompositeIdFetcher;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.importer.ImportCleanup;
import org.jabref.logic.importer.ImportException;
import org.jabref.logic.importer.ImportFormatReader;
import org.jabref.logic.importer.ImportFormatReader.ImportResult;
import org.jabref.logic.importer.ParseException;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.fileformat.BibtexParser;
import org.jabref.logic.importer.fileformat.pdf.PdfMergeMetadataImporter;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.net.URLDownload;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.undo.UndoSuspension;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.URLUtil;
import org.jabref.logic.util.UpdateField;
import org.jabref.logic.util.io.FileUtil;
import org.jabref.model.TransferInformation;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.KeyCollisionException;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupEntryChanger;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.undo.UndoableInsertEntries;
import org.jabref.model.undo.UndoableRemoveEntries;
import org.jabref.model.util.FileUpdateMonitor;
import org.jabref.model.util.OptionalUtil;

import com.airhacks.afterburner.injection.Injector;
import com.google.common.annotations.VisibleForTesting;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.jabref.gui.duplicationFinder.DuplicateResolverDialog.DuplicateResolverResult.BREAK;
import static org.jabref.gui.externalfiles.ImportFilesResultItemViewModel.Status.FAILURE;
import static org.jabref.gui.externalfiles.ImportFilesResultItemViewModel.Status.SUCCESS;
import static org.jabref.gui.externalfiles.ImportFilesResultItemViewModel.Status.WARNING;

// TODO: Much of this code seems to be logic (and not UI)
public class ImportHandler {

    @NullMarked
    enum KeyGenerationPolicy {
        RESPECT_IMPORT_PREFERENCE,
        PRESERVE_EXPLICIT_KEYS
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(ImportHandler.class);

    private static final String FILENAME_FALLBACK = "downloaded.pdf";
    private static final Set<String> EXCLUDED_CENTER_DROP_EXTENSIONS = Set.of("pdf", "txt", "xml", "yml", "yaml");

    @NullMarked
    private record PendingPdfTransfer(Path source, String entryId, String originalLink, int resultIndex) {
    }

    private final BibDatabaseContext targetBibDatabaseContext;
    private final GuiPreferences preferences;
    private final FileUpdateMonitor fileUpdateMonitor;
    private final ExternalFilesEntryLinker fileLinker;
    private final ExternalFilesContentImporter contentImporter;
    private final ImportFormatReader importFormatReader;
    private final UndoManager undoManager;
    private final StateManager stateManager;
    private final DialogService dialogService;
    private final TaskExecutor taskExecutor;
    private final NativeDesktop nativeDesktop;
    private final FilePreferences filePreferences;
    private Optional<Boolean> downloadLinkedFilesOverride = Optional.empty();
    private final Deque<DuplicateDecisionRequest> duplicateDecisionRequests = new ArrayDeque<>();
    private boolean duplicateDecisionDialogInProgress;
    private DuplicateResolverDialog.DuplicateResolverResult rememberedBatchDuplicateDecision = BREAK;

    private record DuplicateDecisionRequest(BibEntry originalEntry,
                                            BibEntry duplicateEntry,
                                            DuplicateResolverDialog.DuplicateResolverResult decision,
                                            CompletableFuture<DuplicateDecisionResult> result,
                                            KeyGenerationPolicy keyGenerationPolicy) {
        private DuplicateDecisionRequest(BibEntry originalEntry,
                                         BibEntry duplicateEntry,
                                         DuplicateResolverDialog.DuplicateResolverResult decision,
                                         KeyGenerationPolicy keyGenerationPolicy) {
            this(originalEntry, duplicateEntry, decision, new CompletableFuture<>(), keyGenerationPolicy);
        }
    }

    public ImportHandler(BibDatabaseContext targetBibDatabaseContext,
                         GuiPreferences preferences,
                         FileUpdateMonitor fileupdateMonitor,
                         UndoManager undoManager,
                         StateManager stateManager,
                         DialogService dialogService,
                         TaskExecutor taskExecutor,
                         NativeDesktop nativeDesktop) {
        this.targetBibDatabaseContext = targetBibDatabaseContext;
        this.preferences = preferences;
        this.fileUpdateMonitor = fileupdateMonitor;
        this.stateManager = stateManager;
        this.dialogService = dialogService;
        this.taskExecutor = taskExecutor;
        this.nativeDesktop = nativeDesktop;

        this.filePreferences = preferences.getFilePreferences();

        this.fileLinker = new ExternalFilesEntryLinker(preferences.getExternalApplicationsPreferences(), filePreferences, dialogService, stateManager);
        this.contentImporter = new ExternalFilesContentImporter(preferences.getImportFormatPreferences());
        this.importFormatReader = new ImportFormatReader(
                preferences.getImporterPreferences(),
                preferences.getImportFormatPreferences(),
                preferences.getCitationKeyPatternPreferences(),
                fileupdateMonitor);
        this.undoManager = undoManager;
    }

    public ExternalFilesEntryLinker getFileLinker() {
        return fileLinker;
    }

    /// Checks whether the given file should be imported as bibliographic entries rather than attached as a file to an existing entry.
    /// Excludes PDFs and generic document/data file extensions (.txt, .xml, .yml, .yaml) which are intended to be attached as files.
    public boolean canImportAsBibEntry(Path file) {
        String extension = FileUtil.getFileExtension(file).orElse("").toLowerCase(Locale.ROOT);
        if (EXCLUDED_CENTER_DROP_EXTENSIONS.contains(extension)) {
            return false;
        }
        return FileUtil.isBibFile(file) || importFormatReader.hasImporterForFile(file);
    }

    public BackgroundTask<List<ImportFilesResultItemViewModel>> importFilesInBackground(final List<Path> files, TransferMode transferMode) {
        // TODO: Make a utility class out of this. Package: org.jabref.logic.externalfiles.
        List<GroupTreeNode> selectedGroups = List.copyOf(stateManager.getSelectedGroups(targetBibDatabaseContext));
        return new BackgroundTask<>() {
            private final List<ImportFilesResultItemViewModel> results = new ArrayList<>();

            @Override
            public List<ImportFilesResultItemViewModel> call() throws ExecutionException {
                String name = Localization.lang("Import entries");
                List<PendingPdfTransfer> pendingPdfTransfers = new ArrayList<>();
                try (UndoSuspension suspended = undoManager.suspendUndo(name)) {
                    return importFiles(files, transferMode, undoManager.groupEdits(name), pendingPdfTransfers);
                } finally {
                    pendingPdfTransfers.forEach(transfer -> AutoRenameFileOnEntryChange.resumeAfterPendingTransfer(transfer.entryId()));
                }
            }

            // [impl->req~import.progressive-file-entries~1]
            private List<ImportFilesResultItemViewModel> importFiles(List<Path> files, TransferMode transferMode, Consumer<Runnable> recordEdits,
                                                                     List<PendingPdfTransfer> pendingPdfTransfers) throws ExecutionException {
                List<BibEntry> entriesToDownload = new ArrayList<>();
                Map<String, BibEntry> generatedKeys = new HashMap<>();
                int counter = 0;
                for (final Path file : files) {
                    final List<BibEntry> entriesToAdd = new ArrayList<>();
                    Set<String> entriesWithGeneratedKeys = new HashSet<>();

                    if (isCancelled()) {
                        break;
                    }

                    int currentFile = ++counter;
                    int resultIndex = results.size();
                    UiTaskExecutor.runInJavaFXThread(() -> {
                        setTitle(Localization.lang("Importing files into %1 | %2 of %0 file(s) processed.",
                                files.size(),
                                targetBibDatabaseContext.getDatabasePath().map(path -> path.getFileName().toString()).orElse(Localization.lang("untitled")),
                                currentFile));
                        updateMessage(Localization.lang("Processing \"%0\"...", FileUtil.shortenFileName(file.getFileName().toString(), 68)));
                        updateProgress(currentFile, files.size());
                        showToUser(true);
                    });

                    try {
                        if (FileUtil.isPDFFile(file)) {
                            final List<BibEntry> pdfEntriesInFile;
                            Optional<String> pdfWarning = Optional.empty();

                            // Details: See ADR-0043
                            if (files.size() == 1) {
                                pdfEntriesInFile = new ArrayList<>(1);
                                UiTaskExecutor.runAndWaitInJavaFXThread(() -> {
                                    showPdfMergeDialog(file).ifPresent(pdfEntriesInFile::add);
                                });
                                if (pdfEntriesInFile.isEmpty()) {
                                    continue;
                                }
                            } else {
                                ParserResult pdfImporterResult = contentImporter.importPDFContent(file, targetBibDatabaseContext, filePreferences);
                                pdfEntriesInFile = pdfImporterResult.getDatabase().getEntries();
                                if (pdfImporterResult.hasWarnings()) {
                                    pdfWarning = Optional.of(pdfImporterResult.getErrorMessage());
                                }
                            }

                            if (pdfEntriesInFile.isEmpty()) {
                                entriesToAdd.add(createEmptyEntryWithLink(file));
                                String message = Localization.lang("No BibTeX data was found. An empty entry was created with a file link.");
                                addResultToList(file, false, pdfWarning.map(warning -> Localization.lang("%0: %1", message, warning)).orElse(message));
                            } else {
                                rememberEntriesNeedingKeys(pdfEntriesInFile, entriesWithGeneratedKeys);
                                generateKeys(pdfEntriesInFile, KeyGenerationPolicy.RESPECT_IMPORT_PREFERENCE);
                                pdfEntriesInFile.forEach(entry -> {
                                    if (entry.getFiles().size() > 1) {
                                        LOGGER.warn("Entry has more than one file attached. This is not supported.");
                                        LOGGER.warn("Entry's files: {}", entry.getFiles());
                                    }
                                    entry.clearField(StandardField.FILE);
                                    boolean hasTargetFileDirectory = targetBibDatabaseContext.getFirstExistingFileDir(filePreferences).isPresent();
                                    // A later file can claim a generated key. Use the final key for the file path.
                                    if (hasTargetFileDirectory && (transferMode != TransferMode.LINK) && (currentFile < files.size())
                                            && entriesWithGeneratedKeys.contains(entry.getId())) {
                                        LinkedFile sourceLink = new LinkedFile("", file.toAbsolutePath(), StandardFileType.PDF.getName());
                                        AutoRenameFileOnEntryChange.suspendForPendingTransfer(entry.getId());
                                        pendingPdfTransfers.add(new PendingPdfTransfer(file, entry.getId(), sourceLink.getLink(), resultIndex));
                                        entry.addFile(sourceLink);
                                    } else if (!hasTargetFileDirectory) {
                                        fileLinker.linkFilesToEntry(entry, List.of(file));
                                    } else {
                                        DragDrop.handleDropOfFiles(List.of(file), transferMode, fileLinker, entry);
                                    }
                                });
                                entriesToAdd.addAll(pdfEntriesInFile);
                                pdfWarning.ifPresentOrElse(
                                        warning -> addResultToList(file, WARNING, Localization.lang("File was imported as %0, but warnings were reported: %1", "PDF", warning)),
                                        () -> addResultToList(file, true, Localization.lang("File was successfully imported as a new entry")));
                            }
                        } else if (FileUtil.isBibFile(file)) {
                            ParserResult bibtexParserResult = contentImporter.importFromBibFile(file, fileUpdateMonitor);
                            List<BibEntry> entries = bibtexParserResult.getDatabaseContext().getEntries();
                            entriesToAdd.addAll(entries);
                            boolean success = !bibtexParserResult.hasWarnings();
                            String message;
                            if (success) {
                                message = Localization.lang("Bib entry was successfully imported");
                            } else {
                                message = entries.isEmpty()
                                          ? bibtexParserResult.getErrorMessage()
                                          : Localization.lang("File was imported as %0, but warnings were reported: %1", "BibTeX", bibtexParserResult.getErrorMessage());
                            }
                            addResultToList(file, success ? SUCCESS : entries.isEmpty() ? FAILURE : WARNING, message);
                        } else if (!importFormatReader.hasImporterForFile(file)) {
                            entriesToAdd.add(createEmptyEntryWithLink(file));
                            addResultToList(file, false, Localization.lang("Could not auto-detect file format. An empty entry was created with file link."));
                        } else {
                            try {
                                ImportResult importResult = ImportHandler.this.importFormatReader.importWithAutoDetection(file);
                                AutoDetectionImportOutcome importOutcome = createAutoDetectionImportOutcome(file, importResult);
                                entriesToAdd.addAll(importOutcome.entriesToAdd());
                                addResultToList(file, importOutcome.status(), importOutcome.message());
                            } catch (ImportException e) {
                                LOGGER.warn("Could not import file {} using auto-detection", file, e);
                                entriesToAdd.add(createEmptyEntryWithLink(file));
                                addResultToList(file, false, Localization.lang("Could not auto-detect file format. An empty entry was created with file link."));
                            }
                        }
                    } catch (IOException | IllegalCharsetNameException | UnsupportedCharsetException ex) {
                        LOGGER.error("Error importing", ex);
                        addResultToList(file, false, Localization.lang("Error from import: %0", ex.getLocalizedMessage()));

                        UiTaskExecutor.runInJavaFXThread(() -> updateMessage(Localization.lang("Error")));
                    }
                    if (!entriesToAdd.isEmpty()) {
                        try {
                            UiTaskExecutor.runAndWaitInJavaFXThreadWithFailurePropagation(
                                    () -> recordEdits.accept(() -> insertDroppedEntries(entriesToAdd, entriesWithGeneratedKeys, generatedKeys, selectedGroups)));
                            entriesToDownload.addAll(entriesToAdd);
                        } catch (ExecutionException e) {
                            if (e.getCause() instanceof Error) {
                                throw e;
                            }
                            LOGGER.error("Could not insert entries from {}", file, e);
                            results.removeLast();
                            addResultToList(file, FAILURE, Localization.lang("Error from import: %0", e.getCause().getLocalizedMessage()));
                        }
                    }
                }
                if (!pendingPdfTransfers.isEmpty()) {
                    completePdfTransfers(pendingPdfTransfers, transferMode, this::warnAboutFailedPdfTransfer);
                    pendingPdfTransfers.clear();
                }
                // A download can record an edit as soon as it finishes, splitting the import's undo step.
                if (!entriesToDownload.isEmpty()) {
                    UiTaskExecutor.runAndWaitInJavaFXThreadWithFailurePropagation(
                            () -> entriesToDownload.stream()
                                                   .map(BibEntry::getId)
                                                   .flatMap(id -> targetBibDatabaseContext.getDatabase().getEntryById(id).stream())
                                                   .forEach(ImportHandler.this::downloadLinkedFiles));
                }
                return results;
            }

            private void addResultToList(Path newFile, boolean success, String logMessage) {
                addResultToList(newFile, success ? SUCCESS : FAILURE, logMessage);
            }

            private void warnAboutFailedPdfTransfer(PendingPdfTransfer transfer) {
                ImportFilesResultItemViewModel result = results.get(transfer.resultIndex());
                String warning = Localization.lang("Could not complete the PDF transfer. Check the file link.");
                String message = result.status() == SUCCESS ? warning : Localization.lang("%0: %1", result.message().get(), warning);
                ImportFilesResultItemViewModel.Status status = result.status() == FAILURE ? FAILURE : WARNING;
                results.set(transfer.resultIndex(), new ImportFilesResultItemViewModel(transfer.source(), status, message));
            }

            private void addResultToList(Path file, ImportFilesResultItemViewModel.Status status, String message) {
                if (status != SUCCESS) {
                    LOGGER.warn("Import diagnostics for {}: {}", file, message);
                }
                results.add(new ImportFilesResultItemViewModel(file, status, message));
            }
        };
    }

    /// Completes PDF transfers deferred while importing entries with generated citation keys.
    /// Uses the target database context so transferred files are linked relative to the library receiving the entries.
    ///
    /// @param transfers    deferred PDF transfers to complete
    /// @param transferMode determines how each source file is transferred
    /// @param onFailure    records a warning for a source file whose transfer failed
    /// @throws ExecutionException if the JavaFX callback fails with an [Error]
    private void completePdfTransfers(List<PendingPdfTransfer> transfers, TransferMode transferMode,
                                      Consumer<PendingPdfTransfer> onFailure) throws ExecutionException {
        BibDatabase database = targetBibDatabaseContext.getDatabase();
        ExternalFilesEntryLinker targetLinker = new ExternalFilesEntryLinker(
                preferences.getExternalApplicationsPreferences(), filePreferences, dialogService, () -> targetBibDatabaseContext);
        Set<Integer> reportedFailures = new HashSet<>();
        for (PendingPdfTransfer transfer : transfers) {
            boolean completed;
            try {
                completed = completePdfTransfer(database, transfer, transferMode, targetLinker);
            } catch (ExecutionException e) {
                if (e.getCause() instanceof Error) {
                    throw e;
                }
                LOGGER.error("Could not complete PDF transfer for {}", transfer.source(), e);
                completed = false;
            } finally {
                AutoRenameFileOnEntryChange.resumeAfterPendingTransfer(transfer.entryId());
            }
            if (!completed && reportedFailures.add(transfer.resultIndex())) {
                onFailure.accept(transfer);
            }
        }
    }

    private boolean completePdfTransfer(BibDatabase database, PendingPdfTransfer transfer, TransferMode transferMode,
                                        ExternalFilesEntryLinker targetLinker) throws ExecutionException {
        List<BibEntry> fileMetadata = new ArrayList<>(1);
        UiTaskExecutor.runAndWaitInJavaFXThreadWithFailurePropagation(
                () -> database.getEntryById(transfer.entryId())
                              .filter(entry -> entry.getFiles().stream().anyMatch(file -> file.getLink().equals(transfer.originalLink())))
                              .ifPresent(entry -> {
                                  AutoRenameFileOnEntryChange.markTransferSnapshotTaken(transfer.entryId());
                                  fileMetadata.add(new BibEntry(entry));
                              }));
        if (fileMetadata.isEmpty()) {
            return true;
        }

        BibEntry detachedEntry = fileMetadata.getFirst();
        detachedEntry.clearField(StandardField.FILE);
        LinkedFile transferredFile = new LinkedFile("", transfer.originalLink(), StandardFileType.PDF.getName());
        if (!targetLinker.copyOrMoveFile(detachedEntry, transferredFile, transferMode == TransferMode.MOVE)) {
            return false;
        }

        UiTaskExecutor.runAndWaitInJavaFXThreadWithFailurePropagation(() -> {
            try {
                database.getEntryById(transfer.entryId())
                        .ifPresent(entry -> updateTransferredPdfLink(entry, transfer.originalLink(), transferredFile.getLink()));
            } finally {
                AutoRenameFileOnEntryChange.resumeAfterPendingTransfer(transfer.entryId());
            }
        });
        return true;
    }

    private void updateTransferredPdfLink(BibEntry entry, String originalLink, String destinationLink) {
        if (originalLink.equals(destinationLink)) {
            return;
        }
        List<LinkedFile> files = entry.getFiles();
        for (LinkedFile file : files) {
            if (file.getLink().equals(originalLink)) {
                file.setLink(destinationLink);
                // The insertion already retains this entry for redo. A separate edit would
                // restore the source link on undo even though a MOVE has removed the source.
                entry.setFiles(files);
                if (AutoRenameFileOnEntryChange.reconcileTransferredFile(entry, file, targetBibDatabaseContext, filePreferences)) {
                    entry.setFiles(files);
                }
                return;
            }
        }
    }

    Optional<BibEntry> showPdfMergeDialog(Path file) {
        MultiMergeEntriesView dialog = PdfMergeDialog.createMergeDialog(file, preferences, taskExecutor);
        return dialogService.showCustomDialogAndWait(dialog);
    }

    /// Imports dropped files in the background and reports any import warnings or task failure.
    ///
    /// @param files        files to import into the target library
    /// @param transferMode how linked files should be handled during import
    public void importDroppedFiles(List<Path> files, TransferMode transferMode) {
        importFilesInBackground(files, transferMode)
                .onSuccess(this::showImportErrors)
                .onFailure(this::showImportFailure)
                .failureShownByCaller(true)
                .executeWith(taskExecutor);
    }

    /// Shows a warning listing the files with import diagnostics, if any.
    // [impl->req~import.dropped-file-diagnostics~1]
    public void showImportErrors(List<ImportFilesResultItemViewModel> results) {
        List<ImportFilesResultItemViewModel> errors = results.stream().filter(result -> result.status() != SUCCESS).toList();
        if (errors.isEmpty()) {
            return;
        }
        boolean hasBibFile = errors.stream().anyMatch(result -> FileUtil.isBibFile(Path.of(result.file().get())));
        String guidance = hasBibFile
                          ? Localization.lang("Check the syntax and encoding of the BibTeX file and correct any errors.")
                          : Localization.lang("Check the affected files and correct any errors.");
        StringJoiner files = new StringJoiner("\n");
        errors.stream().limit(5).forEach(result -> files.add(FileUtil.shortenFileName(Path.of(result.file().get()).getFileName().toString(), 60)));
        StringJoiner paragraphs = new StringJoiner("\n\n");
        paragraphs.add(guidance);
        paragraphs.add(files.toString());
        if (errors.size() > 5) {
            paragraphs.add(Localization.lang("Additional files are listed in the event log."));
        }
        paragraphs.add(Localization.lang("See the event log for details. Some entries may have been imported."));
        dialogService.showWarningDialogAndWait(Localization.lang("Import warnings"), paragraphs.toString());
    }

    /// Logs an unexpected import task failure and shows its details to the user.
    ///
    /// @param exception failure raised by the import task
    public void showImportFailure(Exception exception) {
        LOGGER.error("Error importing dropped files", exception);
        dialogService.showErrorDialogAndWait(Localization.lang("Import error"), exception);
    }

    private BibEntry createEmptyEntryWithLink(Path file) {
        BibEntry entry = new BibEntry();
        entry.setField(StandardField.TITLE, file.getFileName().toString());
        fileLinker.linkFilesToEntry(entry, List.of(file));
        return entry;
    }

    AutoDetectionImportOutcome createAutoDetectionImportOutcome(Path file, ImportResult importResult) {
        List<BibEntry> importedEntries = importResult.parserResult().getDatabase().getEntries();
        if (importResult.parserResult().hasWarnings()) {
            String warningMessage = Localization.lang("File was imported as %0, but warnings were reported: %1",
                    importResult.format(),
                    importResult.parserResult().getErrorMessage());
            if (importedEntries.isEmpty()) {
                return new AutoDetectionImportOutcome(
                        List.of(createEmptyEntryWithLink(file)),
                        FAILURE,
                        Localization.lang("No importable data was found in %0. An empty entry was created with file link. %1",
                                importResult.format(), importResult.parserResult().getErrorMessage()));
            }
            return new AutoDetectionImportOutcome(importedEntries, WARNING, warningMessage);
        }

        if (importedEntries.isEmpty()) {
            return new AutoDetectionImportOutcome(
                    List.of(createEmptyEntryWithLink(file)),
                    FAILURE,
                    Localization.lang("No importable data was found in %0. An empty entry was created with file link.", importResult.format()));
        }

        return new AutoDetectionImportOutcome(
                importedEntries,
                SUCCESS,
                Localization.lang("File was successfully imported as %0", importResult.format()));
    }

    record AutoDetectionImportOutcome(List<BibEntry> entriesToAdd, ImportFilesResultItemViewModel.Status status, String message) {
    }

    /// Cleans up the given entries and adds them to the library.
    ///
    /// Actions include generating a citation key if configured
    public void importEntries(List<BibEntry> entries) {
        cleanAndInsertEntries(entries, Optional.empty());
        entries.forEach(this::downloadLinkedFiles);
    }

    private void cleanAndInsertEntries(List<BibEntry> entries, Optional<List<GroupTreeNode>> capturedGroups) {
        ImportCleanup cleanup = ImportCleanup.targeting(targetBibDatabaseContext.getMode(), preferences.getFieldPreferences());
        cleanup.doPostCleanup(entries);
        insertCleanedEntries(entries, KeyGenerationPolicy.RESPECT_IMPORT_PREFERENCE, Set.of(), capturedGroups);
    }

    private void rememberEntriesNeedingKeys(List<BibEntry> entries, Set<String> entriesWithGeneratedKeys) {
        boolean regenerateKeys = preferences.getImporterPreferences().shouldGenerateNewKeyOnImport();
        for (BibEntry entry : entries) {
            if (regenerateKeys || entry.getCitationKey().isEmpty()) {
                entriesWithGeneratedKeys.add(entry.getId());
            }
        }
    }

    private void insertDroppedEntries(List<BibEntry> entries, Set<String> entriesWithGeneratedKeys, Map<String, BibEntry> generatedKeys, List<GroupTreeNode> selectedGroups) {
        rememberEntriesNeedingKeys(entries, entriesWithGeneratedKeys);
        cleanAndInsertEntries(entries, Optional.of(selectedGroups));

        for (BibEntry entry : entries) {
            if (entriesWithGeneratedKeys.contains(entry.getId())) {
                rememberGeneratedKey(entry, generatedKeys);
            } else {
                entry.getCitationKey().ifPresent(key -> resolveGeneratedKeyCollision(key, generatedKeys));
            }
        }
    }

    private void rememberGeneratedKey(BibEntry entry, Map<String, BibEntry> generatedKeys) {
        entry.getCitationKey().ifPresent(key -> generatedKeys.put(key, entry));
    }

    private void resolveGeneratedKeyCollision(String explicitKey, Map<String, BibEntry> generatedKeys) {
        Optional.ofNullable(generatedKeys.remove(explicitKey))
                .filter(entry -> stillOwnsGeneratedKey(entry, explicitKey))
                .ifPresent(entry -> undoManager.addEdit(Localization.lang("Import entries"), edit -> {
                    edit.addEdit(createCitationKeyGenerator().generateAndSetKey(entry));
                    rememberGeneratedKey(entry, generatedKeys);
                }));
    }

    private boolean stillOwnsGeneratedKey(BibEntry entry, String key) {
        return entry.getCitationKey().equals(Optional.of(key))
                && targetBibDatabaseContext.getDatabase().getEntryById(entry.getId())
                                           .filter(current -> current == entry)
                                           .isPresent();
    }

    /// Adds already cleaned entries to the library, as one undo step.
    ///
    /// The step is opened here rather than left to the caller, because this is where the entries
    /// reach the library: a caller that forgot would insert entries the journal knows nothing
    /// about, which is a library that says it needs no saving. The group assignment this sets off
    /// joins the same step, so taking the import back takes the assignments with it.
    // [impl->req~logic.undo.entry-insert-recorded~1]
    public void importCleanedEntries(@Nullable TransferInformation transferInformation, List<BibEntry> entries) {
        importCleanedEntries(transferInformation, entries, KeyGenerationPolicy.RESPECT_IMPORT_PREFERENCE);
    }

    private void importCleanedEntries(@Nullable TransferInformation transferInformation, List<BibEntry> entries, KeyGenerationPolicy keyGenerationPolicy) {
        importCleanedEntries(transferInformation, entries, keyGenerationPolicy, Set.of());
    }

    private void importCleanedEntries(@Nullable TransferInformation transferInformation, List<BibEntry> entries, KeyGenerationPolicy keyGenerationPolicy, Set<String> reservedCitationKeys) {
        insertCleanedEntries(entries, keyGenerationPolicy, reservedCitationKeys, Optional.empty());

        // TODO: Should only be done if NOT copied from other library
        entries.forEach(this::downloadLinkedFiles);
    }

    private void insertCleanedEntries(List<BibEntry> entries, KeyGenerationPolicy keyGenerationPolicy, Set<String> reservedCitationKeys, Optional<List<GroupTreeNode>> capturedGroups) {
        if (entries.isEmpty()) {
            // An import that collected nothing - cancelled, or every file failed - is not a step,
            // and must not report the library as changed.
            return;
        }
        undoManager.addEdit(Localization.lang("Import entries"), edit -> {
            BibDatabase database = targetBibDatabaseContext.getDatabase();
            EntriesEventSource source = capturedGroups.isPresent() ? EntriesEventSource.LOCAL_FILE_IMPORT : EntriesEventSource.LOCAL;
            database.insertEntries(entries, source);
            edit.addEdit(new UndoableInsertEntries(database, entries, source));
            generateKeys(entries, keyGenerationPolicy, reservedCitationKeys);
            setAutomaticFields(entries);
            addToGroups(entries, capturedGroups.orElseGet(() -> stateManager.getSelectedGroups(targetBibDatabaseContext)));
            addToImportEntriesGroup(entries);
        });
    }

    public void importEntryWithDuplicateCheck(@Nullable TransferInformation transferInformation, BibEntry entry) {
        importEntryWithDuplicateCheck(transferInformation, entry, BREAK, new EntryImportHandlerTracker(stateManager, targetBibDatabaseContext), KeyGenerationPolicy.RESPECT_IMPORT_PREFERENCE);
    }

    /// Imports an entry into the database with duplicate checking and handling.
    /// Creates a copy of the entry for processing - the original entry parameter is not modified.
    /// The copied entry may be modified during cleanup and duplicate handling.
    ///
    /// @param entry    the entry to import (original will not be modified)
    /// @param decision the duplicate resolution strategy to apply
    /// @param tracker  tracks the import status of the entry
    private CompletableFuture<Void> importEntryWithDuplicateCheck(@Nullable TransferInformation transferInformation, BibEntry entry, DuplicateResolverDialog.DuplicateResolverResult decision, EntryImportHandlerTracker tracker, KeyGenerationPolicy keyGenerationPolicy) {
        return importEntryWithDuplicateCheck(transferInformation, entry, decision, tracker, keyGenerationPolicy, Set.of());
    }

    private CompletableFuture<Void> importEntryWithDuplicateCheck(@Nullable TransferInformation transferInformation, BibEntry entry, DuplicateResolverDialog.DuplicateResolverResult decision, EntryImportHandlerTracker tracker, KeyGenerationPolicy keyGenerationPolicy, Set<String> reservedCitationKeys) {
        Optional<String> documentKey = keyGenerationPolicy == KeyGenerationPolicy.PRESERVE_EXPLICIT_KEYS ? entry.getCitationKey() : Optional.empty();
        return CompletableFuture.completedFuture(entry)
                                .thenApply(source -> cleanUpEntry(new BibEntry(source)))
                                .thenCompose(entryToInsert -> executeImportTask(BackgroundTask.wrap(() -> findDuplicate(entryToInsert)))
                                        .thenCompose(existingDuplicateInLibrary -> {
                                            if (existingDuplicateInLibrary.isEmpty()) {
                                                return continueImportAfterDuplicateHandling(transferInformation, entryToInsert, tracker, keyGenerationPolicy, reservedCitationKeys, documentKey);
                                            }
                                            BibEntry duplicateInLibrary = existingDuplicateInLibrary.orElseThrow();
                                            return getDuplicateDecision(entryToInsert, duplicateInLibrary, decision, keyGenerationPolicy)
                                                    .thenCompose(decisionResult -> {
                                                        if (!canPreserveCitationKeyAfterDecision(documentKey, entryToInsert, duplicateInLibrary, decisionResult, reservedCitationKeys)) {
                                                            tracker.markSkipped();
                                                            return CompletableFuture.completedFuture(null);
                                                        }
                                                        Optional<BibEntry> duplicateHandledEntry = handleDecisionResult(entryToInsert, duplicateInLibrary, decisionResult);
                                                        if (duplicateHandledEntry.isEmpty()) {
                                                            markNotImported(duplicateInLibrary, decisionResult.decision(), tracker);
                                                            return CompletableFuture.completedFuture(null);
                                                        }
                                                        return continueImportAfterDuplicateHandling(transferInformation, duplicateHandledEntry.orElseThrow(), tracker, keyGenerationPolicy, reservedCitationKeys, documentKey);
                                                    });
                                        }))
                                .exceptionally(exception -> {
                                    tracker.markSkipped();
                                    if (isImportCancelled(exception)) {
                                        LOGGER.debug("Entry import cancelled", exception);
                                    } else {
                                        LOGGER.error("Error importing entry", exception);
                                    }
                                    return null;
                                });
    }

    private boolean canPreserveCitationKeyAfterDecision(Optional<String> documentKey, BibEntry importedEntry, BibEntry existingEntry, DuplicateDecisionResult result, Set<String> reservedCitationKeys) {
        Optional<String> displacedDocumentKey = existingEntry.getCitationKey().filter(reservedCitationKeys::contains);
        return switch (result.decision()) {
            case KEEP_LEFT,
                 AUTOREMOVE_EXACT ->
                    canPreserveCitationKey(documentKey, existingEntry, Optional.of(existingEntry));
            case KEEP_RIGHT ->
                    canPreserveCitationKey(displacedDocumentKey, importedEntry, Optional.of(existingEntry))
                            && canPreserveCitationKey(documentKey, importedEntry, Optional.of(existingEntry));
            case KEEP_MERGE ->
                    canPreserveCitationKey(displacedDocumentKey, result.mergedEntry(), Optional.of(existingEntry))
                            && canPreserveCitationKey(documentKey, result.mergedEntry(), Optional.of(existingEntry));
            case KEEP_BOTH ->
                    canPreserveCitationKey(documentKey, importedEntry, Optional.empty());
            case BREAK ->
                    true;
        };
    }

    // [impl->req~import.libreoffice.unambiguous-keys~1]
    private boolean canPreserveCitationKey(Optional<String> documentKey, BibEntry resultingEntry, Optional<BibEntry> replacedOrKeptEntry) {
        if (documentKey.isEmpty()) {
            return true;
        }
        String key = documentKey.orElseThrow();
        boolean keyIsAvailable = targetBibDatabaseContext.getDatabase().getEntriesByCitationKey(key).stream()
                                                         .allMatch(owner -> replacedOrKeptEntry.filter(existing -> existing == owner).isPresent());
        if (resultingEntry.getCitationKey().filter(key::equals).isPresent() && keyIsAvailable) {
            return true;
        }
        dialogService.showWarningDialogAndWait(
                Localization.lang("Unable to import cited entries"),
                Localization.lang("The cited entry with citation key %0 was not imported because the key could not be preserved. Import into an empty library or resolve the citation key conflict before trying again. The document was not changed.", key));
        return false;
    }

    /// A task's executor future can finish before its JavaFX callback inserts the entry.
    /// Cancellation must also settle the operation, since JavaFX does not invoke the success or failure callback for it.
    private <T> CompletableFuture<T> executeImportTask(BackgroundTask<T> task) {
        CompletableFuture<T> result = new CompletableFuture<>();
        task.onSuccess(result::complete).onFailure(result::completeExceptionally);
        task.isCancelledProperty().subscribe(cancelled -> {
            if (cancelled) {
                UiTaskExecutor.runNowOrInJavaFXThread(() -> result.completeExceptionally(new CancellationException("Entry import cancelled")));
            }
        });
        task.executeWith(taskExecutor);
        return result;
    }

    private boolean isImportCancelled(Throwable exception) {
        return exception instanceof CancellationException || exception.getCause() instanceof CancellationException;
    }

    /// Reports an entry that is not imported because of its duplicate. Only some decisions keep the library's entry
    /// in its place: closing the dialog makes no statement about the entry at all.
    ///
    /// @param duplicateInLibrary the library's entry the imported entry duplicates
    /// @param decision           how the user resolved the duplicate
    /// @param tracker            tracks the import status of the entry
    private void markNotImported(BibEntry duplicateInLibrary, DuplicateResolverDialog.DuplicateResolverResult decision, EntryImportHandlerTracker tracker) {
        if (decision == DuplicateResolverDialog.DuplicateResolverResult.KEEP_LEFT || decision == DuplicateResolverDialog.DuplicateResolverResult.AUTOREMOVE_EXACT) {
            tracker.markKeptExisting(duplicateInLibrary);
        } else {
            tracker.markSkipped();
        }
    }

    private CompletableFuture<Void> continueImportAfterDuplicateHandling(@Nullable TransferInformation transferInformation, BibEntry entryForImport, EntryImportHandlerTracker tracker, KeyGenerationPolicy keyGenerationPolicy, Set<String> reservedCitationKeys, Optional<String> documentKey) {
        return executeImportTask(BackgroundTask.wrap(() -> adjustLinkedFilesForTargetIfRequired(transferInformation, entryForImport)))
                .thenApply(Optional::of)
                .exceptionallyCompose(exception -> {
                    if (isImportCancelled(exception)) {
                        return CompletableFuture.failedFuture(exception);
                    }
                    LOGGER.error("Error adjusting linked files for target", exception);
                    dialogService.notify(Localization.lang("Could not adjust linked files. The entry was imported without linked-file adjustments."));
                    return CompletableFuture.completedFuture(Optional.empty());
                })
                .thenAccept(adjustedEntry -> {
                    BibEntry entryToInsert = adjustedEntry.orElse(entryForImport);
                    if (!canPreserveCitationKey(documentKey, entryToInsert, Optional.empty())) {
                        tracker.markSkipped();
                        return;
                    }
                    importCleanedEntries(transferInformation, List.of(entryToInsert), keyGenerationPolicy, reservedCitationKeys);
                    tracker.markImported(entryToInsert);
                    // Remove source entries only once the whole move has succeeded, so a failure partway through doesn't leave already-removed entries unrecoverable
                    if (adjustedEntry.isPresent() && transferInformation != null && transferInformation.transferMode() == org.jabref.model.TransferMode.MOVE && tracker.getImportedCount() == transferInformation.sourceEntries().size()) {
                        BibDatabaseContext sourceContext = transferInformation.bibDatabaseContext();
                        BibDatabase sourceDatabase = sourceContext.getDatabase();
                        List<BibEntry> sourceEntries = transferInformation.sourceEntries();
                        sourceDatabase.removeEntries(sourceEntries);
                        // Recorded in the *source* library's journal, because that is the
                        // library it happened to: a move is two halves, and each undo stack
                        // describes its own. Without this the copy in the target could be
                        // undone while the original stayed gone.
                        stateManager.getUndoManager(sourceContext)
                                    .addEdit(new UndoableRemoveEntries(sourceDatabase, sourceEntries));
                    }
                });
    }

    /// Removes the entry that the import replaces or merges into, recording it.
    ///
    /// Its own step, because it happens well before the import it makes room for — the decision is
    /// asked of the user asynchronously. Undoing the import therefore takes the imported entry back
    /// out, and undoing once more brings the replaced entry back, rather than leaving the library
    /// without either.
    private void removeReplacedDuplicate(BibEntry duplicateEntry) {
        targetBibDatabaseContext.getDatabase().removeEntry(duplicateEntry);
        undoManager.addEdit(new UndoableRemoveEntries(targetBibDatabaseContext.getDatabase(), List.of(duplicateEntry)));
    }

    private BibEntry adjustLinkedFilesForTargetIfRequired(@Nullable TransferInformation transferInformation, BibEntry entry) {
        if (transferInformation != null) {
            LinkedFileTransferHelper.adjustLinkedFilesForTarget(filePreferences, transferInformation, targetBibDatabaseContext, entry);
        }
        return entry;
    }

    @VisibleForTesting
    BibEntry cleanUpEntry(BibEntry entry) {
        ImportCleanup cleanup = ImportCleanup.targeting(targetBibDatabaseContext.getMode(), preferences.getFieldPreferences());
        return cleanup.doPostCleanup(entry);
    }

    public Optional<BibEntry> findDuplicate(BibEntry entryToCheck) {
        // FIXME: BibEntryTypesManager needs to be passed via constructor
        return new DuplicateCheck(Injector.instantiateModelOrService(BibEntryTypesManager.class))
                .containsDuplicate(targetBibDatabaseContext.getDatabase().getEntriesSnapshot(), entryToCheck, targetBibDatabaseContext.getMode());
    }

    @VisibleForTesting
    CompletableFuture<Optional<BibEntry>> handleDuplicates(BibEntry originalEntry, BibEntry duplicateEntry, DuplicateResolverDialog.DuplicateResolverResult decision) {
        return getDuplicateDecision(originalEntry, duplicateEntry, decision)
                .thenApply(decisionResult -> handleDecisionResult(originalEntry, duplicateEntry, decisionResult));
    }

    private @NonNull Optional<BibEntry> handleDecisionResult(BibEntry originalEntry, BibEntry duplicateEntry, DuplicateDecisionResult decisionResult) {
        switch (decisionResult.decision()) {
            case KEEP_RIGHT:
                removeReplacedDuplicate(duplicateEntry);
                break;
            case KEEP_BOTH:
                break;
            case KEEP_MERGE:
                removeReplacedDuplicate(duplicateEntry);
                return Optional.of(decisionResult.mergedEntry());
            case KEEP_LEFT:
            case AUTOREMOVE_EXACT:
            case BREAK:
            default:
                return Optional.empty();
        }
        return Optional.of(originalEntry);
    }

    public CompletableFuture<DuplicateDecisionResult> getDuplicateDecision(BibEntry originalEntry, BibEntry duplicateEntry, DuplicateResolverDialog.DuplicateResolverResult decision) {
        return getDuplicateDecision(originalEntry, duplicateEntry, decision, KeyGenerationPolicy.PRESERVE_EXPLICIT_KEYS);
    }

    CompletableFuture<DuplicateDecisionResult> getDuplicateDecision(BibEntry originalEntry, BibEntry duplicateEntry, DuplicateResolverDialog.DuplicateResolverResult decision, KeyGenerationPolicy keyGenerationPolicy) {
        assert Platform.isFxApplicationThread();
        DuplicateDecisionRequest request = new DuplicateDecisionRequest(originalEntry, duplicateEntry, decision, keyGenerationPolicy);
        enqueueDuplicateDecisionRequest(request);
        return request.result();
    }

    private void enqueueDuplicateDecisionRequest(DuplicateDecisionRequest request) {
        duplicateDecisionRequests.addLast(request);
        if (duplicateDecisionDialogInProgress) {
            return;
        }
        duplicateDecisionDialogInProgress = true;
        processDuplicateDecisionQueue();
    }

    private void processDuplicateDecisionQueue() {
        DuplicateDecisionRequest request = duplicateDecisionRequests.pollFirst();
        if (request == null) {
            duplicateDecisionDialogInProgress = false;
            return;
        }

        try {
            DuplicateDecisionResult result = resolveDuplicateDecision(request.originalEntry(), request.duplicateEntry(), request.decision(), request.keyGenerationPolicy());
            request.result().complete(result);
        } catch (RuntimeException exception) {
            request.result().completeExceptionally(exception);
        }

        processDuplicateDecisionQueue();
    }

    private DuplicateDecisionResult resolveDuplicateDecision(BibEntry originalEntry, BibEntry duplicateEntry, DuplicateResolverDialog.DuplicateResolverResult decision, KeyGenerationPolicy keyGenerationPolicy) {
        DuplicateResolverDialog dialog = new DuplicateResolverDialog(
                duplicateEntry,
                originalEntry,
                DuplicateResolverDialog.DuplicateResolverType.IMPORT_CHECK,
                stateManager,
                dialogService,
                preferences,
                nativeDesktop
        );
        if (shouldRegenerateKeyOnImport(keyGenerationPolicy)) {
            dialog.setCitationKeyHint(Localization.lang("When imported, the citation key is replaced by a key generated from your citation key pattern (Preferences > Citation key generator)."));
        }
        DuplicateResolverDialog.DuplicateResolverResult effectiveDecision = decision;
        if (effectiveDecision == BREAK && rememberedBatchDuplicateDecision != BREAK) {
            effectiveDecision = rememberedBatchDuplicateDecision;
        }
        if (effectiveDecision == BREAK) {
            effectiveDecision = dialogService.showCustomDialogAndWait(dialog).orElse(BREAK);
        }
        if (preferences.getMergeDialogPreferences().shouldMergeApplyToAllEntries()) {
            preferences.getMergeDialogPreferences().setAllEntriesDuplicateResolverDecision(effectiveDecision);
            rememberedBatchDuplicateDecision = effectiveDecision;
        }
        return new DuplicateDecisionResult(effectiveDecision, dialog.getMergedEntry());
    }

    public void setAutomaticFields(List<BibEntry> entries) {
        UpdateField.setAutomaticFields(
                entries,
                preferences.getOwnerPreferences(),
                preferences.getTimestampPreferences()
        );
    }

    // [impl->req~import.dialog.download-linked-files~1]
    public void enableLinkedFileDownloads() {
        this.downloadLinkedFilesOverride = Optional.of(true);
    }

    public void disableLinkedFileDownloads() {
        this.downloadLinkedFilesOverride = Optional.of(false);
    }

    public void downloadLinkedFiles(BibEntry entry) {
        if (downloadLinkedFilesOverride.orElseGet(filePreferences::shouldDownloadLinkedFiles)) {
            entry.getFiles().stream()
                 .filter(LinkedFile::isOnlineLink)
                 .forEach(linkedFile ->
                         new LinkedFileViewModel(
                                 linkedFile,
                                 entry,
                                 targetBibDatabaseContext,
                                 taskExecutor,
                                 dialogService,
                                 preferences,
                                 nativeDesktop
                         ).download(false, undoManager)
                 );
        }
    }

    private void addToGroups(List<BibEntry> entries, Collection<GroupTreeNode> groups) {
        undoManager.addEdit(Localization.lang("Assign entries to group"), edit -> {
            for (GroupTreeNode node : groups) {
                if (node.getGroup() instanceof GroupEntryChanger entryChanger) {
                    edit.addAll(entryChanger.add(entries));
                }
            }
        });
    }

    /// Generate keys for given entries if globally configured - or citation key is empty
    ///
    /// @param entries entries to generate keys for
    private void generateKeys(List<BibEntry> entries, KeyGenerationPolicy keyGenerationPolicy) {
        generateKeys(entries, keyGenerationPolicy, Set.of());
    }

    private void generateKeys(List<BibEntry> entries, KeyGenerationPolicy keyGenerationPolicy, Set<String> reservedCitationKeys) {
        CitationKeyGenerator keyGenerator = keyGenerationPolicy == KeyGenerationPolicy.PRESERVE_EXPLICIT_KEYS
                                            ? new CitationKeyGenerator(targetBibDatabaseContext, preferences.getCitationKeyPatternPreferences(), reservedCitationKeys)
                                            : createCitationKeyGenerator();
        entries.stream()
               .filter(entry -> entry.getCitationKey().isEmpty() ||
                       (keyGenerationPolicy == KeyGenerationPolicy.RESPECT_IMPORT_PREFERENCE && preferences.getImporterPreferences().shouldGenerateNewKeyOnImport()))
               .forEach(keyGenerator::generateAndSetKey);
    }

    private CitationKeyGenerator createCitationKeyGenerator() {
        return new CitationKeyGenerator(
                targetBibDatabaseContext.getMetaData().getCiteKeyPatterns(preferences.getCitationKeyPatternPreferences().getKeyPatterns()),
                targetBibDatabaseContext.getDatabase(),
                preferences.getCitationKeyPatternPreferences());
    }

    public @NonNull List<@NonNull BibEntry> handleBibTeXData(@NonNull String entries) {
        if (!entries.contains("@")) {
            LOGGER.debug("Seems not to be BibTeX data: {}", entries);
            return List.of();
        }
        BibtexParser parser = new BibtexParser(preferences.getImportFormatPreferences(), fileUpdateMonitor);
        try {
            List<BibEntry> result = parser.parseEntries(new ByteArrayInputStream(entries.getBytes(StandardCharsets.UTF_8)));
            Collection<BibtexString> stringConstants = parser.getStringValues();
            importStringConstantsWithDuplicateCheck(stringConstants);
            return result;
        } catch (ParseException ex) {
            LOGGER.info("Data could not be interpreted as Bib(La)TeX", ex);
            dialogService.notify(Localization.lang("Failed to parse Bib(La)TeX: %0", ex.getLocalizedMessage()));
            return List.of();
        }
    }

    public void importStringConstantsWithDuplicateCheck(Collection<BibtexString> stringConstants) {
        List<String> failures = new ArrayList<>();

        for (BibtexString stringConstantToAdd : stringConstants) {
            try {
                ConstantsItemModel checker = new ConstantsItemModel(stringConstantToAdd.getName(), stringConstantToAdd.getContent());
                if (checker.combinedValidationValidProperty().get()) {
                    targetBibDatabaseContext.getDatabase().addString(stringConstantToAdd);
                } else {
                    failures.add(Localization.lang("String constant \"%0\" was not imported because it is not a valid string constant", stringConstantToAdd.getName()));
                }
            } catch (KeyCollisionException _) {
                failures.add(Localization.lang("String constant %0 was not imported because it already exists in this library", stringConstantToAdd.getName()));
            }
        }
        if (!failures.isEmpty()) {
            dialogService.showWarningDialogAndWait(Localization.lang("Importing String constants"), Localization.lang("Could not import the following string constants:\n %0", String.join("\n", failures)));
        }
    }

    public List<BibEntry> handleStringData(String data) throws FetcherException {
        if ((data == null) || data.isEmpty()) {
            return List.of();
        }
        LOGGER.trace("Checking if URL is a PDF: {}", data);

        if (URLUtil.isURL(data)) {
            String fileName = FileUtil.getFileNameFromUrl(data).orElse(FILENAME_FALLBACK);
            if (FileUtil.isPDFFile(Path.of(fileName))) {
                try {
                    return handlePdfUrl(data);
                } catch (IOException ex) {
                    LOGGER.error("Could not handle PDF URL", ex);
                    return List.of();
                }
            }
        }

        if (!CompositeIdFetcher.containsValidId(data)) {
            return tryImportFormats(data);
        }

        CompositeIdFetcher compositeIdFetcher = new CompositeIdFetcher(preferences.getImportFormatPreferences());
        Optional<BibEntry> optional = compositeIdFetcher.performSearchById(data);
        return OptionalUtil.toList(optional);
    }

    private List<BibEntry> tryImportFormats(String data) {
        try {
            ImportFormatReader importFormatReader = new ImportFormatReader(
                    preferences.getImporterPreferences(),
                    preferences.getImportFormatPreferences(),
                    preferences.getCitationKeyPatternPreferences(),
                    fileUpdateMonitor
            );
            ImportResult importResult = importFormatReader.importWithAutoDetection(data);
            return importResult.parserResult().getDatabase().getEntries();
        } catch (ImportException ex) { // ex is already localized
            dialogService.showErrorDialogAndWait(Localization.lang("Import error"), ex);
            return List.of();
        }
    }

    public void importEntriesWithDuplicateCheck(@Nullable TransferInformation transferInformation, List<BibEntry> entriesToAdd) {
        importEntriesWithDuplicateCheck(
                transferInformation,
                entriesToAdd,
                new EntryImportHandlerTracker(stateManager, targetBibDatabaseContext, entriesToAdd.size()),
                KeyGenerationPolicy.RESPECT_IMPORT_PREFERENCE);
    }

    /// Imports document citations while preserving explicit keys and generating keys for entries without one.
    // [impl->req~import.libreoffice.unambiguous-keys~1]
    // [impl->req~import.libreoffice.batch-duplicates~1]
    public void importEntriesWithDuplicateCheckPreservingCitationKeys(List<BibEntry> entriesToAdd) {
        importEntriesWithDuplicateCheckPreservingCitationKeys(entriesToAdd, new EntryImportHandlerTracker(stateManager, targetBibDatabaseContext, entriesToAdd.size()));
    }

    @VisibleForTesting
    CompletableFuture<Void> importEntriesWithDuplicateCheckPreservingCitationKeys(List<BibEntry> entriesToAdd, EntryImportHandlerTracker tracker) {
        Set<String> reservedCitationKeys = entriesToAdd.stream().flatMap(entry -> entry.getCitationKey().stream()).collect(Collectors.toUnmodifiableSet());
        resetBatchDuplicateDecisionState();
        CompletableFuture<Void> completed = CompletableFuture.completedFuture(null);
        boolean firstEntry = true;
        for (BibEntry entry : entriesToAdd) {
            boolean first = firstEntry;
            completed = completed.thenCompose(_ -> {
                DuplicateResolverDialog.DuplicateResolverResult decision = first || !preferences.getMergeDialogPreferences().shouldMergeApplyToAllEntries()
                                                                           ? BREAK
                                                                           : preferences.getMergeDialogPreferences().getAllEntriesDuplicateResolverDecision();
                return importEntryWithDuplicateCheck(null, entry, decision, tracker, KeyGenerationPolicy.PRESERVE_EXPLICIT_KEYS, reservedCitationKeys);
            });
            firstEntry = false;
        }
        return completed;
    }

    public void importEntriesWithDuplicateCheck(@Nullable TransferInformation transferInformation, List<BibEntry> entriesToAdd, EntryImportHandlerTracker tracker) {
        importEntriesWithDuplicateCheck(transferInformation, entriesToAdd, tracker, KeyGenerationPolicy.RESPECT_IMPORT_PREFERENCE);
    }

    private void importEntriesWithDuplicateCheck(@Nullable TransferInformation transferInformation, List<BibEntry> entriesToAdd, EntryImportHandlerTracker tracker, KeyGenerationPolicy keyGenerationPolicy) {
        resetBatchDuplicateDecisionState();
        boolean firstEntry = true;
        for (BibEntry entry : entriesToAdd) {
            if (firstEntry) {
                LOGGER.debug("First entry to import, we use BREAK (\"Ask every time\") as decision");
                importEntryWithDuplicateCheck(transferInformation, entry, BREAK, tracker, keyGenerationPolicy);
                firstEntry = false;
                continue;
            }
            if (preferences.getMergeDialogPreferences().shouldMergeApplyToAllEntries()) {
                DuplicateResolverDialog.DuplicateResolverResult decision = preferences.getMergeDialogPreferences().getAllEntriesDuplicateResolverDecision();
                LOGGER.debug("Not first entry, pref flag is true, we use {}", decision);
                importEntryWithDuplicateCheck(transferInformation, entry, decision, tracker, keyGenerationPolicy);
            } else {
                LOGGER.debug("Not first entry, pref flag is false, we use BREAK");
                importEntryWithDuplicateCheck(transferInformation, entry, BREAK, tracker, keyGenerationPolicy);
            }
        }
    }

    private void resetBatchDuplicateDecisionState() {
        rememberedBatchDuplicateDecision = BREAK;
    }

    private List<BibEntry> handlePdfUrl(String pdfUrl) throws IOException {
        Optional<Path> targetDirectory = targetBibDatabaseContext.getFirstExistingFileDir(preferences.getFilePreferences());
        if (targetDirectory.isEmpty()) {
            LOGGER.warn("File directory not available while downloading {}.", pdfUrl);
            return List.of();
        }
        URLDownload urlDownload = new URLDownload(pdfUrl);
        String filename = FileUtil.getFileNameFromUrl(pdfUrl).orElse(FILENAME_FALLBACK);
        Path targetFile = targetDirectory.get().resolve(filename);
        try {
            urlDownload.toFile(targetFile);
        } catch (FetcherException fe) {
            LOGGER.error("Error downloading PDF from URL", fe);
            return List.of();
        }
        try {
            PdfMergeMetadataImporter importer = new PdfMergeMetadataImporter(preferences.getImportFormatPreferences());
            ParserResult parserResult = importer.importDatabase(targetFile, targetBibDatabaseContext, preferences.getFilePreferences());
            if (parserResult.hasWarnings()) {
                LOGGER.warn("PDF import had warnings: {}", parserResult.getErrorMessage());
            }
            List<BibEntry> entries = parserResult.getDatabase().getEntries();
            if (!entries.isEmpty()) {
                entries.forEach(entry -> {
                    if (entry.getFiles().isEmpty()) {
                        entry.addFile(new LinkedFile("", targetFile, StandardFileType.PDF.getName()));
                    }
                });
            } else {
                BibEntry emptyEntry = new BibEntry();
                emptyEntry.addFile(new LinkedFile("", targetFile, StandardFileType.PDF.getName()));
                entries.add(emptyEntry);
            }
            return entries;
        } catch (IOException ex) {
            LOGGER.error("Error importing PDF from URL - IO issue", ex);
            return List.of();
        }
    }

    private void addToImportEntriesGroup(List<BibEntry> entriesToInsert) {
        if (preferences.getLibraryPreferences().shouldAddImportedEntries()) {
            String groupName = preferences.getLibraryPreferences().getAddImportedEntriesGroupName();
            // The group is created here rather than when the library is opened: a library the user
            // only looked at is left as it is on disk, and the write happens inside the import that
            // asked for it. It is announced, because it is a change to the library the user did not
            // ask for by itself.
            if (new AddGroupImportEntriesAction().addImportedEntriesGroupIfNeeded(targetBibDatabaseContext, preferences)) {
                dialogService.notify(Localization.lang("Created the group %0 for imported entries.", groupName));
            }
            this.targetBibDatabaseContext.getMetaData()
                                         .getGroups()
                                         .flatMap(grp -> grp.getChildren()
                                                            .stream()
                                                            .filter(node -> node.getGroup() instanceof ExplicitGroup
                                                                    && node.getGroup().getName().equalsIgnoreCase(groupName))
                                                            .findFirst())
                                         .ifPresent(importGroup -> importGroup.addEntriesToGroup(entriesToInsert));
        }
    }

    boolean shouldRegenerateKeyOnImport(KeyGenerationPolicy policy) {
        return policy == KeyGenerationPolicy.RESPECT_IMPORT_PREFERENCE && preferences.getImporterPreferences().shouldGenerateNewKeyOnImport();
    }
}
