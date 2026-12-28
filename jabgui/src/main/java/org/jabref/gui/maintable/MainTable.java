package org.jabref.gui.maintable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.Skin;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.skin.TableViewSkin;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseDragEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import org.jabref.architecture.AllowedToUseClassGetResource;
import org.jabref.gui.DialogService;
import org.jabref.gui.DragAndDropDataFormats;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.edit.EditAction;
import org.jabref.gui.externalfiles.ExternalFilesEntryLinker;
import org.jabref.gui.externalfiles.FindUnlinkedFilesAction;
import org.jabref.gui.externalfiles.ImportHandler;
import org.jabref.gui.importer.fetcher.LookupIdentifierAction;
import org.jabref.gui.keyboard.KeyBinding;
import org.jabref.gui.keyboard.KeyBindingDispatcher;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.libraryproperties.LibraryPropertiesAction;
import org.jabref.gui.mergeentries.MergeWithFetchedEntryAction;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preview.ClipboardContentGenerator;
import org.jabref.gui.search.MatchCategory;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.gui.util.ControlHelper;
import org.jabref.gui.util.CustomLocalDragboard;
import org.jabref.gui.util.DelayedExecution;
import org.jabref.gui.util.DragDrop;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.gui.util.ViewModelTableRowFactory;
import org.jabref.gui.walkthrough.declarative.WalkthroughNodeIds;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.citationstyle.CitationStyleOutputFormat;
import org.jabref.logic.importer.fetcher.CrossRef;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.FileUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.identifier.DOI;
import org.jabref.model.entry.types.StandardEntryType;

import com.google.common.eventbus.Subscribe;
import com.tobiasdiez.easybind.Subscription;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@AllowedToUseClassGetResource("JavaFX internally handles the passed URLs properly.")
public class MainTable extends TableView<BibEntryTableViewModel> {
    private static final Logger LOGGER = LoggerFactory.getLogger(MainTable.class);
    private static final PseudoClass MATCHING_SEARCH_AND_GROUPS = PseudoClass.getPseudoClass("matching-search-and-groups");
    private static final PseudoClass MATCHING_SEARCH_NOT_GROUPS = PseudoClass.getPseudoClass("matching-search-not-groups");
    private static final PseudoClass MATCHING_GROUPS_NOT_SEARCH = PseudoClass.getPseudoClass("matching-groups-not-search");
    private static final PseudoClass NOT_MATCHING_SEARCH_AND_GROUPS = PseudoClass.getPseudoClass("not-matching-search-and-groups");
    private static final PseudoClass WRAP_TEXT = PseudoClass.getPseudoClass("wrap-text");

    private final LibraryTab libraryTab;
    private final StateManager stateManager;
    private final EditedEntryVisibility editedEntryVisibility;
    // 100 ms: unnoticeable when the entry editor opens, yet longer than the gap between two resize events of a divider drag
    private final DelayedExecution scrollAfterShrink = new DelayedExecution(Duration.millis(100), this::scrollFirstSelectedIntoView);
    private final BibDatabaseContext database;
    private final GuiPreferences preferences;
    private final DialogService dialogService;
    private final MainTableDataModel model;
    private final CustomLocalDragboard localDragboard;
    private final TaskExecutor taskExecutor;
    private final FilePreferences filePreferences;
    private final ImportHandler importHandler;
    private final NativeDesktop nativeDesktop;
    private final ClipboardContentGenerator clipboardContentGenerator;
    private final ColumnPreferencesApplier columnPreferencesApplier;
    private final ColumnPreferencesRecorder columnPreferencesRecorder;
    private final Subscription wrapTextSubscription;

    private long lastKeyPressTime;
    private String columnSearchTerm;
    private boolean citationMergeMode = false;

    /// There is one maintable instance per library tab
    public MainTable(MainTableDataModel model,
                     LibraryTab libraryTab,
                     LibraryTabContainer tabContainer,
                     @NonNull BibDatabaseContext database,
                     GuiPreferences preferences,
                     DialogService dialogService,
                     StateManager stateManager,
                     KeyBindingRepository keyBindingRepository,
                     JournalAbbreviationRepository journalAbbreviationRepository,
                     ClipBoardManager clipBoardManager,
                     BibEntryTypesManager entryTypesManager,
                     TaskExecutor taskExecutor,
                     ImportHandler importHandler,
                     NativeDesktop nativeDesktop) {
        super();
        this.libraryTab = libraryTab;
        this.stateManager = stateManager;
        this.database = database;
        this.preferences = preferences;
        this.dialogService = dialogService;
        this.model = model;
        this.taskExecutor = taskExecutor;
        this.filePreferences = preferences.getFilePreferences();
        this.importHandler = importHandler;
        this.nativeDesktop = nativeDesktop;
        this.clipboardContentGenerator = new ClipboardContentGenerator(preferences.getPreviewPreferences());
        wrapTextSubscription = BindingsHelper.includePseudoClassWhen(this, WRAP_TEXT, preferences.getWorkspacePreferences().wrapMainTableTextProperty());

        MainTablePreferences mainTablePreferences = preferences.getMainTablePreferences();

        localDragboard = stateManager.getLocalDragboard();

        this.setOnDragOver(this::handleOnDragOverTableView);
        this.setOnDragDropped(this::handleOnDragDroppedTableView);

        this.setId(WalkthroughNodeIds.MAIN_TABLE);
        this.getStyleClass().add("main-table");

        MainTableColumnFactory mainTableColumnFactory = new MainTableColumnFactory(
                database,
                preferences,
                preferences.getMainTableColumnPreferences(),
                dialogService,
                stateManager,
                taskExecutor,
                nativeDesktop);

        this.columnPreferencesApplier = new ColumnPreferencesApplier(this, mainTableColumnFactory, mainTablePreferences);
        columnPreferencesApplier.bind();

        new ViewModelTableRowFactory<BibEntryTableViewModel>()
                .withOnMouseClickedEvent((entry, event) -> {
                    if (event.getClickCount() == 2) {
                        libraryTab.showAndEdit(entry.getEntry());
                    }
                })
                .withContextMenu(_ -> RightClickMenu.create(
                        libraryTab,
                        dialogService,
                        stateManager,
                        preferences,
                        clipBoardManager,
                        taskExecutor,
                        journalAbbreviationRepository,
                        entryTypesManager,
                        importHandler,
                        nativeDesktop))
                .withPseudoClass(MATCHING_SEARCH_AND_GROUPS, entry -> entry.matchCategory().isEqualTo(MatchCategory.MATCHING_SEARCH_AND_GROUPS))
                .withPseudoClass(MATCHING_SEARCH_NOT_GROUPS, entry -> entry.matchCategory().isEqualTo(MatchCategory.MATCHING_SEARCH_NOT_GROUPS))
                .withPseudoClass(MATCHING_GROUPS_NOT_SEARCH, entry -> entry.matchCategory().isEqualTo(MatchCategory.MATCHING_GROUPS_NOT_SEARCH))
                .withPseudoClass(NOT_MATCHING_SEARCH_AND_GROUPS, entry -> entry.matchCategory().isEqualTo(MatchCategory.NOT_MATCHING_SEARCH_AND_GROUPS))
                .setOnDragDetected(this::handleOnDragDetected)
                .setOnDragDropped(this::handleOnDragDropped)
                .setOnDragOver(this::handleOnDragOver)
                .setOnDragExited(this::handleOnDragExited)
                .setOnMouseDragEntered(this::handleOnDragEntered)
                .install(this);

        this.getSortOrder().clear();

        // force match category column to be the first sort order, (match_category column is always the first column)
        this.getSortOrder().addFirst(getColumns().getFirst());
        this.getSortOrder().addListener((ListChangeListener<TableColumn<BibEntryTableViewModel, ?>>) _ -> {
            if (this.getSortOrder().isEmpty() || !this.getSortOrder().getFirst().equals(getColumns().getFirst())) {
                this.getSortOrder().addFirst(getColumns().getFirst());
            }
        });

        this.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        this.setItems(model.getEntriesFilteredAndSorted());

        Button addExampleButton = new Button(Localization.lang("Add example entry"));
        addExampleButton.getStyleClass().addAll("text-button-blue", "h4");
        addExampleButton.setOnAction(_ -> {
            BibEntry entry = addExampleEntry();
            libraryTab.showAndEdit(entry);
        });

        Button importPdfsButton = new Button(Localization.lang("Import existing PDFs"));
        importPdfsButton.getStyleClass().addAll("text-button-blue", "h4");
        importPdfsButton.setOnAction(_ -> importPdfs());

        Label noContentLabel = new Label(Localization.lang("No content in table"));
        noContentLabel.getStyleClass().addAll(StyleClasses.WELCOME_HEADER);

        HBox buttonBox = new HBox(12, addExampleButton, importPdfsButton);
        buttonBox.setAlignment(Pos.CENTER);

        VBox placeholderBox = new VBox(12, noContentLabel, buttonBox);
        placeholderBox.setAlignment(Pos.CENTER);

        VBox loadingPlaceholder = new VBox(new ProgressIndicator(ProgressIndicator.INDETERMINATE_PROGRESS));
        loadingPlaceholder.setAlignment(Pos.CENTER);

        updatePlaceholder(placeholderBox, loadingPlaceholder);

        database.getDatabase().getEntries().addListener((ListChangeListener<BibEntry>) _ -> updatePlaceholder(placeholderBox, loadingPlaceholder));

        this.getItems().addListener((ListChangeListener<BibEntryTableViewModel>) _ -> updatePlaceholder(placeholderBox, loadingPlaceholder));

        libraryTab.getLoading().addListener((_, _, _) -> updatePlaceholder(placeholderBox, loadingPlaceholder));

        model.searchResultsVersionProperty().addListener(_ -> showSearchMatchesIfNoneVisible());

        // Enlarging the entry editor shrinks the table; keep the edited entry visible as the lowest row instead of hiding it.
        // Debounced: each height change restarts the delay, so a divider drag scrolls once after it settles, when the table is laid out.
        heightProperty().addListener((_, oldHeight, newHeight) -> {
            if (newHeight.doubleValue() < oldHeight.doubleValue()) {
                scrollAfterShrink.start();
            }
        });

        editedEntryVisibility = new EditedEntryVisibility(this, stateManager.getEditorShowing());

        // Enable sorting
        // Workaround for a JavaFX bug: https://bugs.openjdk.org/browse/JDK-8301761 (The sorting of the SortedList can become invalid)
        // The default comparator of the SortedList does not consider the insertion index of entries that are equal according to the comparator.
        // When two entries are equal based on the comparator, the entry that was inserted first should be considered smaller.
        this.setSortPolicy(_ -> true);
        model.getEntriesFilteredAndSorted().comparatorProperty().bind(
                this.comparatorProperty().map(MainTable::thenComparingByInsertionOrder));

        UiTaskExecutor.runInJavaFXThread(columnPreferencesApplier::applySortOrder);

        // Store visual state
        this.columnPreferencesRecorder = new ColumnPreferencesRecorder(this, mainTablePreferences.getColumnPreferences());
        columnPreferencesRecorder.bind();

        setupKeyBindings(keyBindingRepository);

        this.setOnKeyTyped(key -> {
            if (this.getSortOrder().size() <= 1) {
                return;
            }
            // skip match category column
            this.jumpToSearchKey(getSortOrder().get(1), key);
        });

        database.getDatabase().registerListener(this);

        // Enable the header right-click menu.
        new MainTableHeaderContextMenu(this, mainTableColumnFactory, tabContainer, dialogService).show(true);
    }

    /// This is called, if a user starts typing some characters into the keyboard with focus on main table. The [MainTable] will scroll to the cell with the same starting column value and typed string
    /// If the user presses any other special key as well, e.g. alt or shift we don't jump
    ///
    /// @param sortedColumn The sorted column in [MainTable]
    /// @param keyEvent     The pressed character
    private void jumpToSearchKey(TableColumn<BibEntryTableViewModel, ?> sortedColumn, KeyEvent keyEvent) {
        if (keyEvent.isAltDown() || keyEvent.isControlDown() || keyEvent.isMetaDown() || keyEvent.isShiftDown()) {
            return;
        }
        if ((keyEvent.getCharacter() == null) || (sortedColumn == null)) {
            return;
        }

        if ((System.currentTimeMillis() - lastKeyPressTime) < 700) {
            columnSearchTerm += keyEvent.getCharacter().toLowerCase();
        } else {
            columnSearchTerm = keyEvent.getCharacter().toLowerCase();
        }

        lastKeyPressTime = System.currentTimeMillis();

        this.getItems().stream()
            .filter(item -> Optional.ofNullable(sortedColumn.getCellObservableValue(item).getValue())
                                    .map(Object::toString)
                                    .orElse("")
                                    .toLowerCase()
                                    .startsWith(columnSearchTerm))
            .findFirst()
            .ifPresent(item -> {
                getSelectionModel().clearSelection();
                getSelectionModel().select(item);
                scrollTo(item);
            });
    }

    public void clearAndSelect(@NonNull BibEntry bibEntry) {
        // check if entries merged from citation relations tab
        if (citationMergeMode) {
            // keep original entry selected and reset citation merge mode
            this.citationMergeMode = false;
        } else {
            findEntry(bibEntry).ifPresent(entry -> {
                int index = getItems().indexOf(entry);
                if (index >= 0) {
                    getSelectionModel().clearAndSelect(index);
                    scrollTo(index);
                }
            });
        }
    }

    public void clearAndSelect(List<BibEntry> bibEntries) {
        // check if entries merged from citation relations tab
        if (citationMergeMode) {
            // keep original entry selected and reset citation merge mode
            this.citationMergeMode = false;
        } else {
            // select new entries
            List<Integer> indices = bibEntries.stream()
                                              .flatMap(bibEntry -> findEntry(bibEntry).stream())
                                              .map(entry -> getItems().indexOf(entry))
                                              .filter(index -> index >= 0)
                                              .toList();

            if (!indices.isEmpty()) {
                // For multiple selections, clear once then select all
                getSelectionModel().clearSelection();
                indices.forEach(index -> {
                    if (index < getItems().size()) {
                        getSelectionModel().select(index);
                    } else {
                        LOGGER.debug("Could not select entry at index {} since it is out of bounds", index);
                    }
                });
                scrollTo(indices.getFirst());
            }
        }
    }

    /// Resizing keeps the flow's fractional position, which moves rows out at either edge. Scrolls minimally, so the entry shown in the
    /// entry editor (the first selected one) stays visible; a row pushed below the viewport ends up as the lowest visible row.
    ///
    /// `TableView.scrollTo` cannot be used: it always puts the row at the top of the viewport.
    private void scrollFirstSelectedIntoView() {
        if (getSkin() instanceof MainTableSkin skin) {
            scrollFirstSelectedIntoView(skin.getFlow());
        }
    }

    /// Generic, because a cell taken from a `VirtualFlow<?>` cannot be handed back to it (wildcard capture)
    private <T extends IndexedCell<?>> void scrollFirstSelectedIntoView(VirtualFlow<T> flow) {
        // Checked when the delayed call runs, so closing the editor in between leaves the table alone
        if (!stateManager.getEditorShowing().get() || getSelectionModel().isEmpty()) {
            return;
        }
        int index = getSelectionModel().getSelectedIndices().getFirst();
        T cell = flow.getVisibleCell(index);
        if (cell != null) {
            // Laid out, thus fully visible or cut off at an edge: scrollTo(cell) moves by the cut-off part only, and not at all otherwise
            flow.scrollTo(cell);
            return;
        }
        // Not laid out, thus outside the viewport: scrollTo(int) brings a row above to the top edge, which is the minimal move
        T last = flow.getLastVisibleCell();
        flow.scrollTo(index);
        if (last != null && index > last.getIndex()) {
            // A row far below is not laid out and scrollTo(int) puts it at the top; lay out and push it down to the lowest row
            flow.layout();
            flow.scrollToBottom(flow.getVisibleCell(index));
        }
    }

    /// Selects those of the given entries again that are still shown, without scrolling to them.
    /// The table clears its selection if many of its rows are replaced at once.
    public void restoreSelection(List<BibEntry> entries) {
        Set<BibEntry> entriesToSelect = Collections.newSetFromMap(new IdentityHashMap<>());
        entriesToSelect.addAll(entries);
        List<Integer> indices = IntStream.range(0, getItems().size())
                                         .filter(index -> entriesToSelect.contains(getItems().get(index).getEntry()))
                                         .boxed()
                                         .toList();
        if (indices.equals(getSelectionModel().getSelectedIndices())) {
            return;
        }
        getSelectionModel().clearSelection();
        if (!indices.isEmpty()) {
            getSelectionModel().selectIndices(indices.getFirst(), indices.stream().skip(1).mapToInt(Integer::intValue).toArray());
        }
    }

    /// If the entries are equal according to the comparator, compare them by their index in the database.
    /// The comparison should ideally be based on the database index, but retrieving the index takes log(n), see [org.jabref.model.database.BibDatabase#indexOf].
    /// Using the entry ID is also valid since IDs are monotonically increasing.
    private static Comparator<BibEntryTableViewModel> thenComparingByInsertionOrder(Comparator<BibEntryTableViewModel> comparator) {
        return comparator.thenComparing(entry -> entry.getEntry().getId());
    }

    /// Search matches are sorted to the top (or are the only rows left), so a table scrolled down before searching shows none of them.
    /// The table stays where it is as long as at least one match is in view, and otherwise moves the minimal distance, to avoid jumping around while a query is typed.
    private void showSearchMatchesIfNoneVisible() {
        if (!(getSkin() instanceof MainTableSkin skin)) {
            return;
        }
        VirtualFlow<?> flow = skin.getFlow();
        Optional.ofNullable(flow.getFirstVisibleCell())
                .map(IndexedCell::getIndex)
                // A cell not (yet) bound to a row reports -1
                .filter(firstVisible -> firstVisible >= 0 && firstVisible < getItems().size())
                .filter(firstVisible -> !getItems().get(firstVisible).isMatchedBySearch())
                .ifPresent(firstVisible -> scrollToLastMatchAbove(flow, firstVisible));
    }

    /// Matches are a prefix of the rows, so with a non-match at the top of the viewport, the last match is above it.
    ///
    /// `VirtualFlow.scrollTo` puts a far-away row at the top of the viewport, which would show a single match.
    /// Instead, the last match goes to the bottom, so that the viewport is filled with matches.
    private void scrollToLastMatchAbove(VirtualFlow<?> flow, int firstVisible) {
        int lastMatch = -1;
        for (int i = 0; i < firstVisible && getItems().get(i).isMatchedBySearch(); i++) {
            lastMatch = i;
        }
        if (lastMatch < 0) {
            return;
        }
        // The last visible cell may be cut off, therefore it is not counted
        int fullyVisibleRows = Optional.ofNullable(flow.getLastVisibleCell())
                                       .map(cell -> Math.max(1, cell.getIndex() - firstVisible))
                                       .orElse(1);
        flow.scrollToTop(Math.max(0, lastMatch - fullyVisibleRows + 1));
    }

    @Subscribe
    public void listen(FieldChangedEvent event) {
        editedEntryVisibility.markEdited(event.getBibEntry());
    }

    private void scrollToNextMatchCategory() {
        BibEntryTableViewModel selectedEntry = getSelectionModel().getSelectedItem();
        if (selectedEntry == null) {
            return;
        }

        MatchCategory currentMatchCategory = selectedEntry.matchCategory().get();
        for (int i = getSelectionModel().getSelectedIndex(); i < getItems().size(); i++) {
            if (getItems().get(i).matchCategory().get() != currentMatchCategory) {
                getSelectionModel().clearSelection();
                getSelectionModel().select(i);
                scrollTo(i);
                return;
            }
        }
    }

    private void scrollToPreviousMatchCategory() {
        BibEntryTableViewModel selectedEntry = getSelectionModel().getSelectedItem();
        if (selectedEntry == null) {
            return;
        }

        MatchCategory currentMatchCategory = selectedEntry.matchCategory().get();
        for (int i = getSelectionModel().getSelectedIndex(); i >= 0; i--) {
            if (getItems().get(i).matchCategory().get() != currentMatchCategory) {
                MatchCategory targetMatchCategory = getItems().get(i).matchCategory().get();
                // found the previous category, scroll to the first entry of that category
                while ((i >= 0) && getItems().get(i).matchCategory().get() == targetMatchCategory) {
                    i--;
                }
                getSelectionModel().clearSelection();
                getSelectionModel().select(i + 1);
                scrollTo(i + 1);
                return;
            }
        }
    }

    private void setupKeyBindings(KeyBindingRepository keyBindings) {
        EditAction pasteAction = new EditAction(StandardActions.PASTE, () -> libraryTab, stateManager);
        EditAction copyAction = new EditAction(StandardActions.COPY, () -> libraryTab, stateManager);
        EditAction cutAction = new EditAction(StandardActions.CUT, () -> libraryTab, stateManager);
        EditAction deleteAction = new EditAction(StandardActions.DELETE_ENTRY, () -> libraryTab, stateManager);
        OpenUrlAction openUrlAction = new OpenUrlAction(dialogService, stateManager, preferences, nativeDesktop);
        OpenSelectedEntriesFilesAction openSelectedEntriesFilesActionFileAction = new OpenSelectedEntriesFilesAction(dialogService, stateManager, preferences, taskExecutor, nativeDesktop);
        MergeWithFetchedEntryAction mergeWithFetchedEntryAction = new MergeWithFetchedEntryAction(dialogService, stateManager, taskExecutor, preferences, nativeDesktop);
        LookupIdentifierAction<DOI> lookupIdentifierAction = new LookupIdentifierAction<>(new CrossRef(preferences.getImporterPreferences()), stateManager, dialogService, taskExecutor);

        KeyBindingDispatcher keyBindingDispatcher = new KeyBindingDispatcher(keyBindings)
                .on(KeyBinding.SELECT_FIRST_ENTRY, this::clearAndSelectFirst)
                .on(KeyBinding.SELECT_LAST_ENTRY, this::clearAndSelectLast)
                .on(KeyBinding.PASTE, pasteAction::execute)
                .on(KeyBinding.COPY, copyAction::execute)
                .on(KeyBinding.CUT, cutAction::execute)
                .on(KeyBinding.DELETE_ENTRY, deleteAction::execute)
                .on(KeyBinding.SCROLL_TO_NEXT_MATCH_CATEGORY, this::scrollToNextMatchCategory)
                .on(KeyBinding.SCROLL_TO_PREVIOUS_MATCH_CATEGORY, this::scrollToPreviousMatchCategory)
                .on(KeyBinding.OPEN_URL_OR_DOI, openUrlAction::execute)
                .on(KeyBinding.OPEN_FILE, openSelectedEntriesFilesActionFileAction::execute)
                .on(KeyBinding.MERGE_WITH_FETCHED_ENTRY, mergeWithFetchedEntryAction::execute)
                .on(KeyBinding.LOOKUP_DOC_IDENTIFIER, lookupIdentifierAction::execute);

        this.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                getSelectedEntries().stream()
                                    .findFirst()
                                    .ifPresent(libraryTab::showAndEdit);
                event.consume();
                return;
            }

            keyBindingDispatcher.handle(event);
        });
    }

    public void clearAndSelectFirst() {
        getSelectionModel().clearSelection();
        getSelectionModel().selectFirst();
        scrollTo(0);
    }

    private void clearAndSelectLast() {
        getSelectionModel().clearSelection();
        getSelectionModel().selectLast();
        scrollTo(getItems().size() - 1);
    }

    private void handleOnDragOver(TableRow<BibEntryTableViewModel> row, BibEntryTableViewModel item, DragEvent event) {
        if (event.getDragboard().hasFiles()) {
            event.acceptTransferModes(TransferMode.ANY);
            ControlHelper.setDroppingPseudoClasses(row, event);
        }
        event.consume();
    }

    private void handleOnDragOverTableView(DragEvent event) {
        if (event.getDragboard().hasFiles()) {
            event.acceptTransferModes(TransferMode.ANY);
        }
        event.consume();
    }

    private void handleOnDragEntered(TableRow<BibEntryTableViewModel> row, BibEntryTableViewModel entry, MouseDragEvent event) {
        // Support the following gesture to select entries: click on one row -> hold mouse button -> move over other rows
        // We need to select all items between the starting row and the row where the user currently hovers the mouse over
        // It is not enough to just select the currently hovered row since then sometimes rows are not marked selected if the user moves to fast
        @SuppressWarnings("unchecked")
        TableRow<BibEntryTableViewModel> sourceRow = (TableRow<BibEntryTableViewModel>) event.getGestureSource();
        getSelectionModel().selectRange(sourceRow.getIndex(), row.getIndex());
    }

    private void handleOnDragExited(TableRow<BibEntryTableViewModel> row, BibEntryTableViewModel entry, DragEvent dragEvent) {
        ControlHelper.removeDroppingPseudoClasses(row);
    }

    private void handleOnDragDetected(TableRow<BibEntryTableViewModel> row, BibEntryTableViewModel entry, MouseEvent event) {
        // Start drag'n'drop
        row.startFullDrag();

        List<BibEntry> entries = getSelectionModel().getSelectedItems().stream().map(BibEntryTableViewModel::getEntry).collect(Collectors.toList());

        ClipboardContent content;
        try {
            content = clipboardContentGenerator.generate(entries, CitationStyleOutputFormat.HTML, database);
        } catch (IOException e) {
            LOGGER.warn("Could not generate clipboard content. Falling back to empty clipboard", e);
            content = new ClipboardContent();
        }
        // Required to be able to drop the entries inside JabRef
        content.put(DragAndDropDataFormats.ENTRIES, "");

        // Drag'n'drop to other tabs use COPY TransferMode, drop to group sidepane use MOVE
        Dragboard dragboard = startDragAndDrop(TransferMode.COPY_OR_MOVE);
        dragboard.setContent(content);

        if (!entries.isEmpty()) {
            localDragboard.putBibEntries(entries);
        }

        event.consume();
    }

    private void handleOnDragDropped(TableRow<BibEntryTableViewModel> row, BibEntryTableViewModel target, DragEvent event) {
        boolean success = false;

        if (event.getDragboard().hasFiles()) {
            List<Path> files = event.getDragboard().getFiles().stream()
                                    .map(File::toPath)
                                    .map(FileUtil::resolveIfShortcut)
                                    .collect(Collectors.toList());

            // Depending on the pressed modifier, move/copy/link files to drop target
            // Modifiers do not work on macOS: https://bugs.openjdk.org/browse/JDK-8264172
            TransferMode transferMode = event.getTransferMode();

            switch (ControlHelper.getDroppingMouseLocation(row, event)) {
                // Different actions depending on where the user releases the drop in the target row
                // - Bottom + top -> import entries
                case TOP,
                     BOTTOM ->
                        importHandler.importDroppedFiles(files, transferMode);
                // - Center -> modify entry: link files to entry
                case CENTER -> {
                    Map<Boolean, List<Path>> partitionedFiles = files.stream()
                                                                     .collect(Collectors.partitioningBy(importHandler::canImportAsBibEntry));
                    List<Path> importableFiles = partitionedFiles.get(true);
                    List<Path> otherFiles = partitionedFiles.get(false);

                    if (!importableFiles.isEmpty()) {
                        importHandler.importDroppedFiles(importableFiles, transferMode);
                    }
                    if (!otherFiles.isEmpty()) {
                        BibEntry entry = target.getEntry();
                        ExternalFilesEntryLinker fileLinker = importHandler.getFileLinker();
                        DragDrop.handleDropOfFiles(otherFiles, transferMode, fileLinker, entry);
                    }
                }
            }

            success = true;
        }

        event.setDropCompleted(success);
        event.consume();
    }

    private void handleOnDragDroppedTableView(DragEvent event) {
        boolean success = false;

        if (event.getDragboard().hasFiles()) {
            List<Path> files = event.getDragboard().getFiles().stream()
                                    .map(File::toPath)
                                    .map(FileUtil::resolveIfShortcut)
                                    .toList();
            importHandler.importDroppedFiles(files, event.getTransferMode());
            success = true;
        }

        event.setDropCompleted(success);
        event.consume();
    }

    public void addSelectionListener(ListChangeListener<? super BibEntryTableViewModel> listener) {
        getSelectionModel().getSelectedItems().addListener(listener);
    }

    public void dispose() {
        wrapTextSubscription.unsubscribe();
        columnPreferencesApplier.unbind();
        columnPreferencesRecorder.unbind();
        editedEntryVisibility.dispose();
        scrollAfterShrink.cancel();
        database.getDatabase().unregisterListener(this);
    }

    public MainTableDataModel getTableModel() {
        return model;
    }

    public List<BibEntry> getSelectedEntries() {
        return getSelectionModel()
                .getSelectedItems()
                .stream()
                .map(BibEntryTableViewModel::getEntry)
                .collect(Collectors.toList());
    }

    private Optional<BibEntryTableViewModel> findEntry(@NonNull BibEntry entry) {
        return model.getViewModelByIndex(database.getDatabase().indexOf(entry));
    }

    public void setCitationMergeMode(boolean citationMerge) {
        this.citationMergeMode = citationMerge;
    }

    private void updatePlaceholder(Node noContentPlaceholder, Node loadingPlaceholder) {
        if (libraryTab.getLoading().get()) {
            this.setPlaceholder(loadingPlaceholder);
            return;
        }

        if (database.getDatabase().getEntries().isEmpty()) {
            this.setPlaceholder(noContentPlaceholder);
            // [impl->req~maintable.focus~1]
            requestFocus();
        } else {
            this.setPlaceholder(null);
        }
    }

    private BibEntry addExampleEntry() {
        BibEntry exampleEntry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("JabRef2023")
                .withField(StandardField.AUTHOR, "Oliver Kopp and Carl Christian Snethlage and Christoph Schwentker")
                .withField(StandardField.TITLE, "JabRef: BibTeX-based literature management software")
                .withField(StandardField.JOURNAL, "TUGboat")
                .withField(StandardField.VOLUME, "44")
                .withField(StandardField.NUMBER, "3")
                .withField(StandardField.PAGES, "441--447")
                .withField(StandardField.DOI, "10.47397/tb/44-3/tb138kopp-jabref")
                .withField(StandardField.ISSN, "0896-3207")
                .withField(StandardField.ISSUE, "138")
                .withField(StandardField.YEAR, "2023")
                .withChanged(true);

        database.getDatabase().insertEntry(exampleEntry);
        return exampleEntry;
    }

    private void importPdfs() {
        List<Path> fileDirectories = database.getFileDirectories(filePreferences);

        if (fileDirectories.isEmpty()) {
            dialogService.notify(
                    Localization.lang("File directory is not set or does not exist.")
            );
            LibraryPropertiesAction libraryPropertiesAction = new LibraryPropertiesAction(stateManager);
            libraryPropertiesAction.execute();
            return;
        }

        FindUnlinkedFilesAction findUnlinkedFilesAction = new FindUnlinkedFilesAction(stateManager);
        findUnlinkedFilesAction.execute();
    }

    @Override
    protected Skin<?> createDefaultSkin() {
        return new MainTableSkin(this);
    }

    /// Exposes the [VirtualFlow] of the table, which avoids a CSS lookup on each search result
    private static class MainTableSkin extends TableViewSkin<BibEntryTableViewModel> {
        MainTableSkin(MainTable table) {
            super(table);
        }

        VirtualFlow<?> getFlow() {
            return getVirtualFlow();
        }
    }
}
