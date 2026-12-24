package org.jabref.gui.importer.actions;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Function;

import javafx.event.Event;
import javafx.event.EventHandler;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.SimpleCommand;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.exporter.SaveDatabaseAction;
import org.jabref.gui.externalfiles.AutoRenameFileOnEntryChange;
import org.jabref.gui.git.GitConflictResolverDialog;
import org.jabref.gui.git.GuiGitConflictResolverStrategy;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.DirectoryDialogConfiguration;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.directorylibrary.DirectoryLibraryScanner;
import org.jabref.logic.directorylibrary.DirectoryLibrarySynchronizer;
import org.jabref.logic.directorylibrary.PdfEnrichmentTask;
import org.jabref.logic.directorylibrary.PdfEntryFactory;
import org.jabref.logic.exporter.BibDatabaseWriter;
import org.jabref.logic.exporter.BibWriter;
import org.jabref.logic.exporter.SelfContainedSaveConfiguration;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.fileformat.BibtexParser;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.DirectoryMonitor;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.FileUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.util.FileUpdateMonitor;

import com.airhacks.afterburner.injection.Injector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Opens a directory as a library: the main table fills from the Hayagriva `.yml` sidecars and
/// `.pdf` files found in the directory tree (see [DirectoryLibraryScanner]).
public class OpenDirectoryLibraryAction extends SimpleCommand {

    private static final Logger LOGGER = LoggerFactory.getLogger(OpenDirectoryLibraryAction.class);

    private final LibraryTabContainer tabContainer;
    private final DialogService dialogService;
    private final GuiPreferences preferences;
    private final AiService aiService;
    private final StateManager stateManager;
    private final FileUpdateMonitor fileUpdateMonitor;
    private final BibEntryTypesManager entryTypesManager;
    private final GitHandlerRegistry gitHandlerRegistry;
    private final ClipBoardManager clipBoardManager;
    private final TaskExecutor taskExecutor;

    public OpenDirectoryLibraryAction(LibraryTabContainer tabContainer,
                                      DialogService dialogService,
                                      GuiPreferences preferences,
                                      AiService aiService,
                                      StateManager stateManager,
                                      FileUpdateMonitor fileUpdateMonitor,
                                      BibEntryTypesManager entryTypesManager,
                                      GitHandlerRegistry gitHandlerRegistry,
                                      ClipBoardManager clipBoardManager,
                                      TaskExecutor taskExecutor) {
        this.tabContainer = tabContainer;
        this.dialogService = dialogService;
        this.preferences = preferences;
        this.aiService = aiService;
        this.stateManager = stateManager;
        this.fileUpdateMonitor = fileUpdateMonitor;
        this.entryTypesManager = entryTypesManager;
        this.gitHandlerRegistry = gitHandlerRegistry;
        this.clipBoardManager = clipBoardManager;
        this.taskExecutor = taskExecutor;
    }

    @Override
    public void execute() {
        DirectoryDialogConfiguration directoryDialogConfiguration = new DirectoryDialogConfiguration.Builder()
                .withInitialDirectory(preferences.getFilePreferences().getWorkingDirectory())
                .build();
        dialogService.showDirectorySelectionDialog(directoryDialogConfiguration)
                     .ifPresent(root -> {
                         preferences.getFilePreferences().setWorkingDirectory(root);
                         openDirectory(root);
                     });
    }

    /// Opens the directory as a library without showing the chooser (used by the session
    /// restore and internal routing). An already open directory library is raised instead.
    public void openDirectory(Path directory) {
        Path root = directory.toAbsolutePath().normalize();
        tabContainer.getLibraryTabs().stream()
                    .filter(tab -> tab.getBibDatabaseContext().getDirectoryLibraryRoot()
                                      .map(openRoot -> openRoot.toAbsolutePath().normalize())
                                      .filter(root::equals)
                                      .isPresent())
                    .findFirst()
                    .ifPresentOrElse(tabContainer::showLibraryTab, () -> scanAndShow(root));
    }

    private void scanAndShow(Path root) {
        PdfEntryFactory pdfEntryFactory = new PdfEntryFactory(
                preferences.getImportFormatPreferences(), preferences.getFilePreferences(),
                preferences.getCitationKeyPatternPreferences());
        BackgroundTask.wrap(() -> new DirectoryLibraryScanner(pdfEntryFactory).scan(root))
                      .onSuccess(scanResult -> showLibraryTab(scanResult, pdfEntryFactory))
                      .onFailure(exception -> dialogService.showErrorDialogAndWait(
                              Localization.lang("Open folder as library"),
                              Localization.lang("Could not open folder '%0' as library.", root.toString()),
                              exception))
                      .executeWith(taskExecutor);
    }

    /// Sidecar files whose last entry was deleted are trashed or deleted per the preference;
    /// the paired PDF is never touched.
    private void disposeFile(Path file) {
        try {
            NativeDesktop nativeDesktop = Injector.instantiateModelOrService(NativeDesktop.class);
            if (preferences.getFilePreferences().moveToTrash() && nativeDesktop.moveToTrashSupported()) {
                nativeDesktop.moveToTrash(file);
            } else {
                Files.delete(file);
            }
        } catch (IOException e) {
            LOGGER.error("Could not remove sidecar {}", file, e);
        }
    }

    private void showLibraryTab(DirectoryLibraryScanner.ScanResult scanResult, PdfEntryFactory pdfEntryFactory) {
        // The synchronous factory keeps the DIRECTORY location: the ParserResult-based one
        // reconstructs a fresh (LOCAL) context from database + metadata on loading success
        LibraryTab libraryTab = LibraryTab.createLibraryTab(
                scanResult.databaseContext(),
                tabContainer,
                dialogService,
                aiService,
                preferences,
                stateManager,
                fileUpdateMonitor,
                entryTypesManager,
                clipBoardManager,
                taskExecutor,
                gitHandlerRegistry);
        tabContainer.addTab(libraryTab, true);
        // No change event follows the synchronous tab creation, so set the initial title here
        libraryTab.updateTabTitle(false);

        BibDatabaseContext databaseContext = scanResult.databaseContext();
        // Evaluated per write, so a changed preference (global or library) takes effect immediately
        // [impl->req~directory-library.pattern-rename~2]
        Function<BibEntry, Optional<String>> fileNameGenerator = entry ->
                AutoRenameFileOnEntryChange.isEnabled(databaseContext, preferences.getFilePreferences())
                ? FileUtil.createFileNameFromPattern(databaseContext.getDatabase(), entry, preferences.getFilePreferences().getFileNamePattern())
                : Optional.empty();
        GuiGitConflictResolverStrategy conflictResolver = new GuiGitConflictResolverStrategy(
                new GitConflictResolverDialog(dialogService, preferences, stateManager, Injector.instantiateModelOrService(NativeDesktop.class)));
        DirectoryLibrarySynchronizer synchronizer = new DirectoryLibrarySynchronizer(
                databaseContext, scanResult.catalog(), pdfEntryFactory, this::disposeFile, fileNameGenerator,
                () -> serializeToBib(libraryTab), this::parseBib, conflictResolver,
                UiTaskExecutor::runInJavaFXThread);
        databaseContext.attachDirectorySynchronizer(synchronizer);
        synchronizer.startWatching(Injector.instantiateModelOrService(DirectoryMonitor.class));
        synchronizer.initializeMirror();

        if (!scanResult.pendingPdfImports().isEmpty()) {
            PdfEnrichmentTask enrichment = new PdfEnrichmentTask(scanResult.pendingPdfImports(), pdfEntryFactory,
                    databaseContext, UiTaskExecutor::runInJavaFXThread);
            enrichment.onFailure(exception -> LOGGER.error("Extracting PDF metadata failed", exception));
            cancelOnClose(libraryTab, enrichment);
            enrichment.executeWith(taskExecutor);
        }

        if (!scanResult.warnings().isEmpty()) {
            dialogService.showWarningDialogAndWait(
                    Localization.lang("Open folder as library"),
                    String.join("\n", scanResult.warnings()));
        }
    }

    /// Called on the JavaFX thread (see the synchronizer): the writer walks the live model.
    private String serializeToBib(LibraryTab libraryTab) {
        BibDatabaseContext databaseContext = libraryTab.getBibDatabaseContext();
        StringWriter stringWriter = new StringWriter();
        BibWriter bibWriter = new BibWriter(stringWriter, databaseContext.getDatabase().getNewLineSeparator());
        SelfContainedSaveConfiguration saveConfiguration = new SelfContainedSaveConfiguration(
                SaveDatabaseAction.getSaveOrder(libraryTab), false, BibDatabaseWriter.SaveType.WITH_JABREF_META_DATA,
                preferences.getLibraryPreferences().shouldAlwaysReformatOnSave());
        try {
            synchronized (databaseContext) {
                new BibDatabaseWriter(bibWriter, saveConfiguration, preferences.getFieldPreferences(),
                        preferences.getCitationKeyPatternPreferences(), entryTypesManager)
                        .writeDatabase(databaseContext);
            }
        } catch (IOException e) {
            LOGGER.error("Could not serialize the library for its .bib mirror", e);
        }
        return stringWriter.toString();
    }

    private Optional<BibDatabaseContext> parseBib(String content) {
        try {
            ParserResult result = new BibtexParser(preferences.getImportFormatPreferences()).parse(Reader.of(content));
            return result.isInvalid() ? Optional.empty() : Optional.of(result.getDatabaseContext());
        } catch (IOException e) {
            LOGGER.warn("Could not parse the .bib mirror", e);
            return Optional.empty();
        }
    }

    /// The enrichment mutates entries of the tab's library, so it must not outlive the tab.
    private static void cancelOnClose(LibraryTab libraryTab, PdfEnrichmentTask enrichment) {
        EventHandler<Event> onClosed = libraryTab.getOnClosed();
        libraryTab.setOnClosed(event -> {
            enrichment.cancel();
            onClosed.handle(event);
        });
    }
}
