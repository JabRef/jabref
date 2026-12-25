package org.jabref.gui.frame;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.control.ButtonType;

import org.jabref.cli.CliImportHelper;
import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.externalfiles.ImportHandler;
import org.jabref.gui.importer.ImportEntriesDialog;
import org.jabref.gui.importer.actions.OpenDatabaseAction;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.UiCommand;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.groups.GroupsHelper;
import org.jabref.logic.importer.ImportCleanup;
import org.jabref.logic.importer.ImportException;
import org.jabref.logic.importer.ImportFormatReader;
import org.jabref.logic.importer.OpenDatabase;
import org.jabref.logic.importer.ParseException;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.fileformat.BibtexParser;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.os.OS;
import org.jabref.logic.shared.DatabaseConnectionProperties;
import org.jabref.logic.shared.DatabaseLocation;
import org.jabref.logic.shared.SharedDatabaseSessionService;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.FileUtil;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.util.FileUpdateMonitor;

import com.google.common.annotations.VisibleForTesting;
import org.jooq.lambda.Unchecked;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class JabRefFrameViewModel {
    private static final Logger LOGGER = LoggerFactory.getLogger(JabRefFrameViewModel.class);

    private final GuiPreferences preferences;
    private final AiService aiService;
    private final StateManager stateManager;
    private final DialogService dialogService;
    private final LibraryTabContainer tabContainer;
    private final Supplier<OpenDatabaseAction> openDatabaseAction;
    private final BibEntryTypesManager entryTypesManager;
    private final FileUpdateMonitor fileUpdateMonitor;
    private final ClipBoardManager clipBoardManager;
    private final TaskExecutor taskExecutor;
    private final NativeDesktop nativeDesktop;

    public JabRefFrameViewModel(GuiPreferences preferences,
                                AiService aiService,
                                StateManager stateManager,
                                DialogService dialogService,
                                LibraryTabContainer tabContainer,
                                Supplier<OpenDatabaseAction> openDatabaseAction,
                                BibEntryTypesManager entryTypesManager,
                                FileUpdateMonitor fileUpdateMonitor,
                                ClipBoardManager clipBoardManager,
                                TaskExecutor taskExecutor,
                                NativeDesktop nativeDesktop) {
        this.preferences = preferences;
        this.aiService = aiService;
        this.stateManager = stateManager;
        this.dialogService = dialogService;
        this.tabContainer = tabContainer;
        this.openDatabaseAction = openDatabaseAction;
        this.entryTypesManager = entryTypesManager;
        this.fileUpdateMonitor = fileUpdateMonitor;
        this.clipBoardManager = clipBoardManager;
        this.taskExecutor = taskExecutor;
        this.nativeDesktop = nativeDesktop;
    }

    void storeLastOpenedFiles(List<Path> filenames, Path focusedDatabase, List<String> sharedDatabaseIds) {
        if (preferences.getWorkspacePreferences().shouldOpenLastEdited()) {
            // Here we store the names of all current files. If there is no current file, we remove any
            // previously stored filename.
            if (filenames.isEmpty()) {
                preferences.getLastFilesOpenedPreferences().getLastFilesOpened().clear();
            } else {
                preferences.getLastFilesOpenedPreferences().setLastFilesOpened(filenames);
                preferences.getLastFilesOpenedPreferences().setLastFocusedFile(focusedDatabase);
            }
            preferences.getLastFilesOpenedPreferences().setLastSharedDatabasesOpened(sharedDatabaseIds);
        }
    }

    /// Shared databases that are backed by a local file are reopened through that file (it carries the shared database id).
    /// The others only live in the connection, so their connection properties are collected here, keyed by a generated id.
    /// Nothing is written yet: the user may still cancel the quit, and a credential must not land in the keyring for a
    /// database that then stays open.
    private static SequencedMap<String, DatabaseConnectionProperties> collectSharedDatabases(List<LibraryTab> tabs) {
        SequencedMap<String, DatabaseConnectionProperties> sharedDatabases = new LinkedHashMap<>();
        tabs.stream()
            // A tab still loading has no connection yet, so there is nothing to persist for it (its id is kept separately)
            .filter(tab -> !tab.isLoading())
            .map(LibraryTab::getBibDatabaseContext)
            .filter(context -> context.getLocation() == DatabaseLocation.SHARED && context.getDatabasePath().isEmpty())
            .forEach(context -> {
                String id = context.getDatabase().getSharedDatabaseID().orElseGet(() -> context.getDatabase().generateSharedDatabaseID());
                sharedDatabases.put(id, context.getDBMSSynchronizer().getConnectionProperties());
            });
        return sharedDatabases;
    }

    /// A remembered shared database still reconnecting has no connection to persist, but must not be forgotten either
    private static List<String> collectLoadingSharedDatabaseIds(List<LibraryTab> tabs) {
        return tabs.stream()
                   .filter(LibraryTab::isLoading)
                   .flatMap(tab -> tab.getBibDatabaseContext().getDatabase().getSharedDatabaseID().stream())
                   .toList();
    }

    /// Quit JabRef
    ///
    /// @return true if the user chose to quit; false otherwise
    public boolean close() {
        // Ask if the user really wants to close, if there are still background tasks running
        // The background tasks may make changes themselves that need saving.
        if (stateManager.getAnyTasksThatWillNotBeRecoveredRunning().getValue()) {
            Optional<ButtonType> shouldClose = dialogService.showBackgroundProgressDialogAndWait(
                    Localization.lang("Please wait..."),
                    Localization.lang("Waiting for background tasks to finish. Quit anyway?"),
                    stateManager);
            if (!(shouldClose.isPresent() && (shouldClose.get() == ButtonType.YES))) {
                return false;
            }
        }

        // Read the opened and focused databases before closing them
        List<Path> openedLibraries = tabContainer.getLibraryTabs().stream()
                                                 .map(LibraryTab::getBibDatabaseContext)
                                                 .map(BibDatabaseContext::getDatabasePath)
                                                 .flatMap(Optional::stream)
                                                 .map(Path::toAbsolutePath)
                                                 .toList();
        Path focusedLibraries = Optional.ofNullable(tabContainer.getCurrentLibraryTab())
                                        .map(LibraryTab::getBibDatabaseContext)
                                        .flatMap(BibDatabaseContext::getDatabasePath)
                                        .map(Path::toAbsolutePath)
                                        .orElse(null);
        SequencedMap<String, DatabaseConnectionProperties> sharedDatabases = collectSharedDatabases(tabContainer.getLibraryTabs());
        List<String> loadingSharedDatabaseIds = collectLoadingSharedDatabaseIds(tabContainer.getLibraryTabs());
        List<String> unconnectedSharedDatabaseIds = tabContainer.getUnconnectedSharedDatabaseIds();

        // Then ask if the user really wants to close, if the library has not been saved since last save.
        if (!tabContainer.closeTabs(tabContainer.getLibraryTabs(), false)) {
            return false;
        }

        boolean connectionsStored = runAfterLibrariesClosed("storing the shared database connections",
                () -> new SharedDatabaseSessionService(preferences.getSharedDatabasePreferences()).persistConnections(sharedDatabases));
        // Without stored connection settings, the next start could not reconnect: such databases are not remembered.
        Collection<String> storedSharedDatabaseIds = connectionsStored ? sharedDatabases.keySet() : List.of();
        // Shared databases still loading or failed to reconnect have no library tab, but their connection settings are
        // still stored and must stay in the list so that the next start tries them again.
        List<String> sharedDatabaseIds = Stream.of(storedSharedDatabaseIds, loadingSharedDatabaseIds, unconnectedSharedDatabaseIds)
                                               .flatMap(Collection::stream)
                                               .distinct()
                                               .toList();
        runAfterLibrariesClosed("storing the last opened libraries",
                () -> storeLastOpenedFiles(openedLibraries, focusedLibraries, sharedDatabaseIds)); // store only if successfully having closed the libraries
        runAfterLibrariesClosed("waiting for saving to finish",
                () -> new ProcessingLibraryDialog(dialogService).showAndWait(tabContainer.getLibraryTabs()));

        return true;
    }

    /// Runs a step of quitting that comes after the libraries were closed. From then on, quitting must succeed: a
    /// failing step would otherwise leave JabRef open behind an "Uncaught exception" dialog that reappears on every
    /// further attempt to quit, so the step's failure is only logged.
    ///
    /// [LinkageError] is caught because the typical failure is a [NoClassDefFoundError] when the classpath vanished
    /// under a running JVM. Other [Error]s, such as an [OutOfMemoryError], are not recoverable and propagate.
    ///
    /// @return whether the step succeeded
    private static boolean runAfterLibrariesClosed(String step, Runnable action) {
        try {
            action.run();
            return true;
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("Problem when {} while quitting", step, e);
            return false;
        }
    }

    /// Handles commands submitted by the command line or by the remote host to be executed in the ui
    /// Needs to run in a certain order. E.g. databases have to be loaded before selecting an entry.
    ///
    /// Does NOT handle focus - this is done in JabRefFrame
    ///
    /// @param uiCommands to be handled
    public void handleUiCommands(List<UiCommand> uiCommands) {
        LOGGER.debug("Handling UI commands {}", uiCommands);
        if (uiCommands.isEmpty()) {
            checkForBibInUpperDir();
            return;
        }

        // Handle blank workspace
        boolean blank = uiCommands.stream().anyMatch(UiCommand.BlankWorkspace.class::isInstance);

        // Handle OpenDatabases
        if (!blank) {
            uiCommands.stream()
                      .filter(UiCommand.OpenLibraries.class::isInstance)
                      .map(UiCommand.OpenLibraries.class::cast)
                      .forEach(command -> openDatabaseAction.get().openFiles(command.toImport()));

            uiCommands.stream()
                      .filter(UiCommand.AppendFilesToLibrary.class::isInstance)
                      .map(UiCommand.AppendFilesToLibrary.class::cast)
                      .findAny().ifPresent(command -> {
                          LOGGER.debug("Append to library {} requested", command.toAppend());
                          selectLibraryTab(command.library());
                          waitForLoadingFinished(() -> appendToCurrentLibrary(command.toAppend()));
                      });

            uiCommands.stream()
                      .filter(UiCommand.AppendStreamToCurrentLibrary.class::isInstance)
                      .map(UiCommand.AppendStreamToCurrentLibrary.class::cast)
                      .map(UiCommand.AppendStreamToCurrentLibrary::toAppend)
                      .filter(Objects::nonNull)
                      .findAny().ifPresent(toAppend -> {
                          LOGGER.debug("Append to current library {} requested", toAppend);
                          waitForLoadingFinished(() -> appendToCurrentLibrary(toAppend));
                      });

            uiCommands.stream().filter(UiCommand.AppendFileOrUrlToCurrentLibrary.class::isInstance)
                      .map(UiCommand.AppendFileOrUrlToCurrentLibrary.class::cast)
                      .findAny().ifPresent(importFile -> importFromFileAndOpen(importFile.location()));

            uiCommands.stream().filter(UiCommand.AppendBibTeXToLibrary.class::isInstance)
                      .map(UiCommand.AppendBibTeXToLibrary.class::cast)
                      .findAny().ifPresent(importBibTex -> {
                          selectLibraryTab(importBibTex.library());
                          // selectLibraryTab may have just opened the target library, which loads in
                          // the background; wait for it so the import targets the loaded tab.
                          waitForLoadingFinished(() -> importBibtexStringAndOpen(
                                  importBibTex.bibtex(),
                                  // importBibtexStringAndOpen accepts null targetGroup to indicate "no group assignment"
                                  importBibTex.targetGroup().orElse(null)));
                      });
        }

        // Handle jumpToEntry
        // Needs to go last, because it requires all libraries opened
        uiCommands.stream()
                  .filter(UiCommand.SelectEntryKeys.class::isInstance)
                  .map(UiCommand.SelectEntryKeys.class::cast)
                  .map(UiCommand.SelectEntryKeys::citationKey)
                  .filter(Objects::nonNull)
                  .findAny().ifPresent(entryKeys -> {
                      LOGGER.debug("Jump to entry(s) {} requested", entryKeys);
                      // tabs must be present and contents async loaded for an entry to be selected
                      waitForLoadingFinished(() -> selectEntries(entryKeys));
                  });
    }

    /// @deprecated used by the browser extension only
    private void importBibtexStringAndOpen(String importStr, @Nullable String targetGroup) {
        LOGGER.debug("ImportBibtex {} requested", importStr);
        BackgroundTask.wrap(() -> parseBibtexEntries(importStr))
                      .onSuccess(parserResult -> {
                          if (preferences.getRemotePreferences().directHttpImport()) {
                              directImportEntries(parserResult, targetGroup);
                          } else {
                              addParserResult(parserResult, targetGroup);
                          }
                      })
                      .onFailure(e -> LOGGER.error("Unable to parse provided bibtex {}", importStr, e))
                      .executeWith(taskExecutor);
    }

    private ParserResult parseBibtexEntries(String importStr) throws ParseException {
        BibtexParser parser = new BibtexParser(preferences.getImportFormatPreferences());
        List<BibEntry> entries = parser.parseEntries(importStr);
        return new ParserResult(entries);
    }

    /// @deprecated used by the browser extension only
    private void importFromFileAndOpen(String location) {
        LOGGER.debug("Import file {} requested", location);
        BackgroundTask.wrap(() -> CliImportHelper.importFile(location, preferences, false))
                      .onSuccess(result -> result.ifPresent(this::addParserResult))
                      .onFailure(t -> LOGGER.error("Unable to import file {} ", location, t))
                      .executeWith(taskExecutor);
    }

    /// Selects the tab whose library lives at `library` so that the subsequent append
    /// targets it instead of the previously active tab. An empty Optional leaves the current tab
    /// unchanged. If the library is not open yet, it is opened in a new (raised) tab; the actual
    /// loading happens in the background, so callers must run the append via
    /// [#waitForLoadingFinished(Runnable)] to let the new tab finish loading first. A path
    /// that does not exist (or is not a .bib file) is silently ignored by
    /// [OpenDatabaseAction#openFile(Path)] and the current tab is kept (the server side
    /// already rejects unknown ids with 404, so this is only a defensive fallback).
    private void selectLibraryTab(Optional<Path> library) {
        library.map(path -> path.toAbsolutePath().normalize()).ifPresent(normalized ->
                tabContainer.getLibraryTabs().stream()
                            .filter(tab -> tab.getBibDatabaseContext().getDatabasePath()
                                              .map(path -> path.toAbsolutePath().normalize().equals(normalized))
                                              .orElse(false))
                            .findFirst()
                            .ifPresentOrElse(
                                    tabContainer::showLibraryTab,
                                    () -> {
                                        LOGGER.info("Requested library {} is not open; opening it", normalized);
                                        openDatabaseAction.get().openFile(normalized);
                                    }));
    }

    private void directImportEntries(ParserResult parserResult, @Nullable String targetGroup) {
        LibraryTab libraryTab = tabContainer.getCurrentLibraryTab();
        BibDatabaseContext databaseContext = libraryTab.getBibDatabaseContext();
        List<BibEntry> entries = parserResult.getDatabase().getEntries();
        newImportHandler(databaseContext).importEntries(entries);
        if (StringUtil.isNotBlank(targetGroup)) {
            // TODO: if an existing group is not assignable (e.g. a search or automatic group),
            //       the assignment silently does nothing - no error is reported to the caller.
            GroupsHelper.assignEntriesToGroup(databaseContext, entries, targetGroup, databaseContext.getKeywordSeparator(preferences.getBibEntryPreferences().getKeywordSeparator()));
        }
    }

    private ImportHandler newImportHandler(BibDatabaseContext databaseContext) {
        return new ImportHandler(
                databaseContext,
                preferences,
                fileUpdateMonitor,
                stateManager.getUndoManager(databaseContext),
                stateManager,
                dialogService,
                taskExecutor,
                nativeDesktop);
    }

    private void checkForBibInUpperDir() {
        // "Open last edited databases" happened before this call
        // Moreover, there is not any CLI command (especially, not opening any new tab)
        // Thus, we check if there are any tabs open.
        if (tabContainer.getLibraryTabs().isEmpty()) {
            firstBibFile().ifPresent(firstBibFile -> openDatabaseAction.get().openFile(firstBibFile));
        }
    }

    /// Use case: User starts `JabRef.bat` or `JabRef.exe`. JabRef should open a "close by" bib file.
    /// By "close by" a `.bib` file in the current folder or one level up of `JabRef.exe`is meant.
    ///
    /// Paths:
    ///
    ///   - `...\{example-dir}\JabRef\JabRef.exe` (Windows)
    ///   - `.../{example-dir}/JabRef/bin/JabRef` (Linux)
    ///   - `...\{example-dir}\JabRef\runtime\bin\JabRef.bat` (Windows)
    ///
    /// In the example, `...\{example-dir}\example.bib` should be found.
    ///
    /// We do NOT go up another level (i.e., everything in `...` is not found)
    private Optional<Path> firstBibFile() {
        Path absolutePath = Path.of(".").toAbsolutePath();
        if (OS.LINUX && absolutePath.startsWith("/usr")) {
            return Optional.empty();
        }
        if (OS.OS_X && absolutePath.startsWith("/Applications")) {
            return Optional.empty();
        }
        if (OS.WINDOWS && absolutePath.startsWith("C:\\Program Files")) {
            return Optional.empty();
        }

        boolean isJabRefExe = Files.exists(Path.of("JabRef.exe"));
        boolean isJabRefBat = Files.exists(Path.of("JabRef.bat"));
        boolean isJabRef = Files.exists(Path.of("JabRef"));

        ArrayList<Path> dirsToCheck = new ArrayList<>(2);
        dirsToCheck.add(Path.of(""));
        if (isJabRefExe) {
            dirsToCheck.add(Path.of("../"));       // directory above `JabRef.exe` directory
        } else if (isJabRefBat) {
            dirsToCheck.add(Path.of("../../../")); // directory above `runtime\bin\JabRef.bat`
        } else if (isJabRef) {
            dirsToCheck.add(Path.of("../..(/"));   // directory above `bin/JabRef` directory
        }

        // We want to check dirsToCheck only, not all subdirs (due to unnecessary disk i/o)
        try {
            return dirsToCheck.stream()
                              .map(Path::toAbsolutePath)
                              .flatMap(Unchecked.function(Files::list))
                              .filter(path -> FileUtil.getFileExtension(path).equals(Optional.of("bib")))
                              .findFirst();
        } catch (UncheckedIOException ex) {
            // Could be access denied exception - when this is started from the application directory
            // Therefore log level "debug"
            LOGGER.debug("Could not check for existing bib file {}", dirsToCheck, ex);
            return Optional.empty();
        }
    }

    /// Supports both BibTeX and non-BibTeX
    private void appendToCurrentLibrary(List<Path> libraries) {
        ImportFormatReader importFormatReader = new ImportFormatReader(
                preferences.getImporterPreferences(),
                preferences.getImportFormatPreferences(),
                preferences.getCitationKeyPatternPreferences(),
                fileUpdateMonitor
        );

        List<ParserResult> parserResults = new ArrayList<>();
        for (Path file : libraries) {
            if (FileUtil.isBibFile(file)) {
                try {
                    parserResults.add(OpenDatabase.loadDatabase(
                            file,
                            preferences.getImportFormatPreferences(),
                            fileUpdateMonitor));
                } catch (IOException e) {
                    LOGGER.error("Could not open bib file {}", libraries, e);
                    return;
                }
            } else {
                try {
                    ImportFormatReader.ImportResult importResult;
                    importResult = importFormatReader.importWithAutoDetection(file);
                    addParserResult(importResult.parserResult());
                } catch (ImportException ex) {
                    parserResults.add(ParserResult.fromError(ex));
                }
            }
        }

        List<ParserResult> invalidDatabases = parserResults.stream()
                                                           .filter(ParserResult::isInvalid)
                                                           .toList();
        final List<ParserResult> failed = new ArrayList<>(invalidDatabases);
        parserResults.removeAll(invalidDatabases);

        // Add successful parserResults to the currently opened tab
        for (ParserResult parserResult : parserResults) {
            addParserResult(parserResult);
        }

        for (ParserResult parserResult : failed) {
            String message = Localization.lang("Error opening file '%0'",
                    parserResult.getPath().map(Path::toString).orElse("(File name unknown)")) + "\n" +
                    parserResult.getErrorMessage();
            dialogService.showErrorDialogAndWait(Localization.lang("Error opening file"), message);
        }
    }

    /// Imports a single library, BibTeX and non-BibTeX
    ///
    /// Similar code as [org.jabref.gui.importer.actions.ImportCommand]
    private void appendToCurrentLibrary(Reader library) {
        ImportFormatReader importFormatReader = new ImportFormatReader(
                preferences.getImporterPreferences(),
                preferences.getImportFormatPreferences(),
                preferences.getCitationKeyPatternPreferences(),
                fileUpdateMonitor
        );
        ImportFormatReader.ImportResult importResult;
        try {
            // TODO: Think of wrapping in BackgroundTask - similar to org.jabref.gui.importer.actions.ImportCommand.importMultipleFiles
            importResult = importFormatReader.importWithAutoDetection(library);
        } catch (Throwable ex) {
            LOGGER.warn("Could not import", ex);
            UiTaskExecutor.runAndWaitInJavaFXThread(
                    () -> dialogService.showWarningDialogAndWait(
                            Localization.lang("Import error"),
                            Localization.lang("Please check your library file for wrong syntax.")
                                    + "\n\n"
                                    + ex.getLocalizedMessage()));
            return;
        }
        addParserResult(importResult.parserResult());
    }

    @VisibleForTesting
    void addParserResult(ParserResult parserResult) {
        addParserResult(parserResult, null);
    }

    /// @param targetGroup optional group the imported entries are assigned to (e.g. the REST `?group=` parameter). It pre-selects/falls back to that group in the import dialog, which creates it (top-level) on confirm if missing. An explicit pick in the dialog overrides it; cancelling imports nothing.
    void addParserResult(ParserResult parserResult, @Nullable String targetGroup) {
        LOGGER.trace("Adding the entries to the open tab.");
        LibraryTab libraryTab = tabContainer.getCurrentLibraryTab();
        if (libraryTab == null) {
            BibDatabaseContext databaseContext = new BibDatabaseContext();
            databaseContext.setMode(preferences.getLibraryPreferences().getDefaultBibDatabaseMode());
            tabContainer.addTab(databaseContext, true);
            libraryTab = tabContainer.getCurrentLibraryTab();
        }

        if (libraryTab == null) {
            // Should not happen as we just added a tab
            LOGGER.error("Could not get a library tab to add the entries to.");
            return;
        }

        BackgroundTask<ParserResult> task = BackgroundTask.wrap(() -> parserResult);
        ImportCleanup cleanup = ImportCleanup.targeting(libraryTab.getBibDatabaseContext().getMode(), preferences.getFieldPreferences());
        cleanup.doPostCleanup(parserResult.getDatabase().getEntries());
        ImportEntriesDialog dialog = new ImportEntriesDialog(libraryTab.getBibDatabaseContext(), task, targetGroup);

        dialog.setTitle(Localization.lang("Import"));
        dialogService.showCustomDialogAndWait(dialog);
    }

    private void waitForLoadingFinished(Runnable runnable) {
        LOGGER.trace("Waiting for all tabs being loaded");

        CompletableFuture<Void> future = new CompletableFuture<>();

        List<ObservableBooleanValue> loadings = tabContainer.getLibraryTabs().stream()
                                                            .map(LibraryTab::getLoading)
                                                            .collect(Collectors.toList());

        // Create a listener for each observable
        ChangeListener<Boolean> listener = (observable, _, _) -> {
            // Instanceof implicitly checks for null value
            if (observable instanceof ObservableBooleanValue observableBoolean) {
                loadings.remove(observableBoolean);
            }
            if (LOGGER.isTraceEnabled()) {
                LOGGER.trace("Count of loading tabs: {}", loadings.size());
                LOGGER.trace("Count of loading tabs really true: {}", loadings.stream().filter(ObservableBooleanValue::get).count());
            }
            for (ObservableBooleanValue obs : loadings) {
                if (obs.get()) {
                    // Exit the listener if any of the observables is still true
                    return;
                }
            }
            // All observables are false, complete the future
            LOGGER.trace("Future completed");
            future.complete(null);
        };

        for (ObservableBooleanValue obs : loadings) {
            obs.addListener(listener);
        }

        LOGGER.trace("Fire once");
        // Due to concurrency, it might be that the observables are already false, so we trigger one evaluation
        listener.changed(null, null, false);
        LOGGER.trace("Waiting for state changes...");

        future.thenRun(() -> {
            LOGGER.debug("All tabs loaded.");
            for (ObservableBooleanValue obs : loadings) {
                obs.removeListener(listener);
            }
            runnable.run();
        });
    }

    @NullMarked
    private void selectEntries(List<String> entryKeys) {
        // check current library tab first
        LibraryTab currentLibraryTab = tabContainer.getCurrentLibraryTab();
        List<LibraryTab> sortedTabs = tabContainer.getLibraryTabs().stream()
                                                  .sorted(Comparator.comparing(tab -> tab != currentLibraryTab))
                                                  .toList();
        Set<String> keysToSelect = new HashSet<>(entryKeys);
        LibraryTab firstFoundTab = null;
        for (LibraryTab libraryTab : sortedTabs) {
            List<BibEntry> entriesToSelectInCurrentTab = new ArrayList<>(keysToSelect.size());
            for (BibEntry entry : libraryTab.getDatabase()
                                            .getEntries()) {
                Optional<String> citationKeyOptional = entry.getCitationKey();
                if (citationKeyOptional.isEmpty()) {
                    continue;
                }
                String citationKey = citationKeyOptional.get();
                if (!keysToSelect.contains(citationKey)) {
                    continue;
                }
                if (firstFoundTab == null) {
                    firstFoundTab = libraryTab;
                }
                LOGGER.debug("Found entry {} in library tab {}", citationKey, libraryTab);
                keysToSelect.remove(citationKey);
                entriesToSelectInCurrentTab.add(entry);
            }
            libraryTab.clearAndSelect(entriesToSelectInCurrentTab);
        }
        LOGGER.trace("End of loop");
        if (firstFoundTab != null) {
            tabContainer.showLibraryTab(firstFoundTab);
        }
        for (String key : keysToSelect) {
            dialogService.notify(Localization.lang("Citation key '%0' to select not found in open libraries.", key));
        }
    }
}
