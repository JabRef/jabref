package org.jabref.gui;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ListProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;

import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.autocompleter.AutoCompletePreferences;
import org.jabref.gui.autocompleter.PersonNameSuggestionProvider;
import org.jabref.gui.autocompleter.SuggestionProvider;
import org.jabref.gui.autocompleter.SuggestionProviders;
import org.jabref.gui.autosaveandbackup.AutosaveManager;
import org.jabref.gui.autosaveandbackup.BackupManager;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.DatabaseChangeList;
import org.jabref.gui.collab.DatabaseChangeMonitor;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.dialogs.AutosaveUiManager;
import org.jabref.gui.exporter.SaveDatabaseAction;
import org.jabref.gui.externalfiles.AutoRenameFileOnEntryChange;
import org.jabref.gui.externalfiles.ImportHandler;
import org.jabref.gui.fieldeditors.LinkedFileViewModel;
import org.jabref.gui.git.GitDiffDialogView;
import org.jabref.gui.git.GitPullScheduler;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.importer.actions.LibraryMigrationAction;
import org.jabref.gui.importer.actions.OpenDatabaseAction;
import org.jabref.gui.linkedfile.DeleteFileAction;
import org.jabref.gui.maintable.BibEntryTableViewModel;
import org.jabref.gui.maintable.MainTable;
import org.jabref.gui.maintable.MainTableDataModel;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.shared.SharedDatabaseCleanup;
import org.jabref.gui.shared.SharedDatabaseUIManager;
import org.jabref.gui.undo.GuiUndoManager;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.gui.util.ControlHelper;
import org.jabref.gui.util.InsertUtil;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.citationstyle.CitationStyleCache;
import org.jabref.logic.command.CommandSelectionTab;
import org.jabref.logic.git.diff.GitDiffChecker;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.importer.FetcherClientException;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.importer.FetcherServerException;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.pdf.FileAnnotationCache;
import org.jabref.logic.search.SearchBackend;
import org.jabref.logic.search.SearchContext;
import org.jabref.logic.search.inmemory.InMemoryLuceneSearchBackend;
import org.jabref.logic.search.sqlbased.IndexManager;
import org.jabref.logic.search.sqlbased.PostgresServer;
import org.jabref.logic.search.sqlbased.SqlSearchBackend;
import org.jabref.logic.shared.DatabaseLocation;
import org.jabref.logic.shared.DatabaseSynchronizer;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.CoarseChangeFilter;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.FileSnapshot;
import org.jabref.logic.util.io.FileUtil;
import org.jabref.model.FieldChange;
import org.jabref.model.TransferInformation;
import org.jabref.model.TransferMode;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.database.event.BibDatabaseContextChangedEvent;
import org.jabref.model.database.event.EntriesAddedEvent;
import org.jabref.model.database.event.EntriesRemovedEvent;
import org.jabref.model.entry.Author;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.event.EntriesEvent;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.event.MetaDataChangeSource;
import org.jabref.model.metadata.event.MetaDataChangedEvent;
import org.jabref.model.search.query.SearchQuery;
import org.jabref.model.search.query.SearchResults;
import org.jabref.model.undo.UndoableRemoveEntries;
import org.jabref.model.util.DummyFileUpdateMonitor;
import org.jabref.model.util.FileUpdateMonitor;

import com.airhacks.afterburner.injection.Injector;
import com.google.common.eventbus.Subscribe;
import com.tobiasdiez.easybind.EasyBind;
import com.tobiasdiez.easybind.Subscription;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.jabref.gui.util.InsertUtil.addEntriesWithFeedback;

/// Represents the ui area where the notifier pane, the library table and the entry editor are shown.
public class LibraryTab extends Tab implements CommandSelectionTab {
    private static final Logger LOGGER = LoggerFactory.getLogger(LibraryTab.class);
    private final LibraryTabContainer tabContainer;
    private final DialogService dialogService;
    private final GuiPreferences preferences;
    private final FileUpdateMonitor fileUpdateMonitor;
    private final StateManager stateManager;
    private final BibEntryTypesManager entryTypesManager;
    private final JournalAbbreviationRepository journalAbbreviationRepository;
    private final NativeDesktop nativeDesktop;

    private final BooleanProperty changedProperty = new SimpleBooleanProperty(false);
    private final NavigationHistory navigationHistory = new NavigationHistory(entry -> this.bibDatabaseContext.getDatabase().getEntryById(entry.getId()).isPresent());
    private final BooleanProperty canGoBackProperty = new SimpleBooleanProperty(false);
    private final BooleanProperty canGoForwardProperty = new SimpleBooleanProperty(false);

    private boolean backOrForwardNavigationActionTriggered = false;
    private boolean ignoreNextSelectionAfterRemoval = false;

    private BibDatabaseContext bibDatabaseContext;

    // All subscribers needing "coarse" change events should use this filter
    // See https://devdocs.jabref.org/code-howtos/eventbus.html for details
    private CoarseChangeFilter coarseChangeFilter;

    private MainTableDataModel tableModel;
    private FileAnnotationCache annotationCache;
    private MainTable mainTable;
    /// The selection at the time of [#suspendSelectionUpdates]; `null` while selection changes are passed on.
    private @Nullable List<BibEntry> suspendedSelection;
    private AutoRenameFileOnEntryChange autoRenameFileOnEntryChange;

    // Indicates whether the tab is loading data using a dataloading task
    // The constructors take care to the right true/false assignment during start.
    private final SimpleBooleanProperty loading = new SimpleBooleanProperty(false);

    // initially, the dialog is loading, not saving
    private volatile boolean saving = false;

    private PersonNameSuggestionProvider searchAutoCompleter;

    private SuggestionProviders suggestionProviders;

    @SuppressWarnings({"FieldCanBeLocal"})
    private Subscription dividerPositionSubscription;

    private final Subscription activeDatabaseSubscription;
    private final ListChangeListener<BibDatabaseContext> openDatabasesListener = _ -> updateTabTitle(changedProperty.getValue());
    private boolean titleListenersRegistered;

    /// Shown instead of the tab's own text, so the count can sit next to the title
    private final Label titleLabel = new Label();
    private final Label entryCountLabel = new Label();
    private Optional<Subscription> entryCountSubscription = Optional.empty();

    /// Set by [#onClosed], so listener registrations still queued behind it are skipped instead of
    /// registering after the cleanup already ran.
    /// Written on the JavaFX application thread while holding the lock of this tab, like [#saving], so that a save
    /// in the background either starts before the tab is closed or not at all.
    private volatile boolean closed;

    /// Set while the user decides whether to discard the changes, and from then on until the tab is closed.
    /// Guarded like [#closed].
    private volatile boolean closing;

    private ListProperty<GroupTreeNode> selectedGroupsProperty;
    private final OptionalObjectProperty<SearchQuery> searchQueryProperty = OptionalObjectProperty.empty();
    private final ReadOnlyObjectWrapper<Optional<SearchResults>> searchResults = new ReadOnlyObjectWrapper<>(Optional.empty());
    private final IntegerProperty resultSize = new SimpleIntegerProperty(0);

    private Optional<DatabaseChangeMonitor> changeMonitor = Optional.empty();

    private BackgroundTask<?> dataLoadingTask;

    static final class SharedDatabaseLoadingCallbacks {
        private final LibraryTab tab;
        private final TaskExecutor taskExecutor;
        private final BiConsumer<LibraryTab, BibDatabaseContext> onSuccess;
        private final Consumer<Exception> onFailure;
        private Optional<BibDatabaseContext> connectedContext = Optional.empty();
        private boolean cancelled;

        SharedDatabaseLoadingCallbacks(LibraryTab tab,
                                       TaskExecutor taskExecutor,
                                       BiConsumer<LibraryTab, BibDatabaseContext> onSuccess,
                                       Consumer<Exception> onFailure) {
            this.tab = tab;
            this.taskExecutor = taskExecutor;
            this.onSuccess = onSuccess;
            this.onFailure = onFailure;
        }

        private void onConnected(BibDatabaseContext bibDatabaseContext) {
            boolean closeContext;
            synchronized (this) {
                closeContext = cancelled;
                if (!closeContext) {
                    connectedContext = Optional.of(bibDatabaseContext);
                }
            }
            if (closeContext) {
                closeSharedDatabase(bibDatabaseContext);
            }
        }

        private void onDatabaseLoadingSucceed(BibDatabaseContext loadedContext) {
            boolean closeContext;
            synchronized (this) {
                closeContext = cancelled;
                connectedContext = Optional.empty();
            }
            if (closeContext) {
                BackgroundTask.wrap(() -> closeSharedDatabase(loadedContext)).executeWith(taskExecutor);
                return;
            }
            if (tab.dropIfAlreadyOpen(loadedContext)) {
                return;
            }
            tab.setDatabaseContext(loadedContext, readCurrentFileState(loadedContext));
            tab.tabContainer.removeSharedDatabaseErrorTabFor(loadedContext);
            Optional.ofNullable(tab.autoCompleterChangedListener).ifPresent(Runnable::run);
            tab.loading.set(false);
            tab.dataLoadingTask = null;
            onSuccess.accept(tab, loadedContext);
        }

        void onDatabaseLoadingFailed(Exception exception) {
            synchronized (this) {
                if (cancelled) {
                    // The user closed the loading tab meanwhile: the attempt is over, no error tab may bring it back
                    return;
                }
            }
            tab.closeWhileLoading();
            onFailure.accept(exception);
        }

        private void cancel() {
            Optional<BibDatabaseContext> contextToClose;
            synchronized (this) {
                cancelled = true;
                contextToClose = connectedContext;
                connectedContext = Optional.empty();
            }
            contextToClose.ifPresent(context -> BackgroundTask.wrap(() -> closeSharedDatabase(context)).executeWith(taskExecutor));
        }
    }

    static final class SharedDatabaseLoadingTask extends BackgroundTask<BibDatabaseContext> {
        private final Callable<BibDatabaseContext> connectionTask;
        private final String databaseName;
        private final SharedDatabaseLoadingCallbacks callbacks;

        SharedDatabaseLoadingTask(Callable<BibDatabaseContext> connectionTask, String databaseName, SharedDatabaseLoadingCallbacks callbacks) {
            this.databaseName = databaseName;
            this.connectionTask = connectionTask;
            this.callbacks = callbacks;
        }

        @Override
        public BibDatabaseContext call() throws Exception {
            BibDatabaseContext bibDatabaseContext = connectionTask.call();
            callbacks.onConnected(bibDatabaseContext);
            return bibDatabaseContext;
        }

        @Override
        public void cancel(boolean mayInterruptIfRunning) {
            super.cancel(mayInterruptIfRunning);
            callbacks.cancel();
        }
    }

    private final ClipBoardManager clipBoardManager;
    private final TaskExecutor taskExecutor;
    private final GitHandlerRegistry gitHandlerRegistry;

    private final AiService aiService;

    private ImportHandler importHandler;
    private SearchContext searchContext;

    private Runnable autoCompleterChangedListener;

    /// If the context is a dummy, the Lucene index should not be created, as both the dummy context and the actual context share the same index path [BibDatabaseContext#getFulltextIndexPath()].
    /// If the index is created for the dummy context, the actual context will not be able to open the index until it is closed by the dummy context.
    /// Closing the index takes time and will slow down opening the library.
    ///
    /// @param isDummyContext Indicates whether the database context is a dummy. A dummy context is used to display a progress indicator while parsing the database.
    private LibraryTab(@NonNull BibDatabaseContext bibDatabaseContext,
                       @NonNull LibraryTabContainer tabContainer,
                       @NonNull DialogService dialogService,
                       AiService aiService,
                       @NonNull GuiPreferences preferences,
                       @NonNull StateManager stateManager,
                       FileUpdateMonitor fileUpdateMonitor,
                       BibEntryTypesManager entryTypesManager,
                       ClipBoardManager clipBoardManager,
                       TaskExecutor taskExecutor,
                       GitHandlerRegistry gitHandlerRegistry,
                       boolean isDummyContext) {
        this.bibDatabaseContext = bibDatabaseContext;
        this.tabContainer = tabContainer;
        this.dialogService = dialogService;
        this.preferences = preferences;
        this.stateManager = stateManager;
        assert bibDatabaseContext.getDatabasePath().isEmpty() || fileUpdateMonitor != null;
        this.fileUpdateMonitor = fileUpdateMonitor;
        this.entryTypesManager = entryTypesManager;
        this.clipBoardManager = clipBoardManager;
        this.taskExecutor = taskExecutor;
        this.gitHandlerRegistry = gitHandlerRegistry;
        this.aiService = aiService;

        this.journalAbbreviationRepository = Injector.instantiateModelOrService(JournalAbbreviationRepository.class);
        this.nativeDesktop = Injector.instantiateModelOrService(NativeDesktop.class);

        getStyleClass().add("library-tab");
        entryCountLabel.getStyleClass().add("tab-entry-count");
        // Hide the count when the user switches it off in the preferences.
        entryCountLabel.visibleProperty().bind(preferences.getWorkspacePreferences().showLibraryTabEntryCountProperty());
        entryCountLabel.managedProperty().bind(entryCountLabel.visibleProperty());
        HBox tabGraphic = new HBox(titleLabel, entryCountLabel);
        tabGraphic.getStyleClass().add("tab-graphic");
        setGraphic(tabGraphic);

        ObservableValue<@Nullable Labeled> tabLabel = tabGraphic.parentProperty().map(parent -> parent instanceof Labeled labeled ? labeled : null);
        titleLabel.textProperty().bind(textProperty());
        titleLabel.textFillProperty().bind(tabLabel.flatMap(Labeled::textFillProperty));
        titleLabel.fontProperty().bind(tabLabel.flatMap(Labeled::fontProperty));
        initializeComponentsAndListeners(isDummyContext, readCurrentFileState(bibDatabaseContext));

        // set LibraryTab ID for drag'n'drop
        // ID content doesn't matter, we only need different tabs to have different ID
        this.setId(Long.valueOf(new Random().nextLong()).toString());

        setOnCloseRequest(this::onCloseRequest);
        setOnClosed(this::onClosed);

        activeDatabaseSubscription = EasyBind.listen(stateManager.activeDatabaseProperty(), (_, _, _) -> {
            if (preferences.getSearchPreferences().isFulltext()) {
                mainTable.getTableModel().refreshSearchMatches();
            }
        });
    }

    public void importCitedEntriesWithDuplicateCheck(List<BibEntry> entries) {
        importHandler.importEntriesWithDuplicateCheckPreservingCitationKeys(entries);
    }

    private void initializeComponentsAndListeners(boolean isDummyContext, @Nullable FileSnapshot initialFileState) {
        if (!isDummyContext) {
            createSearchContext();
        }

        if (tableModel != null) {
            tableModel.unbind();
        }

        this.selectedGroupsProperty = new SimpleListProperty<>(stateManager.getSelectedGroups(bibDatabaseContext));
        this.tableModel = new MainTableDataModel(getBibDatabaseContext(), preferences, taskExecutor, getSearchContext(), selectedGroupsProperty(), searchQueryProperty, resultSizeProperty());
        searchResults.unbind();
        searchResults.bind(tableModel.searchResultsProperty());

        new CitationStyleCache(bibDatabaseContext);
        annotationCache = new FileAnnotationCache(bibDatabaseContext, preferences.getFilePreferences());
        importHandler = new ImportHandler(
                bibDatabaseContext,
                preferences,
                fileUpdateMonitor,
                getUndoManager(),
                stateManager,
                dialogService,
                taskExecutor,
                nativeDesktop);

        setupMainPanel();
        if (bibDatabaseContext.getDatabasePath().isPresent()) {
            resetChangeMonitor(initialFileState);
        }
        setupAutoCompletion();

        this.coarseChangeFilter = new CoarseChangeFilter(bibDatabaseContext);

        this.getDatabase().registerListener(new IndexUpdateListener());

        // ensure that at each addition of a new entry, the entry is added to the groups interface
        this.bibDatabaseContext.getDatabase().registerListener(new GroupTreeListener());
        // ensure that all entry changes mark the panel as changed
        this.bibDatabaseContext.getDatabase().registerListener(this);
        this.bibDatabaseContext.getMetaData().registerListener(this);

        this.getDatabase().registerListener(new UpdateTimestampListener(preferences));

        autoRenameFileOnEntryChange = new AutoRenameFileOnEntryChange(bibDatabaseContext, preferences.getFilePreferences());
        coarseChangeFilter.registerListener(autoRenameFileOnEntryChange);

        aiService.setupDatabase(bibDatabaseContext, isDummyContext);
        // [impl->req~ux.tabs.library-entry-count~1]
        unsubscribeEntryCount();
        entryCountSubscription = Optional.of(BindingsHelper.subscribeSizeForUI(
                bibDatabaseContext.getDatabase().getEntries(),
                count -> entryCountLabel.setText(Integer.toString(count))));

        Platform.runLater(() -> {
            // The tab was closed before this ran: registering now would add listeners no one removes.
            if (closed) {
                return;
            }
            // [impl->req~logic.undo.modified-marker-derived~1]
            changedProperty.bind(journal().hasChangedProperty());
            if (!titleListenersRegistered) {
                EasyBind.subscribe(changedProperty, this::updateTabTitle);
                stateManager.getOpenDatabases().addListener(openDatabasesListener);
                titleListenersRegistered = true;
            }
        });
    }

    private void unsubscribeEntryCount() {
        entryCountSubscription.ifPresent(Subscription::unsubscribe);
        entryCountSubscription = Optional.empty();
    }

    public void setAutoCompleterChangedListener(@NonNull Runnable listener) {
        this.autoCompleterChangedListener = listener;
    }

    private static void addChangedInformation(StringBuilder text) {
        text.append("\n");
        text.append(Localization.lang("The library has been modified."));
    }

    private static void addModeInfo(StringBuilder text, BibDatabaseContext bibDatabaseContext) {
        String mode = bibDatabaseContext.getMode().getFormattedName();
        String modeInfo = "\n%s".formatted(Localization.lang("%0 mode", mode));
        text.append(modeInfo);
    }

    /// Returns an index for a new untitled library to generate names like "untitled (1)", "untitled (2)", etc.
    private int getUntitledLibraryNumber() {
        // Relies on a fact that a fresh "untitled" library doesn't have a path and that new libraries are added at the end of the list.
        // A trick, but works good enough.

        List<LibraryTab> untitledTabs = tabContainer
                .getLibraryTabs()
                .stream()
                .filter(tab -> tab.getBibDatabaseContext().getDatabasePath().isEmpty()
                        && tab.getBibDatabaseContext().getLocation() == DatabaseLocation.LOCAL
                        && tab.getConnectingDatabaseName().isEmpty())
                .toList();

        return untitledTabs.indexOf(this);
    }

    /// The name of the shared database this tab is connecting to; until connected, the tab holds an empty local library.
    private Optional<String> getConnectingDatabaseName() {
        return bibDatabaseContext.getLocation() == DatabaseLocation.LOCAL && dataLoadingTask instanceof SharedDatabaseLoadingTask loadingTask
               ? Optional.of(loadingTask.databaseName)
               : Optional.empty();
    }

    private void addSharedDbInformation(StringBuilder text) {
        getConnectingDatabaseName()
                .or(() -> Optional.ofNullable(bibDatabaseContext.getDBMSSynchronizer()).map(DatabaseSynchronizer::getDBName))
                .ifPresent(text::append);
        text.append(" [");
        text.append(Localization.lang("shared"));
        text.append("]");
    }

    public boolean isLoading() {
        return loading.get();
    }

    private void setDataLoadingTask(BackgroundTask<?> dataLoadingTask) {
        this.loading.set(true);
        this.dataLoadingTask = dataLoadingTask;
    }

    private void onDatabaseLoadingSucceed(ParserResult result) {
        if (result.isInvalid()) {
            // Nothing could be read from the file - the caller has already reported the reason to the user.
            // Keeping the tab would leave an empty, untitled library behind, which the user could accidentally
            // save over the file that failed to load.
            // [impl->req~import.library.unreadable-reported~1]
            // Close first, while dataLoadingTask is still set: confirmClose() treats a tab that is still
            // loading as disposable and drops it. Clearing the task beforehand would instead offer to save
            // the placeholder - over the very file that failed to load - if anything had modified it.
            tabContainer.closeTab(this);
            loading.set(false);
            dataLoadingTask = null;
            return;
        }

        if (dropIfAlreadyOpen(result.getDatabaseContext())) {
            return;
        }

        LibraryMigrationAction migration = new LibraryMigrationAction();
        if (result.getDatabaseContext().getLocation() == DatabaseLocation.SHARED) {
            // A connected shared library already has synchronization listeners.
            try {
                migration.performAction(result, dialogService, preferences);
            } catch (ExecutionException | InterruptedException e) {
                BackgroundTask.wrap(() -> closeSharedDatabase(result.getDatabaseContext())).executeWith(taskExecutor);
                onMigrationFailed(e);
                return;
            }
            if (closed) {
                BackgroundTask.wrap(() -> closeSharedDatabase(result.getDatabaseContext())).executeWith(taskExecutor);
                return;
            }
            finishDatabaseLoading(result);
            return;
        }

        BackgroundTask<ParserResult> migrationTask = BackgroundTask.wrap(() -> {
            migration.performAction(result, dialogService, preferences);
            return result;
        });
        setDataLoadingTask(migrationTask);
        migrationTask.onSuccess(this::finishDatabaseLoading)
                     .onFailure(this::onMigrationFailed)
                     .executeWith(taskExecutor);
    }

    private void finishDatabaseLoading(ParserResult result) {
        if (closed) {
            return;
        }
        OpenDatabaseAction.performPostOpenActions(result, dialogService, preferences);
        if (closed) {
            return;
        }
        setDatabaseContext(result.getDatabaseContext(), result.getLoadedFileState().orElse(null));
        if (result.getChangedOnMigration()) {
            // Rewritten while loading, so there is no step to undo it with. After the context is
            // installed: until then, journal() answers for the loading placeholder, whose journal
            // setDatabaseContext then discards.
            journal().markChanged();
            changeMonitor.ifPresent(DatabaseChangeMonitor::forgetBaseline);
        }
        // Notify listeners that the auto-completer may have changed
        if (autoCompleterChangedListener != null) {
            autoCompleterChangedListener.run();
        }
        LOGGER.trace("loading.set(false);");
        loading.set(false);
        dataLoadingTask = null;
    }

    private void onMigrationFailed(Exception exception) {
        LOGGER.error("Library migration failed", exception);
        closeWhileLoading();
        dialogService.showErrorDialogAndWait(Localization.lang("Open library error"), exception);
    }

    public void createSearchContext() {
        Supplier<SearchBackend> inMemoryFactory = () ->
                new InMemoryLuceneSearchBackend(bibDatabaseContext, preferences.getBibEntryPreferences(), preferences.getFilePreferences(), taskExecutor);
        Supplier<SearchBackend> sqlFactory = () -> {
            try {
                return new SqlSearchBackend(new IndexManager(bibDatabaseContext, taskExecutor, preferences, Injector.instantiateModelOrService(PostgresServer.class)));
            } catch (SQLException e) {
                LOGGER.error("Postgres is not available, searching in memory instead", e);
                return inMemoryFactory.get();
            }
        };
        searchContext = new SearchContext(
                preferences.getSearchPreferences().usePostgresSearchProperty(),
                sqlFactory,
                inMemoryFactory);
        stateManager.setSearchContext(bibDatabaseContext, searchContext);
    }

    public SearchContext getSearchContext() {
        return searchContext;
    }

    public void closeSearchContext() {
        searchContext.close();
    }

    private void onDatabaseLoadingFailed(Exception ex) {
        loading.set(false);

        String title = Localization.lang("Connection error");
        String content = "%s\n\n%s".formatted(ex.getMessage(), Localization.lang("A local copy will be opened."));

        dialogService.showErrorDialogAndWait(title, content, ex);
    }

    private void setDatabaseContext(@NonNull BibDatabaseContext bibDatabaseContext, @Nullable FileSnapshot initialFileState) {
        TabPane tabPane = this.getTabPane();
        boolean isSelectedTab = false;
        BibDatabaseContext previousDatabaseContext = this.bibDatabaseContext;

        if (tabPane == null) {
            LOGGER.debug("User interrupted loading. Not showing any library.");
            return;
        }
        Tab selectedTab = tabPane.getSelectionModel().getSelectedItem();
        if (selectedTab == this) {
            isSelectedTab = true;
        }

        stateManager.getOpenDatabases().removeIf(databaseContext -> databaseContext == previousDatabaseContext);

        // The context being replaced is the placeholder this tab showed while the file loaded. Its
        // journal describes a library that is about to stop existing, and nothing else can reach it
        // once the tab moves on, so it goes with the context rather than staying for the session.
        stateManager.removeUndoManager(previousDatabaseContext);
        // Same for its search context: initializeComponentsAndListeners below registers one for the
        // new context, and the old registration would otherwise linger under a uid nobody holds.
        stateManager.removeSearchContext(previousDatabaseContext);

        this.bibDatabaseContext = bibDatabaseContext;

        initializeComponentsAndListeners(false, initialFileState);

        stateManager.getOpenDatabases().add(bibDatabaseContext);

        if (isSelectedTab) {
            if (stateManager.getActiveDatabase().filter(databaseContext -> databaseContext == previousDatabaseContext).isPresent()) {
                stateManager.replaceActiveDatabase(bibDatabaseContext);
            } else {
                stateManager.setActiveDatabase(bibDatabaseContext);
            }
            stateManager.activeTabProperty().set(Optional.of(this));
        }

        installAutosaveManagerAndBackupManager();
    }

    public void installAutosaveManagerAndBackupManager() {
        if (isDatabaseReadyForAutoSave(bibDatabaseContext)) {
            AutosaveUiManager autosaveUiManager = new AutosaveUiManager(this, dialogService, preferences, entryTypesManager, stateManager, journalAbbreviationRepository);
            AutosaveManager.start(bibDatabaseContext, coarseChangeFilter, autosaveUiManager::save);
        }
        if (isDatabaseReadyForBackup(bibDatabaseContext) && preferences.getFilePreferences().shouldCreateBackup()) {
            BackupManager.start(this, bibDatabaseContext, coarseChangeFilter, Injector.instantiateModelOrService(BibEntryTypesManager.class), preferences);
        }

        GitPullScheduler.start(bibDatabaseContext,
                dialogService,
                preferences,
                stateManager,
                taskExecutor,
                gitHandlerRegistry,
                this::isModified,
                nativeDesktop);
    }

    /// See [DatabaseChangeMonitor#isReviewPending].
    public boolean isReviewPending() {
        return changeMonitor.map(DatabaseChangeMonitor::isReviewPending).orElse(false);
    }

    public boolean hasUnreadableExternalChanges() {
        return changeMonitor.map(DatabaseChangeMonitor::hasUnreadableExternalChanges).orElse(false);
    }

    /// See [DatabaseChangeMonitor#reviewPendingChanges].
    public boolean reviewPendingChanges() {
        return changeMonitor.map(DatabaseChangeMonitor::reviewPendingChanges).orElse(true);
    }

    public boolean isAutosaveEnabled() {
        return isDatabaseReadyForAutoSave(bibDatabaseContext);
    }

    private boolean isDatabaseReadyForAutoSave(BibDatabaseContext context) {
        return ((context.getLocation() == DatabaseLocation.SHARED)
                || ((context.getLocation() == DatabaseLocation.LOCAL)
                && preferences.getLibraryPreferences().shouldAutoSave()))
                && context.getDatabasePath().isPresent();
    }

    private boolean isDatabaseReadyForBackup(BibDatabaseContext context) {
        return (context.getLocation() == DatabaseLocation.LOCAL) && context.getDatabasePath().isPresent();
    }

    /// Sets the title of the tab modification-asterisk filename – path-fragment
    ///
    /// The modification-asterisk (*) is shown if the file was modified since last save (path-fragment is only shown if filename is not (globally) unique)
    ///
    /// Example: *jabref-authors.bib – testbib
    public void updateTabTitle(boolean isChanged) {
        boolean isAutosaveEnabled = preferences.getLibraryPreferences().shouldAutoSave();

        DatabaseLocation databaseLocation = getConnectingDatabaseName().isPresent() ? DatabaseLocation.SHARED : bibDatabaseContext.getLocation();
        Optional<Path> file = bibDatabaseContext.getDatabasePath();

        StringBuilder tabTitle = new StringBuilder();
        StringBuilder toolTipText = new StringBuilder();

        if (file.isPresent()) {
            // Modification asterisk
            if (isChanged && !isAutosaveEnabled) {
                tabTitle.append('*');
            }

            Path databasePath = file.get();
            tabTitle.append(databasePath.getFileName().toString());
            Optional<String> uniquePathPart = FileUtil.getUniquePathDirectory(stateManager.getAllDatabasePaths(), databasePath);
            // Unicode codepoint deliberately chosen to avoid semantical confusion
            uniquePathPart.ifPresent(part -> tabTitle.append(" \u2013 ").append(part));
            toolTipText.append(databasePath.toAbsolutePath());

            if (databaseLocation == DatabaseLocation.SHARED) {
                tabTitle.append(" \u2013 ");
                addSharedDbInformation(tabTitle);
                toolTipText.append(' ');
                addSharedDbInformation(toolTipText);
            }

            // Database mode
            addModeInfo(toolTipText, bibDatabaseContext);

            // Changed information (tooltip)
            if (isChanged && !isAutosaveEnabled) {
                addChangedInformation(toolTipText);
            }
        } else {
            if (databaseLocation == DatabaseLocation.LOCAL) {
                tabTitle.append('*');
                int untitledNumber = getUntitledLibraryNumber();
                if (untitledNumber > 0) {
                    tabTitle.append(Localization.lang("untitled (%0)", Integer.toString(untitledNumber)));
                } else {
                    tabTitle.append(Localization.lang("untitled"));
                }
            } else {
                addSharedDbInformation(tabTitle);
                addSharedDbInformation(toolTipText);
            }
            addModeInfo(toolTipText, bibDatabaseContext);
            if ((databaseLocation == DatabaseLocation.LOCAL) && bibDatabaseContext.getDatabase().hasEntries()) {
                addChangedInformation(toolTipText);
            }
        }

        IconTheme.JabRefIcons icon = tabIcon(databaseLocation, bibDatabaseContext.getMode());
        UiTaskExecutor.runInJavaFXThread(() -> {
            textProperty().setValue(tabTitle.toString());
            setTooltip(new Tooltip(toolTipText.toString()));
            if (titleLabel.getGraphic() == null || !icon.matches(titleLabel.getGraphic())) {
                Node graphic = icon.getGraphicNode();
                graphic.getStyleClass().add("tab-icon");
                titleLabel.setGraphic(graphic);
            }
        });
    }

    // [impl->req~ux.tabs.library-kind-icon~1]
    static IconTheme.JabRefIcons tabIcon(DatabaseLocation location, BibDatabaseMode mode) {
        if (location == DatabaseLocation.SHARED) {
            return IconTheme.JabRefIcons.SHARED_DATABASE_LIBRARY;
        }
        return mode == BibDatabaseMode.BIBLATEX ? IconTheme.JabRefIcons.BIBLATEX_LIBRARY : IconTheme.JabRefIcons.BIBTEX_LIBRARY;
    }

    /// Marks the changes the journal does not know about, so that [#changedProperty] can derive
    /// the rest from it.
    ///
    /// Both kinds of change say where they came from, and the marker follows that: an entry
    /// pushed in from a shared database and a setting written by something that recorded nothing
    /// can only be taken back by saving, so they mark. A change the journal is behind is described
    /// by a step, so undoing it brings the library back to the saved position and the marker
    /// clears itself.
    ///
    /// Saying nothing counts as unrecorded, which is the safe answer: it costs an asterisk on a
    /// library that does not need saving, never a library closing without asking.
    @Subscribe
    public void listen(BibDatabaseContextChangedEvent event) {
        boolean unrecorded = ((event instanceof MetaDataChangedEvent metaDataChangedEvent)
                && (metaDataChangedEvent.getSource() == MetaDataChangeSource.LOCAL))
                || ((event instanceof EntriesEvent entriesEvent)
                && (entriesEvent.getEntriesEventSource() == EntriesEventSource.SHARED));
        if (unrecorded) {
            journal().markChanged();
        }
        // The mode lives in the metadata, and a change of it while the library is already dirty does
        // not move changedProperty, so the icon has to be refreshed from here.
        if (event instanceof MetaDataChangedEvent) {
            updateTabTitle(changedProperty.get());
        }
    }

    /// Refreshes navigation button states when entries are removed from the library.
    /// Entries remain in the history stack so an undo makes them reachable again.
    @Subscribe
    public void listen(EntriesRemovedEvent event) {
        UiTaskExecutor.runNowOrInJavaFXThread(() -> {
            List<BibEntry> selected = getSelectedEntries();
            boolean deletedSelectedEntry = event.getBibEntries().stream()
                                                .anyMatch(removed -> selected.stream().anyMatch(sel -> sel.getId().equals(removed.getId())));
            if (deletedSelectedEntry) {
                ignoreNextSelectionAfterRemoval = true;
            }
            updateNavigationState();
        });
    }

    /// Refreshes navigation button states when entries are added back (e.g., via undo or shared database sync).
    @Subscribe
    public void listen(EntriesAddedEvent event) {
        Platform.runLater(this::updateNavigationState);
    }

    /// Returns a collection of suggestion providers, which are populated from the current library.
    public SuggestionProviders getSuggestionProviders() {
        return suggestionProviders;
    }

    public void registerUndoableChanges(List<FieldChange> changes) {
        getUndoManager().addEdit(Localization.lang("Save actions"), edit -> edit.addAll(changes));
    }

    private void createMainTable() {
        mainTable = new MainTable(tableModel,
                this,
                tabContainer,
                bibDatabaseContext,
                preferences,
                dialogService,
                stateManager,
                preferences.getKeyBindingRepository(),
                journalAbbreviationRepository,
                clipBoardManager,
                entryTypesManager,
                taskExecutor,
                importHandler,
                nativeDesktop);

        // Add the listener that binds selection to state manager (TODO: should be replaced by proper JavaFX binding as soon as table is implemented in JavaFX)
        // content binding between StateManager#getselectedEntries and mainTable#getSelectedEntries does not work here as it does not trigger the ActionHelper#needsEntriesSelected checker for the menubar
        mainTable.addSelectionListener(event -> {
            if (suspendedSelection == null) {
                List<BibEntry> entries = event.getList().stream().map(BibEntryTableViewModel::getEntry).toList();
                onSelectionChanged(entries, event);
            }
        });
    }

    private void onSelectionChanged(List<BibEntry> entries) {
        onSelectionChanged(entries, null);
    }

    private void onSelectionChanged(List<BibEntry> entries, ListChangeListener.@Nullable Change<? extends BibEntryTableViewModel> event) {
        stateManager.setSelectedEntries(entries);

        if (entries.isEmpty()) {
            // an empty selection isn't a navigational step, so we don't alter the history list
            // this avoids adding a "null" entry to the back/forward stack
            // we just refresh the UI button states to ensure they are consistent with the latest history.
            ignoreNextSelectionAfterRemoval = false;
            updateNavigationState();
            return;
        }
        BibEntry anchorEntry = (event != null) ? resolveAnchorEntry(event, entries) : entries.getLast();
        newSelectionShowing(entries, anchorEntry);
    }

    /// Changing many entries at once clears the selection of the table. A change the user did not make must not do
    /// that, so call this before applying such a change, and [#resumeSelectionUpdates] afterwards.
    public void suspendSelectionUpdates() {
        suspendedSelection = mainTable.getSelectedEntries();
    }

    /// Selects the entries again that were selected before, and reports the selection only if it is a different one.
    public void resumeSelectionUpdates() {
        List<BibEntry> previousSelection = suspendedSelection;
        if (previousSelection == null) {
            return;
        }
        mainTable.restoreSelection(previousSelection);
        suspendedSelection = null;
        List<BibEntry> selection = mainTable.getSelectedEntries();
        if (!selection.equals(previousSelection)) {
            onSelectionChanged(selection);
        }
    }

    public void setupMainPanel() {
        createMainTable();
        setContent(mainTable);

        if (bibDatabaseContext.getDatabasePath().isEmpty() && bibDatabaseContext.getDatabase().hasEntries()) {
            // An imported library with entries needs a save to get its own file.
            journal().markChanged();
        }
    }

    /// Set up autocompletion for this database
    private void setupAutoCompletion() {
        AutoCompletePreferences autoCompletePreferences = preferences.getAutoCompletePreferences();
        if (autoCompletePreferences.shouldAutoComplete()) {
            suggestionProviders = new SuggestionProviders(
                    getDatabase(),
                    journalAbbreviationRepository,
                    autoCompletePreferences);
        } else {
            // Create empty suggestion providers if auto-completion is deactivated
            suggestionProviders = new SuggestionProviders();
        }
        searchAutoCompleter = new PersonNameSuggestionProvider(FieldFactory.getPersonNameFields(), getDatabase());
    }

    public SuggestionProvider<Author> getAutoCompleter() {
        return searchAutoCompleter;
    }

    public void showAndEdit(@NonNull BibEntry entry) {
        this.clearAndSelect(entry);
        stateManager.getEditorShowing().setValue(true);
    }

    /// This method selects the given entry, and scrolls it into view in the table. If an entryEditor is shown, it is given focus afterwards.
    public void clearAndSelect(@NonNull BibEntry bibEntry) {
        mainTable.clearAndSelect(bibEntry);
    }

    @Override
    public void clearAndSelect(final List<BibEntry> bibEntries) {
        mainTable.clearAndSelect(bibEntries);
    }

    public void selectPreviousEntry() {
        mainTable.getSelectionModel().clearAndSelect(mainTable.getSelectionModel().getSelectedIndex() - 1);
    }

    public void selectNextEntry() {
        mainTable.getSelectionModel().clearAndSelect(mainTable.getSelectionModel().getSelectedIndex() + 1);
    }

    /// Put an asterisk behind the filename to indicate the database has changed.

    public BibDatabase getDatabase() {
        return bibDatabaseContext.getDatabase();
    }

    /// Initializes a pop-up dialog box to confirm whether the user wants to delete the selected entry
    /// Keep track of user preference:
    /// if the user prefers not to ask before deleting, delete the selected entry without displaying the dialog box
    ///
    /// @param numberOfEntries number of entries user is selecting
    /// @return true if user confirm to delete entry
    private boolean showDeleteConfirmationDialog(int numberOfEntries) {
        if (preferences.getWorkspacePreferences().shouldConfirmDelete()) {
            String title = Localization.lang("Delete entry");
            String message = Localization.lang("Really delete the selected entry?");
            String okButton = Localization.lang("Delete entry");
            String cancelButton = Localization.lang("Keep entry");
            if (numberOfEntries > 1) {
                title = Localization.lang("Delete multiple entries");
                message = Localization.lang("Really delete the %0 selected entries?", Integer.toString(numberOfEntries));
                okButton = Localization.lang("Delete entries");
                cancelButton = Localization.lang("Keep entries");
            }

            return dialogService.showConfirmationDialogWithOptOutAndWait(
                    title,
                    message,
                    okButton,
                    cancelButton,
                    Localization.lang("Do not ask again"),
                    optOut -> preferences.getWorkspacePreferences().setConfirmDelete(!optOut));
        } else {
            return true;
        }
    }

    public boolean requestClose() {
        if (bibDatabaseContext.getLocation() == DatabaseLocation.LOCAL) {
            if (isModified()) {
                synchronized (this) {
                    closing = true;
                }
                boolean confirmed = false;
                try {
                    confirmed = confirmClose();
                } finally {
                    if (!confirmed) {
                        cancelClose();
                    }
                }
                return confirmed;
            }
        }
        return true;
    }

    /// To be called if the tab stays open after all, although [#requestClose] may have agreed to closing it.
    public void cancelClose() {
        synchronized (this) {
            if (!closing) {
                return;
            }
            closing = false;
        }
        if (isModified()) {
            // Makes up for an autosave refused in the meantime
            AutosaveManager.requestSave(bibDatabaseContext);
        }
    }

    /// Ask if the user really wants to close the given database.
    /// Offers to save or discard the changes -- or return to the library
    ///
    /// @return `true` if the user chooses to close the database
    private boolean confirmClose() {
        // Database could not have been changed, since it is still loading
        if (dataLoadingTask != null) {
            dataLoadingTask.cancel();
            loading.setValue(false);
            return true;
        }

        String filename = getBibDatabaseContext()
                .getDatabasePath()
                .map(Path::toAbsolutePath)
                .map(Path::toString)
                .orElse(Localization.lang("untitled"));

        // LEFT: same position on every platform's button order, and never the default button
        ButtonType showDiff = new ButtonType(Localization.lang("Show diff"), ButtonBar.ButtonData.LEFT);
        ButtonType saveChanges = new ButtonType(Localization.lang("Save changes"), ButtonBar.ButtonData.YES);
        ButtonType discardChanges = new ButtonType(Localization.lang("Discard changes"), ButtonBar.ButtonData.NO);
        ButtonType returnToLibrary = new ButtonType(Localization.lang("Return to library"), ButtonBar.ButtonData.CANCEL_CLOSE);

        FXDialog dialog = new FXDialog(Alert.AlertType.CONFIRMATION, Localization.lang("Save before closing"), true);
        dialog.setHeaderText(null);
        dialog.setResizable(true);
        TextArea content = new TextArea(Localization.lang("Library '%0' has been modified.", filename));
        content.setWrapText(true);
        dialog.getDialogPane().setContent(content);
        dialog.getButtonTypes().setAll(showDiff, saveChanges, discardChanges, returnToLibrary);
        // Consuming the action keeps the dialog open: the diff is informational, the user still has to decide
        dialog.getDialogPane().lookupButton(showDiff).addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            showDiffToSavedFile((Button) dialog.getDialogPane().lookupButton(showDiff));
        });

        Optional<ButtonType> response = dialogService.showCustomDialogAndWait(dialog);
        if (response.isEmpty()) {
            return true;
        }
        ButtonType buttonType = response.get();

        if (buttonType.equals(returnToLibrary)) {
            return false;
        }

        if (buttonType.equals(saveChanges)) {
            try {
                SaveDatabaseAction saveAction = new SaveDatabaseAction(this, dialogService, preferences, entryTypesManager, stateManager, journalAbbreviationRepository);
                SaveDatabaseAction.SaveResult saveResult = saveAction.save();
                if (saveResult == SaveDatabaseAction.SaveResult.SUCCESS) {
                    return true;
                }
                if (saveResult == SaveDatabaseAction.SaveResult.ALREADY_SAVING) {
                    // Closing now could end JabRef before the running autosave has written the file
                    dialogService.notify(Localization.lang("The library is currently being saved. Please try again."));
                    return false;
                }
                // The action was either canceled or unsuccessful.
                dialogService.notify(Localization.lang("Unable to save library"));
            } catch (Throwable ex) {
                LOGGER.error("A problem occurred when trying to save the file", ex);
                dialogService.showErrorDialogAndWait(Localization.lang("Save library"), Localization.lang("Could not save file."), ex);
            }
            // Save was cancelled or an error occurred.
            return false;
        }

        if (buttonType.equals(discardChanges)) {
            BackupManager.discardBackup(bibDatabaseContext, preferences.getFilePreferences().getBackupDirectory());
            return true;
        }

        return false;
    }

    /// Shows the unsaved in-memory changes compared to the file on disk (or to an empty library if never saved).
    // [impl->req~ux.close.show-diff~1]
    // [impl->req~ux.library-comparison.background~1]
    private void showDiffToSavedFile(Button button) {
        var task = SavedLibrarySnapshot.createTask(bibDatabaseContext)
                                       .then(currentLibrary -> BackgroundTask.wrap(() -> {
                                           BibDatabaseContext savedLibrary = currentLibrary.getDatabasePath()
                                                                                           .map(this::parseSavedFile)
                                                                                           .orElseGet(BibDatabaseContext::empty);
                                           List<DatabaseChange> changes = DatabaseChangeList.compareAndGetChanges(savedLibrary, currentLibrary, entryTypesManager, null);
                                           return new SavedFileDiff(savedLibrary, currentLibrary, changes);
                                       }))
                                       .onSuccess(this::showDiffDialog)
                                       .onFailure(this::showDiffError);
        ControlHelper.executeWithProgress(button, Localization.lang("Calculating differences..."), task, taskExecutor);
    }

    /// Parses the file on disk; its TeX groups must not register with the shared file monitor because the snapshot is discarded after the diff.
    private BibDatabaseContext parseSavedFile(Path path) {
        try {
            return GitDiffChecker.checkSavedWorkingTreeVersion(path, preferences.getImportFormatPreferences(), new DummyFileUpdateMonitor());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @NullMarked
    private record SavedFileDiff(BibDatabaseContext savedLibrary, BibDatabaseContext currentLibrary, List<DatabaseChange> changes) {
    }

    private void showDiffDialog(SavedFileDiff diff) {
        if (!tabContainer.getLibraryTabs().contains(this)) {
            return;
        }
        dialogService.showCustomDialogAndWait(new GitDiffDialogView(diff.changes(), diff.savedLibrary(), diff.currentLibrary(),
                Localization.lang("Saved file"), Localization.lang("Unsaved changes")));
    }

    private void showDiffError(Exception exception) {
        LOGGER.error("Could not read saved library for diff", exception);
        dialogService.showErrorDialogAndWait(Localization.lang("Show diff"), Localization.lang("Could not read file."), exception);
    }

    private void onCloseRequest(Event event) {
        if (!requestClose()) {
            event.consume();
        }
    }

    /// Perform necessary cleanup when this Library is closed.
    ///
    /// Cleanup steps catch [Throwable]: anything escaping (e.g., a [NoClassDefFoundError] when the classpath
    /// has vanished under a running JVM) aborts the tab close, leaving JabRef unclosable behind a recurring
    /// uncaught-exception dialog. Closing must always succeed, so even fatal errors are only logged here.
    private void onClosed(Event event) {
        synchronized (this) {
            closed = true;
        }
        if (dataLoadingTask != null) {
            dataLoadingTask.cancel();
        }
        if (bibDatabaseContext.getLocation() == DatabaseLocation.SHARED) {
            SharedDatabaseCleanup.close(bibDatabaseContext, taskExecutor);
        }
        try {
            changeMonitor.ifPresent(DatabaseChangeMonitor::unregister);
        } catch (Throwable e) {
            LOGGER.error("Problem when closing change monitor", e);
        }
        // Dropped before closing, so a failing backend shutdown cannot skip it: the registration keeps
        // the context reachable from the StateManager, and its backend factories capture this tab.
        stateManager.removeSearchContext(bibDatabaseContext);
        try {
            if (searchContext != null) {
                searchContext.close();
            }
        } catch (Throwable e) {
            LOGGER.error("Problem when closing search context", e);
        }

        stateManager.removeUndoManager(bibDatabaseContext);

        try {
            stateManager.closeAiChatWindows(bibDatabaseContext);
        } catch (RuntimeException e) {
            LOGGER.error("Problem when closing AI chat windows", e);
        }
        try {
            aiService.releaseLibrary(bibDatabaseContext);
        } catch (RuntimeException e) {
            LOGGER.error("Problem when releasing AI chat histories", e);
        }

        try {
            AutosaveManager.shutdown(bibDatabaseContext);
        } catch (Throwable e) {
            LOGGER.error("Problem when shutting down autosave manager", e);
        }
        try {
            BackupManager.shutdown(bibDatabaseContext,
                    preferences.getFilePreferences().getBackupDirectory(),
                    preferences.getFilePreferences().shouldCreateBackup());
        } catch (Throwable e) {
            LOGGER.error("Problem when shutting down backup manager", e);
        }

        try {
            GitPullScheduler.shutdown(bibDatabaseContext);
        } catch (RuntimeException e) {
            LOGGER.error("Problem when shutting down Git pull scheduler", e);
        }

        if (mainTable != null) {
            mainTable.dispose();
        }

        if (tableModel != null) {
            tableModel.unbind();
        }

        searchResults.unbind();

        if (autoRenameFileOnEntryChange != null) {
            coarseChangeFilter.unregisterListener(autoRenameFileOnEntryChange);
        }

        activeDatabaseSubscription.unsubscribe();
        unsubscribeEntryCount();
        entryCountLabel.visibleProperty().unbind();
        entryCountLabel.managedProperty().unbind();
        stateManager.getOpenDatabases().removeListener(openDatabasesListener);

        // clean up the groups map
        stateManager.clearSelectedGroups(bibDatabaseContext);
    }

    /// Decided here, on the JavaFX thread, once the connection is established: checks before connecting cannot see
    /// concurrent connection attempts. A duplicate closes this tab and shows the tab already connected instead.
    /// The redundant connection is closed in the background, as shutting down its synchronizer may block.
    // [impl->req~shared-database.single-tab~1]
    private boolean dropIfAlreadyOpen(BibDatabaseContext loadedContext) {
        if (loadedContext.getLocation() != DatabaseLocation.SHARED) {
            return false;
        }
        Optional<LibraryTab> alreadyOpen = SharedDatabaseUIManager.findOpenTab(
                tabContainer,
                loadedContext.getDBMSSynchronizer().getConnectionProperties(),
                Optional.of(this));
        alreadyOpen.ifPresent(other -> {
            LOGGER.info("Shared database {} is already open in another tab, dropping the second connection", loadedContext.getDBMSSynchronizer().getDBName());
            BackgroundTask.wrap(() -> closeSharedDatabase(loadedContext)).executeWith(taskExecutor);
            closeWhileLoading();
            tabContainer.showLibraryTab(other);
        });
        return alreadyOpen.isPresent();
    }

    /// Closes this tab before its loading task is dropped: until loading succeeded, the tab holds an empty placeholder,
    /// and only a loading tab is closed without offering to save it (see [#confirmClose()]).
    void closeWhileLoading() {
        loading.set(false);
        tabContainer.closeTab(this);
        dataLoadingTask = null;
    }

    private static void closeSharedDatabase(BibDatabaseContext bibDatabaseContext) {
        bibDatabaseContext.convertToLocalDatabase();
        bibDatabaseContext.getDBMSSynchronizer().closeSharedDatabase();
        bibDatabaseContext.clearDBMSSynchronizer();
    }

    /// Get an array containing the currently selected entries. The array is stable and not changed if the selection changes
    ///
    /// @return A list containing the selected entries. Is never null.
    public List<BibEntry> getSelectedEntries() {
        return mainTable.getSelectedEntries();
    }

    @Override
    public BibDatabaseContext getBibDatabaseContext() {
        return this.bibDatabaseContext;
    }

    public boolean isSaving() {
        return saving;
    }

    public void setSaving(boolean saving) {
        boolean finishedAfterClosing;
        synchronized (this) {
            this.saving = saving;
            finishedAfterClosing = closed && !saving;
        }
        if (finishedAfterClosing) {
            // Recording the save has brought back the undo manager that closing the tab had removed
            stateManager.removeUndoManager(bibDatabaseContext);
        }
    }

    /// Whether the user may have discarded the changes, so that they must not be saved automatically anymore.
    public boolean isClosingOrClosed() {
        return closing || closed;
    }

    public ObservableBooleanValue getLoading() {
        return loading;
    }

    /// The journal to record a change to this library on.
    ///
    /// Recording is what a tab's collaborators do with the journal. The few classes that undo, redo
    /// or track the saved position name the library to the state manager instead.
    public UndoManager getUndoManager() {
        return journal();
    }

    private GuiUndoManager journal() {
        return stateManager.getUndoManager(bibDatabaseContext);
    }

    public MainTable getMainTable() {
        return mainTable;
    }

    public ListProperty<GroupTreeNode> selectedGroupsProperty() {
        return selectedGroupsProperty;
    }

    public OptionalObjectProperty<SearchQuery> searchQueryProperty() {
        return searchQueryProperty;
    }

    public ReadOnlyObjectProperty<Optional<SearchResults>> searchResultsProperty() {
        return searchResults.getReadOnlyProperty();
    }

    public IntegerProperty resultSizeProperty() {
        return resultSize;
    }

    public FileAnnotationCache getAnnotationCache() {
        return annotationCache;
    }

    @Nullable
    private static FileSnapshot readCurrentFileState(BibDatabaseContext context) {
        return context.getDatabasePath().map(FileSnapshot::read).orElse(null);
    }

    public void resetChangeMonitor() {
        resetChangeMonitor(readCurrentFileState(bibDatabaseContext));
    }

    private void resetChangeMonitor(@Nullable FileSnapshot initialFileState) {
        changeMonitor.ifPresent(DatabaseChangeMonitor::unregister);
        assert bibDatabaseContext.getDatabasePath().isEmpty() || fileUpdateMonitor != null;
        changeMonitor = Optional.of(new DatabaseChangeMonitor(bibDatabaseContext,
                fileUpdateMonitor,
                taskExecutor,
                dialogService,
                preferences,
                entryTypesManager,
                getUndoManager(),
                stateManager,
                this,
                nativeDesktop,
                initialFileState));
    }

    public Optional<FileSnapshot> getAutosaveFileState() {
        return changeMonitor.flatMap(DatabaseChangeMonitor::getAutosaveFileState);
    }

    /// Pauses file comparisons during a save while keeping the file watcher registered.
    ///
    /// @return the expected snapshot for a save to the current path that would replace the version behind an open review
    public Optional<FileSnapshot> suspendChangeMonitor() {
        return changeMonitor.flatMap(DatabaseChangeMonitor::suspendChangeDetection);
    }

    /// Resuming also scans for external changes that arrived while the monitor was suspended, e.g. a concurrent write
    /// that aborted the suspended save — the standard external-changes review flow is offered for them.
    public void resumeChangeMonitor() {
        // Resuming only starts a scan in the background, so closing the tab hardly has to wait for the lock
        synchronized (this) {
            if (closed) {
                // The save outlived the tab: there is no library left to offer external changes for
                return;
            }
            changeMonitor.ifPresent(DatabaseChangeMonitor::resumeChangeDetection);
        }
    }

    public void insertEntry(final BibEntry bibEntry) {
        insertEntries(List.of(bibEntry));
    }

    /// Inserts the given entries into the database and updates the UI accordingly.
    ///
    /// For single-entry imports, the entry is selected and optionally opened in the editor
    /// (based on user preferences), which adds it to the navigation history.
    ///
    /// For bulk imports (multiple entries), individual entry focus is skipped.
    ///  This prevents pollution of the navigation history with
    /// entries the user never explicitly clicked on.
    ///
    /// This behavior addresses an issue where bulk imports were creating "ghost"
    /// navigation history entries.
    ///
    /// @param entries the list of entries to insert; must not be empty
    public void insertEntries(final List<BibEntry> entries) {
        if (entries.isEmpty()) {
            return;
        }

        // One step, opened by importCleanedEntries around the insert, so that the automatic
        // assignment it sets off is recorded inside it rather than as a second step.
        importHandler.importCleanedEntries(null, entries);
        stateManager.setSelectedEntries(entries);

        // Only show/select individual entry for single-entry imports.
        // For bulk imports (size > 1), we skip the clearAndSelect call.
        // This prevents navigation history pollution because the listener
        // only adds to history when entries.size() == 1.
        if (entries.size() == 1) {
            if (preferences.getEntryEditorPreferences().shouldOpenOnNewEntry()) {
                showAndEdit(entries.getFirst());
            } else {
                clearAndSelect(entries.getFirst());
            }
        }
    }

    public void copyEntry() {
        int entriesCopied = doCopyEntry(TransferMode.COPY, getSelectedEntries());
        if (entriesCopied >= 0) {
            dialogService.notify(Localization.lang("Copied %0 entry(s)", entriesCopied));
        } else {
            dialogService.notify(Localization.lang("Copy failed", entriesCopied));
        }
    }

    private int doCopyEntry(TransferMode transferMode, List<BibEntry> selectedEntries) {
        if (selectedEntries.isEmpty()) {
            return 0;
        }

        List<BibtexString> stringConstants = bibDatabaseContext.getDatabase().getUsedStrings(selectedEntries);
        try {
            clipBoardManager.setContent(transferMode, bibDatabaseContext, selectedEntries, entryTypesManager, stringConstants);
            return selectedEntries.size();
        } catch (IOException e) {
            LOGGER.error("Error while copying selected entries to clipboard.", e);
            return -1;
        }
    }

    public void pasteEntry() {
        String content = ClipBoardManager.getContents();
        List<BibEntry> entriesToAdd = importHandler.handleBibTeXData(content);
        if (entriesToAdd.isEmpty()) {
            entriesToAdd = handleNonBibTeXStringData(content);
        }
        if (entriesToAdd.isEmpty()) {
            return;
        }
        // Now, the BibEntries to add are known
        // The definitive insertion needs to happen now.
        addEntriesWithFeedback(
                clipBoardManager.getJabRefClipboardTransferData().orElse(null),
                entriesToAdd,
                bibDatabaseContext,
                params -> Localization.lang("Pasted %0 entry(s) to %1", params),
                params -> Localization.lang("Pasted %0 entry(s) to %1. %2 were skipped", params),
                dialogService,
                importHandler,
                stateManager
        );
    }

    private List<BibEntry> handleNonBibTeXStringData(String data) {
        try {
            return this.importHandler.handleStringData(data);
        } catch (FetcherException exception) {
            if (exception instanceof FetcherClientException) {
                dialogService.showInformationDialogAndWait(Localization.lang("Look up identifier"), Localization.lang("No data was found for the identifier"));
            } else if (exception instanceof FetcherServerException) {
                dialogService.showInformationDialogAndWait(Localization.lang("Look up identifier"), Localization.lang("Server not available"));
            } else {
                dialogService.showErrorDialogAndWait(exception);
            }
            BibEntry fallBack = new BibEntry(StandardEntryType.Misc)
                    .withField(StandardField.COMMENT, data);
            return List.of(fallBack);
        }
    }

    public void dropEntry(BibDatabaseContext sourceBibDatabaseContext, List<BibEntry> originalEntries, List<BibEntry> entriesToAdd, TransferMode mode) {
        InsertUtil.FeedbackMessage successMessage;
        InsertUtil.FeedbackMessage partialMessage;
        if (mode == TransferMode.MOVE) {
            successMessage = params -> Localization.lang("Moved %0 entry(s) to %1", params);
            partialMessage = params -> Localization.lang("Moved %0 entry(s) to %1. %2 were skipped", params);
        } else {
            successMessage = params -> Localization.lang("Copied %0 entry(s) to %1", params);
            partialMessage = params -> Localization.lang("Copied %0 entry(s) to %1. %2 were skipped", params);
        }
        addEntriesWithFeedback(
                new TransferInformation(sourceBibDatabaseContext, mode, originalEntries),
                entriesToAdd,
                bibDatabaseContext,
                successMessage,
                partialMessage,
                dialogService,
                importHandler,
                stateManager
        );
    }

    /// Copies the selection to the clipboard, then removes it from the library. The delete is
    /// reached only once the copy has succeeded, so a cut that cannot reach the clipboard leaves
    /// the entries where they are — there is no half-done cut to compensate for.
    public void cutEntry() {
        List<BibEntry> selectedEntries = getSelectedEntries();

        int entriesCopied = doCopyEntry(TransferMode.MOVE, selectedEntries);
        if (entriesCopied < 0) {
            // Nothing to clean up: the clipboard is written only after the entries have been
            // serialized, so a failure leaves it holding whatever the user put there earlier.
            dialogService.notify(Localization.lang("Cut failed"));
            return;
        }

        int entriesDeleted = doDeleteEntry(StandardActions.CUT, selectedEntries);
        dialogService.notify(Localization.lang("Cut %0 entry(s)", entriesDeleted));
    }

    /// Removes the selected entries and files linked to selected entries from the database
    public void deleteEntry() {
        int entriesDeleted = doDeleteEntry(StandardActions.DELETE_ENTRY, mainTable.getSelectedEntries());
        if (entriesDeleted > 0) {
            dialogService.notify(Localization.lang("Deleted %0 entry(s)", entriesDeleted));
        }
    }

    public void deleteEntry(BibEntry entry) {
        doDeleteEntry(StandardActions.DELETE_ENTRY, List.of(entry));
    }

    /// Removes the selected entries and files linked to selected entries from the database
    ///
    /// @param mode If DELETE_ENTRY the user will get asked if he really wants to delete the entries, and it will be localized as "deleted". If true the action will be localized as "cut"
    private int doDeleteEntry(StandardActions mode, List<BibEntry> entries) {
        if (entries.isEmpty()) {
            return 0;
        }
        if (mode == StandardActions.DELETE_ENTRY && !showDeleteConfirmationDialog(entries.size())) {
            return -1;
        }
        List<BibEntry> selected = getSelectedEntries();
        if (entries.stream().anyMatch(removed -> selected.stream().anyMatch(sel -> sel.getId().equals(removed.getId())))) {
            ignoreNextSelectionAfterRemoval = true;
        }

        // Delete selected entries
        getUndoManager().applyEdit(new UndoableRemoveEntries(bibDatabaseContext.getDatabase(), entries));

        if (mode != StandardActions.CUT) {
            List<LinkedFile> linkedFileList = entries.stream()
                                                     .flatMap(entry -> entry.getFiles().stream())
                                                     .distinct()
                                                     .toList();

            if (!linkedFileList.isEmpty()) {
                List<LinkedFileViewModel> viewModels = linkedFileList.stream()
                                                                     .map(linkedFile -> LinkedFileViewModel.fromLinkedFile(linkedFile, null, bibDatabaseContext, null, null, preferences, nativeDesktop))
                                                                     .collect(Collectors.toList());

                new DeleteFileAction(dialogService, preferences.getFilePreferences(), bibDatabaseContext, viewModels, nativeDesktop).execute();
            }
        }

        // prevent the main table from loosing focus
        mainTable.requestFocus();

        return entries.size();
    }

    public boolean isModified() {
        return changedProperty.getValue();
    }

    /// All call sites mean "in-memory library now matches the disk", so file events for that state need no scan.
    ///
    /// @param diskState the snapshot from the save or comparison, or `null` when unknown
    public void resetChangedProperties(@Nullable FileSnapshot diskState) {
        // The marker derives from the saved position, so stamping it is what clears the marker -
        // including a change the journal could not have taken back.
        journal().markUnchanged();
        changeMonitor.ifPresent(monitor -> monitor.markConsistentWithDisk(diskState));
    }

    public void rememberDeletedCopyItems() {
        changeMonitor.ifPresent(DatabaseChangeMonitor::rememberDeletedCopyItems);
    }

    public void offerDeletionOfSavedConflictedCopies(Path targetPath) {
        changeMonitor.ifPresent(monitor -> monitor.offerDeletionOfSavedConflictedCopies(targetPath));
    }

    public void back() {
        navigationHistory.back().ifPresent(this::navigateToSelection);
    }

    public void forward() {
        navigationHistory.forward().ifPresent(this::navigateToSelection);
    }

    private void navigateToSelection(NavigationHistory.SelectionState selection) {
        ignoreNextSelectionAfterRemoval = false;
        backOrForwardNavigationActionTriggered = true;
        try {
            mainTable.clearAndSelectForNavigation(selection.entries(), selection.anchorEntry());
        } finally {
            backOrForwardNavigationActionTriggered = false;
        }
        updateNavigationState();
    }

    public boolean canGoBack() {
        return navigationHistory.canGoBack();
    }

    public boolean canGoForward() {
        return navigationHistory.canGoForward();
    }

    private void newSelectionShowing(List<BibEntry> entries, BibEntry anchorEntry) {
        // skip history updates if this is from a back/forward operation
        if (backOrForwardNavigationActionTriggered) {
            return;
        }
        // ignore TableView's automatic fallback selection right after deleting an entry
        if (ignoreNextSelectionAfterRemoval) {
            ignoreNextSelectionAfterRemoval = false;
            updateNavigationState();
            return;
        }

        navigationHistory.add(entries, anchorEntry);
        updateNavigationState();
    }

    private BibEntry resolveAnchorEntry(ListChangeListener.Change<? extends BibEntryTableViewModel> event, List<BibEntry> entries) {
        if (entries.size() == 1) {
            return entries.getFirst();
        }
        while (event.next()) {
            if (event.wasAdded() && !event.getAddedSubList().isEmpty()) {
                return event.getAddedSubList().getLast().getEntry();
            }
        }
        @Nullable BibEntryTableViewModel focusedItem = mainTable.getFocusModel().getFocusedItem();
        if (focusedItem != null) {
            BibEntry focusedEntry = focusedItem.getEntry();
            if (entries.stream().anyMatch(entry -> entry.getId().equals(focusedEntry.getId()))) {
                return focusedEntry;
            }
        }
        return entries.getLast();
    }

    /// Updates the StateManager with current navigation state
    /// Only update if this is the active tab
    public void updateNavigationState() {
        canGoBackProperty.set(canGoBack());
        canGoForwardProperty.set(canGoForward());
    }

    /// Creates a new library tab. Contents are loaded by the `dataLoadingTask`. Most of the other parameters are required by `resetChangeMonitor()`.
    ///
    /// @param dataLoadingTask The task to execute to load the data asynchronously.
    /// @param file            the path to the file (loaded by the dataLoadingTask)
    public static LibraryTab createLibraryTab(BackgroundTask<ParserResult> dataLoadingTask,
                                              Path file,
                                              DialogService dialogService,
                                              AiService aiService,
                                              GuiPreferences preferences,
                                              StateManager stateManager,
                                              LibraryTabContainer tabContainer,
                                              FileUpdateMonitor fileUpdateMonitor,
                                              BibEntryTypesManager entryTypesManager,
                                              ClipBoardManager clipBoardManager,
                                              TaskExecutor taskExecutor,
                                              GitHandlerRegistry gitHandlerRegistry) {
        BibDatabaseContext context = new BibDatabaseContext();
        context.setDatabasePath(file);

        LibraryTab newTab = new LibraryTab(
                context,
                tabContainer,
                dialogService,
                aiService,
                preferences,
                stateManager,
                fileUpdateMonitor,
                entryTypesManager,
                clipBoardManager,
                taskExecutor,
                gitHandlerRegistry,
                true);

        newTab.setDataLoadingTask(dataLoadingTask);
        dataLoadingTask.onSuccess(newTab::onDatabaseLoadingSucceed)
                       .onFailure(newTab::onDatabaseLoadingFailed)
                       .executeWith(taskExecutor);

        return newTab;
    }

    /// Creates a shared-library tab that displays the main table's loading indicator until `connectionTask` has connected.
    /// The placeholder context is replaced with the connected context on success; cancellation closes the connected context instead.
    ///
    /// @param databaseName names the tab until the connection is established
    // [impl->req~shared-database.loading-indicator~1]
    public static LibraryTab createLibraryTab(Callable<BibDatabaseContext> connectionTask,
                                              BibDatabaseContext placeholderContext,
                                              String databaseName,
                                              DialogService dialogService,
                                              AiService aiService,
                                              GuiPreferences preferences,
                                              StateManager stateManager,
                                              LibraryTabContainer tabContainer,
                                              FileUpdateMonitor fileUpdateMonitor,
                                              BibEntryTypesManager entryTypesManager,
                                              ClipBoardManager clipBoardManager,
                                              TaskExecutor taskExecutor,
                                              GitHandlerRegistry gitHandlerRegistry,
                                              BiConsumer<LibraryTab, BibDatabaseContext> onSuccess,
                                              Consumer<Exception> onFailure) {
        LibraryTab newTab = new LibraryTab(
                placeholderContext,
                tabContainer,
                dialogService,
                aiService,
                preferences,
                stateManager,
                fileUpdateMonitor,
                entryTypesManager,
                clipBoardManager,
                taskExecutor,
                gitHandlerRegistry,
                true);

        SharedDatabaseLoadingCallbacks callbacks = new SharedDatabaseLoadingCallbacks(newTab, taskExecutor, onSuccess, onFailure);
        BackgroundTask<BibDatabaseContext> dataLoadingTask = new SharedDatabaseLoadingTask(connectionTask, databaseName, callbacks);
        newTab.setDataLoadingTask(dataLoadingTask);
        dataLoadingTask.onSuccess(callbacks::onDatabaseLoadingSucceed)
                       .onFailure(callbacks::onDatabaseLoadingFailed);

        return newTab;
    }

    /// Starts a loading task after its tab has been added to the tab container.
    public void startDataLoadingTask() {
        assert dataLoadingTask != null;
        dataLoadingTask.executeWith(taskExecutor);
    }

    public static LibraryTab createLibraryTab(@NonNull BibDatabaseContext databaseContext,
                                              LibraryTabContainer tabContainer,
                                              DialogService dialogService,
                                              AiService aiService,
                                              GuiPreferences preferences,
                                              StateManager stateManager,
                                              FileUpdateMonitor fileUpdateMonitor,
                                              BibEntryTypesManager entryTypesManager,
                                              ClipBoardManager clipBoardManager,
                                              TaskExecutor taskExecutor,
                                              GitHandlerRegistry gitHandlerRegistry) {
        return new LibraryTab(
                databaseContext,
                tabContainer,
                dialogService,
                aiService,
                preferences,
                stateManager,
                fileUpdateMonitor,
                entryTypesManager,
                clipBoardManager,
                taskExecutor,
                gitHandlerRegistry,
                false);
    }

    public BooleanProperty canGoBackProperty() {
        return canGoBackProperty;
    }

    public BooleanProperty canGoForwardProperty() {
        return canGoForwardProperty;
    }

    private class GroupTreeListener {

        @Subscribe
        public void listen(EntriesAddedEvent addedEntriesEvent) {
            // Dropped files assign their captured selection. Undo and replacements preserve existing membership.
            EntriesEventSource source = addedEntriesEvent.getEntriesEventSource();
            if ((source == EntriesEventSource.UNDO) || (source == EntriesEventSource.LOCAL_FILE_IMPORT) || (source == EntriesEventSource.ENTRY_REPLACEMENT)) {
                return;
            }

            // Nor when the journal is replaying an insertion: a redo reads its stack, applies, and
            // then moves the entry across, so recording anything here would clear the stack it is
            // still holding. The entries are back either way; assigning them again is not this
            // listener's business.
            if (getUndoManager() instanceof GuiUndoManager journal && journal.isApplying()) {
                return;
            }

            // Automatically add new entries to the selected group (or set of groups)
            if (preferences.getGroupsPreferences().shouldAutoAssignGroup()) {
                // A step of its own, which nests into the caller's block when the insert opened one
                // (import, paste), so the assignment is taken back together with the entries.
                getUndoManager().addEdit(Localization.lang("Assign entries to group"), edit ->
                        stateManager.getSelectedGroups(bibDatabaseContext).forEach(
                                selectedGroup -> edit.addAll(selectedGroup.addEntriesToGroup(addedEntriesEvent.getBibEntries()))));
            }
        }
    }

    private class IndexUpdateListener {

        @Subscribe
        public void listen(EntriesAddedEvent addedEntryEvent) {
            searchContext.addToIndex(addedEntryEvent.getBibEntries());
        }

        @Subscribe
        public void listen(EntriesRemovedEvent removedEntriesEvent) {
            searchContext.removeFromIndex(removedEntriesEvent.getBibEntries());
        }

        @Subscribe
        public void listen(FieldChangedEvent fieldChangedEvent) {
            searchContext.updateEntry(fieldChangedEvent);
        }
    }

    @Override
    public String toString() {
        return "LibraryTab{" +
                "bibDatabaseContext=" + bibDatabaseContext +
                '}';
    }
}
