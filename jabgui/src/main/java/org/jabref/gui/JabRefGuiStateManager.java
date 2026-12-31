package org.jabref.gui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import javafx.beans.Observable;
import javafx.beans.binding.ObjectBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.ObservableMap;
import javafx.collections.transformation.FilteredList;
import javafx.concurrent.Task;
import javafx.scene.Node;
import javafx.util.Pair;

import org.jabref.gui.ai.chat.AiGroupChatWindow;
import org.jabref.gui.search.SearchType;
import org.jabref.gui.sidepane.SidePaneType;
import org.jabref.gui.undo.GuiUndoManager;
import org.jabref.gui.undo.JabRefGuiUndoManager;
import org.jabref.gui.util.CustomLocalDragboard;
import org.jabref.gui.util.DialogWindowState;
import org.jabref.gui.walkthrough.Walkthrough;
import org.jabref.http.AbstractSrvStateManager;
import org.jabref.logic.command.CommandSelectionTab;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.search.query.SearchQuery;

import com.tobiasdiez.easybind.EasyBind;
import com.tobiasdiez.easybind.EasyBinding;
import com.tobiasdiez.easybind.PreboundBinding;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// This class manages the GUI-state of JabRef, including:
///
///
/// - currently selected database
/// - currently selected group
/// - active search
/// - active number of search results
/// - focus owner
/// - dialog window sizes/positions
/// - opened AI chat window (controlled by [org.jabref.logic.ai.AiService])
///
public class JabRefGuiStateManager extends AbstractSrvStateManager implements StateManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(JabRefGuiStateManager.class);

    /// Keyed by [BibDatabaseContext#getUid], as `selectedGroups` is: a context's `hashCode`
    /// changes whenever an entry is added, so a map keyed by the context itself loses its entries.
    /// Concurrent because changes are recorded from background tasks as well as from the JavaFX
    /// thread.
    private final Map<String, JabRefGuiUndoManager> undoManagers = new ConcurrentHashMap<>();
    private final CustomLocalDragboard localDragboard = new CustomLocalDragboard();
    private final ObservableList<BibDatabaseContext> openDatabases = FXCollections.observableArrayList();
    private final OptionalObjectProperty<BibDatabaseContext> activeDatabase = OptionalObjectProperty.empty();
    private final OptionalObjectProperty<LibraryTab> activeTab = OptionalObjectProperty.empty();
    private final ObservableList<BibEntry> selectedEntries = FXCollections.observableArrayList();
    private final ObservableMap<String, ObservableList<GroupTreeNode>> selectedGroups = FXCollections.observableHashMap();
    private final OptionalObjectProperty<SearchQuery> activeSearchQuery = OptionalObjectProperty.empty();
    private final OptionalObjectProperty<SearchQuery> activeGlobalSearchQuery = OptionalObjectProperty.empty();
    private final StringProperty searchQueryProperty = new SimpleStringProperty();
    private final IntegerProperty searchResultSize = new SimpleIntegerProperty(0);
    private final IntegerProperty globalSearchResultSize = new SimpleIntegerProperty(0);
    private final OptionalObjectProperty<Node> focusOwner = OptionalObjectProperty.empty();
    private final ObservableList<Pair<BackgroundTask<?>, Task<?>>> backgroundTasksPairs = FXCollections.observableArrayList(task -> new Observable[] {task.getValue().progressProperty(), task.getValue().runningProperty()});
    private final ObservableList<Task<?>> backgroundTasks = EasyBind.map(backgroundTasksPairs, Pair::getValue);
    private final FilteredList<Pair<BackgroundTask<?>, Task<?>>> runningBackgroundTasksPairs = new FilteredList<>(backgroundTasksPairs, pair -> pair.getValue().isRunning());
    private final ObservableList<Task<?>> runningBackgroundTasks = EasyBind.map(runningBackgroundTasksPairs, Pair::getValue);
    private final EasyBinding<Boolean> anyTasksThatWillNotBeRecoveredRunning = EasyBind.reduce(backgroundTasksPairs, tasks -> tasks.anyMatch(task -> !task.getKey().willBeRecoveredAutomatically() && task.getValue().isRunning()));
    private final ObservableMap<String, DialogWindowState> dialogWindowStates = FXCollections.observableHashMap();
    private final ObservableList<SidePaneType> visibleSidePanes = FXCollections.observableArrayList();
    private final ObservableList<String> searchHistory = FXCollections.observableArrayList();
    /// Keyed by [BibDatabaseContext#getUid()] instead of [BibDatabaseContext], because [BibDatabaseContext#equals(Object)] (and the matching [BibDatabaseContext#hashCode()]) change with the library content and cannot be used as [HashMap] keys.
    private final Map<String, Map<String, AiGroupChatWindow>> groupAiChatWindows = new HashMap<>();
    private final BooleanProperty editorShowing = new SimpleBooleanProperty(false);
    private final OptionalObjectProperty<Walkthrough> activeWalkthrough = OptionalObjectProperty.empty();
    private final BooleanProperty canGoBack = new SimpleBooleanProperty(false);
    private final BooleanProperty canGoForward = new SimpleBooleanProperty(false);

    @Override
    public ObservableList<SidePaneType> getVisibleSidePaneComponents() {
        return visibleSidePanes;
    }

    @Override
    public CustomLocalDragboard getLocalDragboard() {
        return localDragboard;
    }

    @Override
    public ObservableList<BibDatabaseContext> getOpenDatabases() {
        return openDatabases;
    }

    @Override
    public OptionalObjectProperty<BibDatabaseContext> activeDatabaseProperty() {
        return activeDatabase;
    }

    @Override
    public OptionalObjectProperty<LibraryTab> activeTabProperty() {
        return activeTab;
    }

    /// Creates the journal on first use, which for a library is while its tab is being built. A
    /// caller that names a library after it closed therefore gets a fresh journal rather than the
    /// one that was discarded; [org.jabref.gui.LibraryTab#getUndoManager] answers with the journal
    /// the library had instead, so that path cannot put a new one back into this map.
    // [impl->req~logic.undo.journal-per-library~1]
    @Override
    public GuiUndoManager getUndoManager(BibDatabaseContext context) {
        return undoManagers.computeIfAbsent(context.getUid(), _ -> new JabRefGuiUndoManager());
    }

    @Override
    public Optional<UndoManager> findUndoManager(BibDatabaseContext context) {
        return Optional.ofNullable(undoManagers.get(context.getUid()));
    }

    @Override
    public void removeUndoManager(BibDatabaseContext context) {
        undoManagers.remove(context.getUid());
    }

    @Override
    public OptionalObjectProperty<SearchQuery> activeSearchQuery(SearchType type) {
        return type == SearchType.NORMAL_SEARCH ? activeSearchQuery : activeGlobalSearchQuery;
    }

    @Override
    public StringProperty searchQueryProperty() {
        return searchQueryProperty;
    }

    @Override
    public IntegerProperty searchResultSize(SearchType type) {
        return type == SearchType.NORMAL_SEARCH ? searchResultSize : globalSearchResultSize;
    }

    /// The live selection, not a snapshot of it.
    ///
    /// [#setSelectedEntries] replaces the contents of this very list, which happens every time the
    /// user selects different entries or switches to another library.
    ///
    /// Copy it before handing it to anything that reads it later, such as a background task.
    /// A task holding this list sees the selection as it is when it looks, not as it was when the
    /// task started.
    @Override
    public ObservableList<BibEntry> getSelectedEntries() {
        return selectedEntries;
    }

    @Override
    public void setSelectedEntries(List<BibEntry> newSelectedEntries) {
        selectedEntries.setAll(newSelectedEntries);
    }

    @Override
    @NullMarked
    public void setSelectedGroups(BibDatabaseContext context, List<GroupTreeNode> newSelectedGroups) {
        selectedGroups.computeIfAbsent(context.getUid(), _ -> FXCollections.observableArrayList()).setAll(newSelectedGroups);
    }

    @Override
    public ObservableList<GroupTreeNode> getSelectedGroups(BibDatabaseContext context) {
        return selectedGroups.computeIfAbsent(context.getUid(), _ -> FXCollections.observableArrayList());
    }

    @Override
    public void clearSelectedGroups(BibDatabaseContext context) {
        selectedGroups.computeIfAbsent(context.getUid(), _ -> FXCollections.observableArrayList()).clear();
    }

    @Override
    public Optional<BibDatabaseContext> getActiveDatabase() {
        return activeDatabase.get();
    }

    @Override
    public void setActiveDatabase(@Nullable BibDatabaseContext database) {
        if (database == null) {
            LOGGER.debug("No open database detected");
        }
        activeDatabaseProperty().set(Optional.ofNullable(database));
    }

    @Override
    public void replaceActiveDatabase(@NonNull BibDatabaseContext database) {
        activeDatabaseProperty().set(Optional.empty());
        activeDatabaseProperty().set(Optional.of(database));
    }

    @Override
    public OptionalObjectProperty<Node> focusOwnerProperty() {
        return focusOwner;
    }

    @Override
    public Optional<Node> getFocusOwner() {
        return focusOwner.get();
    }

    @Override
    public ObservableList<Task<?>> getBackgroundTasks() {
        return backgroundTasks;
    }

    @Override
    public ObservableList<Task<?>> getRunningBackgroundTasks() {
        return runningBackgroundTasks;
    }

    @Override
    public void addBackgroundTask(BackgroundTask<?> backgroundTask, Task<?> task) {
        this.backgroundTasksPairs.addFirst(new Pair<>(backgroundTask, task));
    }

    @Override
    public ObservableList<Pair<BackgroundTask<?>, Task<?>>> getRunningBackgroundTasksPairs() {
        return runningBackgroundTasksPairs;
    }

    @Override
    public EasyBinding<Boolean> getAnyTasksThatWillNotBeRecoveredRunning() {
        return anyTasksThatWillNotBeRecoveredRunning;
    }

    @Override
    public DialogWindowState getDialogWindowState(String className) {
        return dialogWindowStates.get(className);
    }

    @Override
    public void setDialogWindowState(String className, DialogWindowState state) {
        dialogWindowStates.put(className, state);
    }

    @Override
    public List<String> getAllDatabasePaths() {
        List<String> list = new ArrayList<>();
        getOpenDatabases().stream()
                          .map(BibDatabaseContext::getDatabasePath)
                          .forEachOrdered(pathOptional -> pathOptional.ifPresentOrElse(
                                  path -> list.add(path.toAbsolutePath().toString()),
                                  () -> list.add("")));
        return list;
    }

    @Override
    public ObjectBinding<Optional<CommandSelectionTab>> getActiveSelectionTabProperty() {
        return new PreboundBinding<>(activeTab) {
            @Override
            protected Optional<CommandSelectionTab> computeValue() {
                return activeTab.getValue().map(Function.identity());
            }
        };
    }

    @Override
    public void addSearchHistory(String search) {
        searchHistory.remove(search);
        searchHistory.add(search);
    }

    @Override
    public ObservableList<String> getWholeSearchHistory() {
        return searchHistory;
    }

    @Override
    public List<String> getLastSearchHistory(int size) {
        int sizeSearches = searchHistory.size();
        if (size < sizeSearches) {
            return searchHistory.subList(sizeSearches - size, sizeSearches);
        }
        return searchHistory;
    }

    @Override
    public void clearSearchHistory() {
        searchHistory.clear();
    }

    @Override
    public Optional<AiGroupChatWindow> getAiChatWindowForGroup(BibDatabaseContext context, String groupName) {
        return Optional.ofNullable(groupAiChatWindows.get(context.getUid()))
                       .flatMap(innerMap -> Optional.ofNullable(innerMap.get(groupName)));
    }

    @Override
    public void setAiChatWindowForGroup(BibDatabaseContext context, String groupName, AiGroupChatWindow aiGroupChatWindow) {
        groupAiChatWindows.computeIfAbsent(context.getUid(), _ -> new HashMap<>())
                          .put(groupName, aiGroupChatWindow);
    }

    @Override
    public void removeAiChatWindowForGroup(BibDatabaseContext context, String groupName) {
        Map<String, AiGroupChatWindow> innerMap = groupAiChatWindows.get(context.getUid());
        if (innerMap != null) {
            innerMap.remove(groupName);
            if (innerMap.isEmpty()) {
                groupAiChatWindows.remove(context.getUid());
            }
        }
    }

    @Override
    public void closeAiChatWindows(BibDatabaseContext context) {
        Optional.ofNullable(groupAiChatWindows.remove(context.getUid()))
                .ifPresent(windows -> List.copyOf(windows.values()).forEach(AiGroupChatWindow::close));
    }

    @Override
    public BooleanProperty getEditorShowing() {
        return editorShowing;
    }

    @Override
    public void setActiveWalkthrough(Walkthrough walkthrough) {
        activeWalkthrough.set(Optional.ofNullable(walkthrough));
    }

    @Override
    public Optional<Walkthrough> getActiveWalkthrough() {
        return activeWalkthrough.get();
    }

    @Override
    public BooleanProperty canGoBackProperty() {
        return canGoBack;
    }

    @Override
    public BooleanProperty canGoForwardProperty() {
        return canGoForward;
    }
}
