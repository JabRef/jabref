package org.jabref.gui.groups;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.binding.IntegerBinding;
import javafx.beans.property.ListProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.scene.input.Dragboard;
import javafx.scene.paint.Color;

import org.jabref.gui.DragAndDropDataFormats;
import org.jabref.gui.StateManager;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.icon.JabRefIcon;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.CustomLocalDragboard;
import org.jabref.gui.util.DroppingMouseLocation;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.groups.GroupsFactory;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.layout.format.LatexToUnicodeFormatter;
import org.jabref.logic.search.SearchContext;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.FieldChange;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.groups.AbstractGroup;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.AutomaticDateGroup;
import org.jabref.model.groups.AutomaticEntryTypeGroup;
import org.jabref.model.groups.AutomaticGroup;
import org.jabref.model.groups.AutomaticKeywordGroup;
import org.jabref.model.groups.AutomaticPersonsGroup;
import org.jabref.model.groups.DateGroup;
import org.jabref.model.groups.EntryTypeGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupEntryChanger;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.KeywordGroup;
import org.jabref.model.groups.LastNameGroup;
import org.jabref.model.groups.MissingKeywordGroup;
import org.jabref.model.groups.RegexKeywordGroup;
import org.jabref.model.groups.SearchGroup;
import org.jabref.model.groups.TexGroup;
import org.jabref.model.groups.UnknownGroup;
import org.jabref.model.search.event.IndexAddedOrUpdatedEvent;
import org.jabref.model.search.event.IndexRemovedEvent;
import org.jabref.model.search.event.IndexStartedEvent;
import org.jabref.model.search.event.SearchMetadataChangedEvent;
import org.jabref.model.search.query.SearchQuery;

import com.google.common.eventbus.Subscribe;
import com.tobiasdiez.easybind.EasyBind;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GroupNodeViewModel {

    private static final Logger LOGGER = LoggerFactory.getLogger(GroupNodeViewModel.class);
    private static final int BULK_CHANGE_THRESHOLD = 10;

    private final SimpleObjectProperty<String> displayName;
    private final boolean isRoot;
    private final ObservableList<GroupNodeViewModel> children;
    private final ListProperty<GroupTreeNode> observedChildNodes = new SimpleListProperty<>(FXCollections.emptyObservableList());
    private @Nullable GroupNodeViewModel parentViewModel;
    private final BibDatabaseContext databaseContext;
    private final StateManager stateManager;
    private final GroupTreeNode groupNode;
    /// Internal cache of matched entry IDs.
    ///
    /// Kept as a plain `Set` instead of an `ObservableSet`, because group refreshes and search-index updates can
    /// overlap while the UI stays responsive (for example inside modal dialogs). Exposing collection change events
    /// for this cache made bulk refreshes re-entrant and could trigger `ConcurrentModificationException`.
    // [impl->adr~use-entryid-for-bibentries~1]
    private final Set<String> matchedEntries = new HashSet<>();
    /// Guards both the matched-entry cache and the derived hit-count property so readers observe a consistent pair.
    private final Object matchedEntriesLock = new Object();
    /// UI-facing count derived from [#matchedEntries]. The sidebar binds to this property instead of the cache itself.
    private final ReadOnlyIntegerWrapper matchedEntriesCount = new ReadOnlyIntegerWrapper(0);
    private final SimpleBooleanProperty hasChildren;
    private final SimpleBooleanProperty expandedProperty = new SimpleBooleanProperty();
    private final BooleanBinding anySelectedEntriesMatched;
    private final BooleanBinding allSelectedEntriesMatched;
    private final SelectedEntryUpdates databaseEntryUpdates;
    private final SelectedEntryUpdates matchUpdates;
    private final Map<GroupTreeNode, GroupNodeViewModel> movingViewModels;
    private final boolean ownsDatabaseEntryUpdates;
    private final TaskExecutor taskExecutor;
    private final CustomLocalDragboard localDragBoard;
    private final GuiPreferences preferences;
    @SuppressWarnings("FieldCanBeLocal")
    private final ObservableList<BibEntry> entriesList;
    private final ListChangeListener<BibEntry> databaseChangeListener = this::onDatabaseChanged;
    private final ListChangeListener<GroupNodeViewModel> childrenChangeListener = this::onChildrenChanged;
    private final SearchIndexListener searchIndexListener = new SearchIndexListener();
    @SuppressWarnings("FieldCanBeLocal")
    private final InvalidationListener onInvalidatedGroup = _ -> refreshGroup();
    private final List<Future<?>> searchIndexFutures = Collections.synchronizedList(new ArrayList<>());
    private @Nullable BackgroundTask<List<BibEntry>> currentUpdateTask;
    private @Nullable Future<?> currentUpdateFuture;
    private boolean matchedEntriesInitialized;
    private boolean matchedEntriesUpdateInProgress;
    private boolean matchedEntriesUpdatePending;
    private boolean disposed;
    /// Completes when the initial search-group membership query has finished. For non-search groups this is already complete.
    private final CompletableFuture<Void> membershipReady;

    public GroupNodeViewModel(@NonNull BibDatabaseContext databaseContext,
                              @NonNull StateManager stateManager,
                              @NonNull TaskExecutor taskExecutor,
                              @NonNull GroupTreeNode groupNode,
                              @NonNull CustomLocalDragboard localDragBoard,
                              @NonNull GuiPreferences preferences) {
        this(databaseContext, stateManager, taskExecutor, groupNode, localDragBoard, preferences, null, new IdentityHashMap<>());
    }

    private GroupNodeViewModel(BibDatabaseContext databaseContext,
                               StateManager stateManager,
                               TaskExecutor taskExecutor,
                               GroupTreeNode groupNode,
                               CustomLocalDragboard localDragBoard,
                               GuiPreferences preferences,
                               @Nullable SelectedEntryUpdates sharedDatabaseEntryUpdates,
                               Map<GroupTreeNode, GroupNodeViewModel> movingViewModels) {
        this.databaseContext = databaseContext;
        this.taskExecutor = taskExecutor;
        this.stateManager = stateManager;
        this.groupNode = groupNode;
        this.localDragBoard = localDragBoard;
        this.preferences = preferences;
        this.movingViewModels = movingViewModels;
        ObservableList<BibEntry> selectedEntries = stateManager.getSelectedEntries();
        ownsDatabaseEntryUpdates = sharedDatabaseEntryUpdates == null;
        databaseEntryUpdates = sharedDatabaseEntryUpdates == null
                               ? new SelectedEntryUpdates(selectedEntries)
                               : sharedDatabaseEntryUpdates;
        // Search groups refresh when their search backend updates their membership.
        matchUpdates = groupNode.getGroup() instanceof SearchGroup
                       ? new SelectedEntryUpdates(selectedEntries)
                       : databaseEntryUpdates;

        displayName = new SimpleObjectProperty<>(new LatexToUnicodeFormatter().format(localizedName(groupNode.getGroup())));
        isRoot = groupNode.isRoot();
        if (groupNode.getGroup() instanceof AutomaticGroup automaticGroup) {
            children = automaticGroup.createSubgroups(this.databaseContext.getDatabase().getEntries())
                                     .stream()
                                     .map(this::toChildViewModel)
                                     .sorted((group1, group2) -> group1.getDisplayName().compareToIgnoreCase(group2.getDisplayName()))
                                     .collect(Collectors.toCollection(FXCollections::observableArrayList));
        } else {
            observedChildNodes.set(groupNode.getChildren());
            children = EasyBind.mapBacked(observedChildNodes, this::toChildViewModel);
            children.addListener((ListChangeListener<GroupNodeViewModel>) change -> {
                while (change.next()) {
                    for (GroupNodeViewModel removed : change.getRemoved()) {
                        if (!movingViewModels.containsKey(removed.groupNode)) {
                            removed.dispose();
                        }
                    }
                }
            });
        }
        if (groupNode.getGroup() instanceof TexGroup) {
            databaseContext.getMetaData().groupsBinding().addListener(new WeakInvalidationListener(onInvalidatedGroup));
        }

        hasChildren = new SimpleBooleanProperty();
        hasChildren.bind(Bindings.isNotEmpty(children));
        children.addListener(childrenChangeListener);
        expandedProperty.set(groupNode.getGroup().isExpanded());
        expandedProperty.addListener((_, _, newValue) -> groupNode.getGroup().setExpanded(newValue));

        // Register listener
        // The wrapper created by the FXCollections will set a weak listener on the wrapped list. This weak listener gets garbage collected. Hence, we need to maintain a reference to this list.
        entriesList = databaseContext.getDatabase().getEntries();
        entriesList.addListener(databaseChangeListener);
        if (ownsDatabaseEntryUpdates) {
            entriesList.addListener(databaseEntryUpdates);
        }

        anySelectedEntriesMatched = Bindings.createBooleanBinding(
                () -> selectedEntries.stream().anyMatch(groupNode::matches),
                selectedEntries, matchUpdates.revisionProperty());
        // 'allMatch' returns 'true' for empty streams, so this has to be checked explicitly
        allSelectedEntriesMatched = Bindings.createBooleanBinding(
                () -> !selectedEntries.isEmpty() && selectedEntries.stream().allMatch(groupNode::matches),
                selectedEntries, matchUpdates.revisionProperty());

        this.databaseContext.getDatabase().registerListener(searchIndexListener);

        if (isAllEntriesGroup()) {
            updateAllEntriesCount();
        }
        membershipReady = groupNode.getGroup() instanceof SearchGroup
                          ? new CompletableFuture<>()
                          : CompletableFuture.completedFuture(null);
        searchIndexListener.refreshAllMatches();
    }

    public GroupNodeViewModel(BibDatabaseContext databaseContext, StateManager stateManager, TaskExecutor taskExecutor, AbstractGroup group, CustomLocalDragboard localDragboard, GuiPreferences preferences) {
        this(databaseContext, stateManager, taskExecutor, new GroupTreeNode(group), localDragboard, preferences);
    }

    /// Group names are serialized, so the generated [MissingKeywordGroup] keeps an English name in the model.
    /// Only the name shown in the groups panel is localized.
    private static String localizedName(AbstractGroup group) {
        if (group instanceof MissingKeywordGroup) {
            return Localization.lang("No value");
        }
        return group.getName();
    }

    static GroupNodeViewModel getAllEntriesGroup(BibDatabaseContext newDatabase, StateManager stateManager, TaskExecutor taskExecutor, CustomLocalDragboard localDragBoard, GuiPreferences preferences) {
        return new GroupNodeViewModel(newDatabase, stateManager, taskExecutor, GroupsFactory.createAllEntriesGroup(), localDragBoard, preferences);
    }

    private GroupNodeViewModel toChildViewModel(GroupTreeNode child) {
        GroupNodeViewModel childViewModel = movingViewModels.remove(child);
        if (childViewModel == null) {
            childViewModel = new GroupNodeViewModel(databaseContext, stateManager, taskExecutor, child, localDragBoard,
                    preferences, databaseEntryUpdates, movingViewModels);
        }
        childViewModel.parentViewModel = this;
        return childViewModel;
    }

    /// @return what the assignment changed, for the caller to record — this does not touch the
    ///         journal itself, because whether the assignment is a step of its own or part of a
    ///         larger one is the caller's to know
    ///
    /// TODO: warn before assigning to a group whose membership is written to a field other than
    ///  `keywords`, since that edits the entries in a way the user may not expect.
    public List<FieldChange> addEntriesToGroup(List<BibEntry> entries) {
        // The database listener sees the changed entries and refreshes the selection match status
        return groupNode.addEntriesToGroup(entries);
    }

    public SimpleBooleanProperty expandedProperty() {
        return expandedProperty;
    }

    public BooleanBinding anySelectedEntriesMatchedProperty() {
        return anySelectedEntriesMatched;
    }

    public BooleanBinding allSelectedEntriesMatchedProperty() {
        return allSelectedEntriesMatched;
    }

    public SimpleBooleanProperty hasChildrenProperty() {
        return hasChildren;
    }

    public String getDisplayName() {
        return displayName.get();
    }

    public void setDisplayName(String newName) {
        displayName.set(newName);
    }

    public boolean isRoot() {
        return isRoot;
    }

    public String getDescription() {
        if (isUnknownGroup()) {
            return Localization.lang("This version of JabRef does not support this type of group.");
        }
        return groupNode.getGroup().getDescription().orElse("");
    }

    public IntegerBinding getHits() {
        return Bindings.createIntegerBinding(matchedEntriesCount::get, matchedEntriesCount.getReadOnlyProperty());
    }

    /// Returns a future that completes when the initial search-group membership query has finished.
    /// For non-search groups, the returned future is already complete.
    public CompletableFuture<Void> whenMembershipReady() {
        return membershipReady;
    }

    void ensureMatchedEntriesLoaded() {
        // Also guard on "in progress": this method only needs the initial load, and cells re-render
        // frequently — queueing a pending re-run here would rescan the whole database once per burst.
        if (!disposed && !matchedEntriesInitialized && !matchedEntriesUpdateInProgress) {
            updateMatchedEntries();
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if ((o == null) || (getClass() != o.getClass())) {
            return false;
        }

        GroupNodeViewModel that = (GroupNodeViewModel) o;

        return groupNode.equals(that.groupNode);
    }

    @Override
    public String toString() {
        Set<String> matchedEntriesSnapshot;
        // Snapshot under the same lock used by writers so debug output never iterates the live set mid-mutation.
        synchronized (matchedEntriesLock) {
            matchedEntriesSnapshot = Set.copyOf(matchedEntries);
        }

        return "GroupNodeViewModel{" +
                "displayName='" + displayName + '\'' +
                ", isRoot=" + isRoot +
                ", icon='" + getIcon() + '\'' +
                ", children=" + children +
                ", databaseContext=" + databaseContext +
                ", groupNode=" + groupNode +
                ", matchedEntries=" + matchedEntriesSnapshot +
                '}';
    }

    @Override
    public int hashCode() {
        return groupNode.hashCode();
    }

    public JabRefIcon getIcon() {
        Optional<String> iconName = groupNode.getGroup().getIconName();
        return iconName.flatMap(this::parseIcon)
                       .orElseGet(this::createDefaultIcon);
    }

    private JabRefIcon createDefaultIcon() {
        Color color = groupNode.getGroup().getColor().map(Color::valueOf).orElse(IconTheme.DEFAULT_GROUP_COLOR);
        return IconTheme.JabRefIcons.DEFAULT_GROUP_ICON_COLORED.withColor(color);
    }

    private Optional<JabRefIcon> parseIcon(String iconCode) {
        return IconTheme.findGroupIcon(iconCode)
                        .map(icon -> icon.withColor(getColor()));
    }

    public ObservableList<GroupNodeViewModel> getChildren() {
        return children;
    }

    void dispose() {
        if (disposed) {
            return;
        }

        disposed = true;
        parentViewModel = null;
        if (currentUpdateTask != null) {
            currentUpdateTask.cancel(true);
            currentUpdateTask = null;
        }
        if (currentUpdateFuture != null) {
            currentUpdateFuture.cancel(true);
            currentUpdateFuture = null;
        }
        searchIndexListener.cancelFullSearch();
        synchronized (searchIndexFutures) {
            for (Future<?> future : searchIndexFutures) {
                future.cancel(true);
            }
            searchIndexFutures.clear();
        }
        entriesList.removeListener(databaseChangeListener);
        children.removeListener(childrenChangeListener);
        if (ownsDatabaseEntryUpdates) {
            entriesList.removeListener(databaseEntryUpdates);
        }
        anySelectedEntriesMatched.dispose();
        allSelectedEntriesMatched.dispose();
        databaseContext.getDatabase().unregisterListener(searchIndexListener);
        children.forEach(GroupNodeViewModel::dispose);
        // Detach from the model immediately so disposed trees cannot construct children on a later move.
        observedChildNodes.set(FXCollections.emptyObservableList());
    }

    public GroupTreeNode getGroupNode() {
        return groupNode;
    }

    private void onChildrenChanged(ListChangeListener.Change<? extends GroupNodeViewModel> change) {
        boolean hierarchyChanged = false;
        while (change.next()) {
            if (change.wasRemoved()) {
                for (GroupNodeViewModel removedChild : change.getRemoved()) {
                    if (removedChild.parentViewModel == this) {
                        removedChild.parentViewModel = null;
                    }
                }
                hierarchyChanged = true;
            }

            if (change.wasAdded()) {
                for (GroupNodeViewModel addedChild : change.getAddedSubList()) {
                    addedChild.parentViewModel = this;
                }
                hierarchyChanged = true;
            }
        }

        if (hierarchyChanged) {
            refreshHierarchicalCount();
        }
    }

    private void refreshHierarchicalCount() {
        if (disposed || isAllEntriesGroup()
                || groupNode.getGroup().getHierarchicalContext() != GroupHierarchyType.INCLUDING) {
            return;
        }

        if (matchedEntriesInitialized || matchedEntriesUpdateInProgress) {
            updateMatchedEntries();
        }

        refreshSelectedGroupMatches();

        Optional.ofNullable(parentViewModel)
                .ifPresent(GroupNodeViewModel::refreshHierarchicalCount);
    }

    private void refreshSelectedGroupMatches() {
        ObservableList<GroupTreeNode> selectedGroups = stateManager.getSelectedGroups(databaseContext);
        for (int i = 0; i < selectedGroups.size(); i++) {
            if (selectedGroups.get(i) == groupNode) {
                // Notify the table to rebuild its matcher without changing the selection.
                selectedGroups.set(i, groupNode);
                return;
            }
        }
    }

    /// Gets invoked if an entry in the current database changes.
    ///
    /// @implNote Search groups are updated in [SearchIndexListener].
    private void onDatabaseChanged(ListChangeListener.Change<? extends BibEntry> change) {
        if (isAllEntriesGroup()) {
            updateMatchedEntries();
            return;
        }

        if (groupNode.getGroup() instanceof SearchGroup) {
            return;
        }
        while (change.next()) {
            /// A replacement or a large addition represents a bulk mutation, so recompute on the background executor
            /// instead of matching every added entry on the JavaFX thread.
            // [impl->req~ux.large-library.bulk-entry-removal~1]
            if (change.wasReplaced() || change.getRemovedSize() > BULK_CHANGE_THRESHOLD || change.getAddedSize() > BULK_CHANGE_THRESHOLD) {
                updateMatchedEntries();
            } else if (change.wasPermutated()) {
                // Nothing to do, as permutation doesn't change matched entries
            } else if (change.wasUpdated()) {
                change.getList().subList(change.getFrom(), change.getTo()).forEach(this::updateEntryMatch);
            } else {
                for (BibEntry removedEntry : change.getRemoved()) {
                    // ADR-0038
                    removeMatchedEntry(removedEntry.getId());
                }
                change.getAddedSubList().forEach(this::updateEntryMatch);
            }
        }
    }

    private void refreshGroup() {
        UiTaskExecutor.runInJavaFXThread(() -> {
            updateMatchedEntries(); // Update the entries matched by the group
            // "Re-add" to the selected groups if it were selected, this refreshes the entries the user views
            ObservableList<GroupTreeNode> selectedGroups = this.stateManager.getSelectedGroups(this.databaseContext);
            if (selectedGroups.remove(this.groupNode)) {
                selectedGroups.add(this.groupNode);
            }
        });
    }

    void updateMatchedEntries() {
        if (disposed) {
            return;
        }

        // [impl->req~ux.active-library.preview-responsiveness~1]
        if (!preferences.getGroupsPreferences().shouldDisplayGroupCount()) {
            // A skipped recompute leaves the cache stale: force a reload when counts are re-enabled,
            // and clear now so rebinding never briefly shows the outdated number
            matchedEntriesInitialized = false;
            clearMatchedEntries();
            return;
        }

        if (isAllEntriesGroup()) {
            updateAllEntriesCount();
            return;
        }

        if (matchedEntriesUpdateInProgress) {
            matchedEntriesUpdatePending = true;
            return;
        }

        Predicate<BibEntry> matchSnapshot = createMatchSnapshot();
        matchedEntriesUpdateInProgress = true;
        BackgroundTask<List<BibEntry>> updateTask = BackgroundTask
                .wrap(() -> {
                    if (disposed || Thread.currentThread().isInterrupted()) {
                        return List.<BibEntry>of();
                    }
                    List<BibEntry> entriesSnapshot = databaseContext.getDatabase().getEntriesSnapshot();
                    List<BibEntry> matched = new ArrayList<>();
                    for (BibEntry entry : entriesSnapshot) {
                        if (disposed || Thread.currentThread().isInterrupted()) {
                            return List.<BibEntry>of();
                        }
                        if (matchSnapshot.test(entry)) {
                            matched.add(entry);
                        }
                    }
                    return matched;
                })
                .onSuccess(entries -> {
                    if (disposed) {
                        return;
                    }
                    replaceMatchedEntries(entries);
                    matchedEntriesInitialized = true;
                    completeMatchedEntriesUpdate();
                })
                .onFailure(e -> {
                    LOGGER.warn("Could not update matched entries for group {}", groupNode.getName(), e);
                    completeMatchedEntriesUpdate();
                });
        currentUpdateTask = updateTask;
        // schedule() routes to the executor's separate scheduled pool, keeping the main worker pool
        // free for preview rendering — do not "simplify" to executeWith()
        currentUpdateFuture = taskExecutor.schedule(updateTask, 0, TimeUnit.MILLISECONDS);
    }

    private void completeMatchedEntriesUpdate() {
        matchedEntriesUpdateInProgress = false;
        currentUpdateTask = null;
        currentUpdateFuture = null;
        if (matchedEntriesUpdatePending) {
            matchedEntriesUpdatePending = false;
            updateMatchedEntries();
        }
    }

    private void addMatchedEntry(String entryId) {
        synchronized (matchedEntriesLock) {
            if (matchedEntries.add(entryId)) {
                matchedEntriesCount.set(matchedEntries.size());
            }
        }
    }

    private void removeMatchedEntry(String entryId) {
        synchronized (matchedEntriesLock) {
            if (matchedEntries.remove(entryId)) {
                matchedEntriesCount.set(matchedEntries.size());
            }
        }
    }

    private void clearMatchedEntries() {
        synchronized (matchedEntriesLock) {
            if (!matchedEntries.isEmpty() || matchedEntriesCount.get() != 0) {
                matchedEntries.clear();
                matchedEntriesCount.set(0);
            }
        }
    }

    private void updateAllEntriesCount() {
        synchronized (matchedEntriesLock) {
            matchedEntries.clear();
            matchedEntriesCount.set(databaseContext.getDatabase().getEntryCount());
        }
        matchedEntriesInitialized = true;
    }

    private void replaceMatchedEntries(List<BibEntry> entries) {
        synchronized (matchedEntriesLock) {
            matchedEntries.clear();
            entries.stream()
                   .map(BibEntry::getId)
                   .forEach(matchedEntries::add);
            matchedEntriesCount.set(matchedEntries.size());
        }
    }

    public GroupTreeNode addSubgroup(AbstractGroup subgroup) {
        return groupNode.addSubgroup(subgroup);
    }

    void toggleExpansion() {
        expandedProperty().set(!expandedProperty().get());
    }

    boolean isMatchedBy(String searchString) {
        return StringUtil.isBlank(searchString) || StringUtil.containsIgnoreCase(getDisplayName(), searchString);
    }

    public Color getColor() {
        return groupNode.getGroup().getColor().map(Color::valueOf).orElse(IconTheme.DEFAULT_GROUP_COLOR);
    }

    public String getPath() {
        return groupNode.getPath();
    }

    public Optional<GroupNodeViewModel> getChildByPath(String pathToSource) {
        return groupNode.getChildByPath(pathToSource).flatMap(this::findGroupNodeViewModelByIdentity);
    }

    public Optional<GroupNodeViewModel> findGroupNodeViewModel(GroupTreeNode targetNode) {
        return findGroupNodeViewModelByIdentity(targetNode)
                .or(() -> findGroupNodeViewModelByEquality(targetNode));
    }

    private Optional<GroupNodeViewModel> findGroupNodeViewModelByIdentity(GroupTreeNode targetNode) {
        if (groupNode == targetNode) {
            return Optional.of(this);
        }
        for (GroupNodeViewModel child : children) {
            Optional<GroupNodeViewModel> found = child.findGroupNodeViewModelByIdentity(targetNode);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private Optional<GroupNodeViewModel> findGroupNodeViewModelByEquality(GroupTreeNode targetNode) {
        if (groupNode.equals(targetNode)) {
            return Optional.of(this);
        }
        for (GroupNodeViewModel child : children) {
            Optional<GroupNodeViewModel> found = child.findGroupNodeViewModelByEquality(targetNode);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    /// Decides if the content stored in the given [Dragboard] can be dropped on the given target row. Currently, the following sources are allowed:
    ///
    /// - another group (will be added as subgroup on drop)
    /// - entries if the group implements [GroupEntryChanger] (will be assigned to group on drop)
    /// - files, except on a group of an unknown type (the imported entries could not be assigned to it)
    ///
    public boolean acceptableDrop(Dragboard dragboard) {
        // TODO: we should also check isNodeDescendant
        boolean canDropOtherGroup = dragboard.hasContent(DragAndDropDataFormats.GROUP);
        boolean canDropEntries = localDragBoard.hasBibEntries() && (groupNode.getGroup() instanceof GroupEntryChanger);
        boolean canDropFiles = dragboard.hasFiles() && !isUnknownGroup();
        return canDropOtherGroup || canDropEntries || canDropFiles;
    }

    /// Moves this group, without recording: a drag can move several groups at once, so the step is
    /// opened by whoever handles the gesture — see [GroupTreeViewModel#recordTreeChange].
    public void moveTo(GroupNodeViewModel target) {
        GroupTreeNode targetNode = target.getGroupNode();
        int targetIndex = targetNode.getNumberOfChildren();
        if (getParent().filter(parent -> parent == targetNode).isPresent()) {
            targetIndex--;
        }
        moveTo(targetNode, targetIndex);
    }

    public void moveTo(GroupTreeNode target, int targetIndex) {
        if (getParent().filter(parent -> parent == target).isPresent()) {
            List<GroupTreeNode> reorderedChildren = new ArrayList<>(target.getChildren());
            reorderedChildren.removeIf(child -> child == groupNode);
            reorderedChildren.add(targetIndex, groupNode);

            Map<GroupTreeNode, Integer> positions = new IdentityHashMap<>();
            for (int i = 0; i < reorderedChildren.size(); i++) {
                positions.put(reorderedChildren.get(i), i);
            }

            target.reorderChildren(Comparator.comparingInt(
                    child -> positions.getOrDefault(child, Integer.MAX_VALUE)));
        } else {
            moveAcrossParents(target, targetIndex);
        }
    }

    // [impl->req~groups.search-moves.preserve-membership~1]
    private void moveAcrossParents(GroupTreeNode target, int targetIndex) {
        if (parentViewModel == null || targetIndex < 0 || targetIndex > target.getNumberOfChildren()) {
            groupNode.moveTo(target, targetIndex);
            return;
        }

        // Preserve the view model and its in-flight membership updates across removal and insertion.
        movingViewModels.put(groupNode, this);
        try {
            groupNode.moveTo(target, targetIndex);
        } finally {
            if (movingViewModels.remove(groupNode) != null && parentViewModel == null) {
                dispose();
            }
        }
        refreshRefiningMatches();
    }

    private void refreshRefiningMatches() {
        if (disposed || groupNode.getGroup().getHierarchicalContext() != GroupHierarchyType.REFINING) {
            return;
        }

        if (matchedEntriesInitialized || matchedEntriesUpdateInProgress) {
            updateMatchedEntries();
        }
        anySelectedEntriesMatched.invalidate();
        allSelectedEntriesMatched.invalidate();
        refreshSelectedGroupMatches();
        children.forEach(GroupNodeViewModel::refreshRefiningMatches);
    }

    public Optional<GroupTreeNode> getParent() {
        return groupNode.getParent();
    }

    public void draggedOn(GroupNodeViewModel target, DroppingMouseLocation mouseLocation) {
        // No action, if the target is the same as the source
        if (this.equals(target)) {
            return;
        }

        Optional<GroupTreeNode> targetParent = target.getParent();
        if (targetParent.isPresent()) {
            int targetIndex = target.getPositionInParent();
            // In case we want to move an item in the same parent
            // and the item is moved down, we need to adjust the target index
            if (targetParent.equals(getParent())) {
                int sourceIndex = this.getPositionInParent();
                if (sourceIndex < targetIndex) {
                    targetIndex--;
                }
            }

            // Different actions depending on where the user releases the drop in the target row
            // Bottom + top -> insert source row before / after this row
            // Center -> add as child
            switch (mouseLocation) {
                case BOTTOM ->
                        this.moveTo(targetParent.get(), targetIndex + 1);
                case CENTER ->
                        this.moveTo(target);
                case TOP ->
                        this.moveTo(targetParent.get(), targetIndex);
            }
        } else {
            // No parent = root -> just add
            this.moveTo(target);
        }
    }

    private int getPositionInParent() {
        return groupNode.getPositionInParent();
    }

    public boolean hasSubgroups() {
        return !getChildren().isEmpty();
    }

    public boolean isAllEntriesGroup() {
        return groupNode.getGroup() instanceof AllEntriesGroup;
    }

    public boolean isUnknownGroup() {
        return groupNode.getGroup() instanceof UnknownGroup;
    }

    public boolean hasSimilarSearchGroup(SearchGroup searchGroup) {
        return getChildren().stream()
                            .filter(child -> child.getGroupNode().getGroup() instanceof SearchGroup)
                            .map(child -> (SearchGroup) child.getGroupNode().getGroup())
                            .anyMatch(group -> group.equals(searchGroup));
    }

    public boolean hasAllSuggestedGroups() {
        return hasSimilarSearchGroup(GroupsFactory.createWithoutFilesGroup())
                && hasSimilarSearchGroup(GroupsFactory.createWithoutGroupsGroup());
    }

    public boolean canAddEntriesIn() {
        AbstractGroup group = groupNode.getGroup();
        return switch (group) {
            case AllEntriesGroup _,
                 SearchGroup _,
                 AutomaticKeywordGroup _,
                 AutomaticPersonsGroup _,
                 AutomaticDateGroup _,
                 DateGroup _,
                 AutomaticEntryTypeGroup _,
                 EntryTypeGroup _,
                 TexGroup _,
                 MissingKeywordGroup _,
                 UnknownGroup _ ->
                    false;
            case ExplicitGroup _ ->
                    true;
            case LastNameGroup _,
                 RegexKeywordGroup _ ->
                    groupNode.getParent()
                             .map(GroupTreeNode::getGroup)
                             .map(groupParent -> groupParent instanceof AutomaticKeywordGroup || groupParent instanceof AutomaticPersonsGroup)
                             .orElse(false);
            case KeywordGroup _ ->
                // also covers WordKeywordGroup
                    true;
            case null ->
                    throw new IllegalArgumentException("Group cannot be null");
            default ->
                    throw new UnsupportedOperationException("canAddEntriesIn method not yet implemented in group: " + group.getClass().getName());
        };
    }

    public boolean canBeDragged() {
        AbstractGroup group = groupNode.getGroup();
        return switch (group) {
            case AllEntriesGroup _ ->
                    false;
            case ExplicitGroup _,
                 SearchGroup _,
                 AutomaticKeywordGroup _,
                 AutomaticPersonsGroup _,
                 AutomaticDateGroup _,
                 AutomaticEntryTypeGroup _,
                 EntryTypeGroup _,
                 TexGroup _,
                 UnknownGroup _ ->
                    true;
            case KeywordGroup _ ->
                // KeywordGroup is parent of LastNameGroup, RegexKeywordGroup and WordKeywordGroup
                    groupNode.getParent()
                             .map(GroupTreeNode::getGroup)
                             .map(groupParent ->
                                     !(groupParent instanceof AutomaticKeywordGroup || groupParent instanceof AutomaticPersonsGroup))
                             .orElse(false);

            case null ->
                    throw new IllegalArgumentException("Group cannot be null");
            default ->
                    throw new UnsupportedOperationException("canBeDragged method not yet implemented in group: " + group.getClass().getName());
        };
    }

    public boolean canAddGroupsIn() {
        AbstractGroup group = groupNode.getGroup();
        return switch (group) {
            case AllEntriesGroup _,
                 ExplicitGroup _,
                 SearchGroup _,
                 TexGroup _ ->
                    true;
            case AutomaticKeywordGroup _,
                 AutomaticPersonsGroup _,
                 AutomaticDateGroup _,
                 DateGroup _,
                 AutomaticEntryTypeGroup _,
                 EntryTypeGroup _,
                 UnknownGroup _ ->
                    false;
            case KeywordGroup _ ->
                // KeywordGroup is parent of LastNameGroup, RegexKeywordGroup and WordKeywordGroup
                    groupNode.getParent()
                             .map(GroupTreeNode::getGroup)
                             .map(groupParent -> !(groupParent instanceof AutomaticKeywordGroup || groupParent instanceof AutomaticPersonsGroup))
                             .orElse(false);
            case null ->
                    throw new IllegalArgumentException("Group cannot be null");
            default ->
                    throw new UnsupportedOperationException("canAddGroupsIn method not yet implemented in group: " + group.getClass().getName());
        };
    }

    /// A drop on the upper or lower edge of the row adds the group next to this one, so the parent has to accept it.
    public boolean canDropGroupsAt(DroppingMouseLocation mouseLocation) {
        return switch (mouseLocation) {
            case CENTER ->
                    canAddGroupsIn();
            case TOP,
                 BOTTOM ->
                    Optional.ofNullable(parentViewModel).orElse(this).canAddGroupsIn();
        };
    }

    public boolean canRemove() {
        AbstractGroup group = groupNode.getGroup();
        return switch (group) {
            case AllEntriesGroup _ ->
                    false;
            case ExplicitGroup _,
                 SearchGroup _,
                 AutomaticKeywordGroup _,
                 AutomaticPersonsGroup _,
                 AutomaticDateGroup _,
                 AutomaticEntryTypeGroup _,
                 DateGroup _,
                 EntryTypeGroup _,
                 TexGroup _,
                 UnknownGroup _ ->
                    true;
            case KeywordGroup _ ->
                // KeywordGroup is parent of LastNameGroup, RegexKeywordGroup and WordKeywordGroup
                    groupNode.getParent()
                             .map(GroupTreeNode::getGroup)
                             .map(groupParent -> !(groupParent instanceof AutomaticKeywordGroup || groupParent instanceof AutomaticPersonsGroup))
                             .orElse(false);
            case null ->
                    throw new IllegalArgumentException("Group cannot be null");
            default ->
                    throw new UnsupportedOperationException("canRemove method not yet implemented in group: " + group.getClass().getName());
        };
    }

    public boolean isEditable() {
        AbstractGroup group = groupNode.getGroup();
        return switch (group) {
            case AllEntriesGroup _,
                 DateGroup _,
                 EntryTypeGroup _,
                 UnknownGroup _ ->
                    false;
            case ExplicitGroup _,
                 SearchGroup _,
                 AutomaticKeywordGroup _,
                 AutomaticPersonsGroup _,
                 AutomaticDateGroup _,
                 AutomaticEntryTypeGroup _,
                 TexGroup _ ->
                    true;
            case KeywordGroup _ ->
                // KeywordGroup is parent of LastNameGroup, RegexKeywordGroup and WordKeywordGroup
                    groupNode.getParent()
                             .map(GroupTreeNode::getGroup)
                             .map(groupParent -> !(groupParent instanceof AutomaticKeywordGroup || groupParent instanceof AutomaticPersonsGroup))
                             .orElse(false);

            case null ->
                    throw new IllegalArgumentException("Group cannot be null");
            default ->
                    throw new UnsupportedOperationException("isEditable method not yet implemented in group: " + group.getClass().getName());
        };
    }

    private void updateEntryMatch(BibEntry entry) {
        if (groupNode.getGroup().getHierarchicalContext() == GroupHierarchyType.REFINING
            ? groupNode.matches(entry)
            : matchesWithinUnion(entry)) {
            addMatchedEntry(entry.getId());
        } else {
            removeMatchedEntry(entry.getId());
        }
    }

    /// A refining child contributes its own matches to a union, without applying its parent filter.
    /// Traversing the view model also includes generated subgroups that are absent from the model tree.
    // [impl->req~groups.union-count.hierarchy~1]
    private boolean matchesWithinUnion(BibEntry entry) {
        AbstractGroup group = groupNode.getGroup();
        if (group.contains(entry)) {
            return true;
        }
        if (group.getHierarchicalContext() == GroupHierarchyType.INCLUDING) {
            for (GroupNodeViewModel child : children) {
                if (child.matchesWithinUnion(entry)) {
                    return true;
                }
            }
        }
        return false;
    }

    private Predicate<BibEntry> createMatchSnapshot() {
        if (groupNode.getGroup().getHierarchicalContext() == GroupHierarchyType.REFINING) {
            return groupNode.getSearchMatcher()::isMatch;
        }
        return createUnionMatchSnapshot();
    }

    private Predicate<BibEntry> createUnionMatchSnapshot() {
        AbstractGroup group = groupNode.getGroup();
        if (group.getHierarchicalContext() != GroupHierarchyType.INCLUDING) {
            return group::contains;
        }

        List<Predicate<BibEntry>> childMatchers = children.stream()
                                                          .map(GroupNodeViewModel::createUnionMatchSnapshot)
                                                          .toList();
        return entry -> {
            if (group.contains(entry)) {
                return true;
            }
            for (Predicate<BibEntry> matcher : childMatchers) {
                if (matcher.test(entry)) {
                    return true;
                }
            }
            return false;
        };
    }

    // [impl->req~groups.union-count.search-updates~1]
    private void updateSearchDependentCounts(List<BibEntry> changedEntries) {
        if (disposed) {
            return;
        }

        if (matchedEntriesUpdateInProgress
                || (matchedEntriesInitialized && changedEntries.size() > BULK_CHANGE_THRESHOLD)) {
            updateMatchedEntries();
        } else if (matchedEntriesInitialized || groupNode.getGroup() instanceof SearchGroup) {
            for (BibEntry entry : changedEntries) {
                if (databaseContext.getDatabase().getEntryById(entry.getId()).orElse(null) == entry) {
                    updateEntryMatch(entry);
                } else {
                    removeMatchedEntry(entry.getId());
                }
            }
        }

        Optional.ofNullable(parentViewModel)
                .filter(parent -> parent.groupNode.getGroup().getHierarchicalContext() == GroupHierarchyType.INCLUDING)
                .ifPresent(parent -> parent.updateSearchDependentCounts(changedEntries));
    }

    class SearchIndexListener {
        private final Map<String, Long> pendingMatches = new HashMap<>();
        private long matchRevision;
        private long fullSearchRevision;
        private @Nullable Map<String, Boolean> fullSearchOverrides;
        private @Nullable Future<?> fullSearchFuture;

        @Subscribe
        public void listen(IndexStartedEvent event) {
            UiTaskExecutor.runNowOrInJavaFXThread(this::refreshAllMatches);
        }

        // [impl->req~groups.search-refresh.background~1]
        private void refreshAllMatches() {
            if (disposed || !(groupNode.getGroup() instanceof SearchGroup searchGroup)) {
                return;
            }

            long revision = ++fullSearchRevision;
            if (fullSearchFuture != null) {
                fullSearchFuture.cancel(true);
            }
            pendingMatches.clear();
            // Keep entry-level updates that finish after the full search started.
            Map<String, Boolean> overrides = new HashMap<>();
            fullSearchOverrides = overrides;
            SearchContext searchContext = stateManager.getSearchContext(databaseContext);
            SearchQuery query = searchGroup.getSearchQuery();
            BackgroundTask<HashSet<String>> searchTask = BackgroundTask
                    .wrap(() -> new HashSet<>(searchContext.search(query).getMatchedEntries()))
                    .onSuccess(matches -> {
                        if (disposed || revision != fullSearchRevision || groupNode.getGroup() != searchGroup) {
                            return;
                        }
                        fullSearchOverrides = null;
                        fullSearchFuture = null;
                        overrides.forEach((entryId, matched) -> {
                            if (matched) {
                                matches.add(entryId);
                            } else {
                                matches.remove(entryId);
                            }
                        });
                        searchGroup.setMatchedEntries(matches);
                        membershipReady.complete(null);
                        anySelectedEntriesMatched.invalidate();
                        allSelectedEntriesMatched.invalidate();
                        refreshGroup();
                        Optional.ofNullable(parentViewModel).ifPresent(GroupNodeViewModel::refreshHierarchicalCount);
                        children.forEach(GroupNodeViewModel::refreshRefiningMatches);
                        databaseContext.getMetaData().groupsBinding().invalidate();
                    })
                    .onFailure(exception -> {
                        if (revision == fullSearchRevision) {
                            fullSearchOverrides = null;
                            fullSearchFuture = null;
                            membershipReady.completeExceptionally(exception);
                        }
                        LOGGER.warn("Could not refresh search group {}", groupNode.getName(), exception);
                    });
            fullSearchFuture = taskExecutor.schedule(searchTask, 0, TimeUnit.MILLISECONDS);
        }

        private void cancelFullSearch() {
            if (fullSearchFuture != null) {
                fullSearchFuture.cancel(true);
                fullSearchFuture = null;
            }
            fullSearchOverrides = null;
        }

        private void recordFullSearchOverride(String entryId, boolean matched) {
            if (fullSearchOverrides != null) {
                fullSearchOverrides.put(entryId, matched);
            }
        }

        @Subscribe
        public void listen(IndexAddedOrUpdatedEvent event) {
            updateSearchGroupMatches(event.entries());
        }

        @Subscribe
        public void listen(SearchMetadataChangedEvent event) {
            removeSearchGroupMatches(event.removedEntries());
            updateSearchGroupMatches(event.updatedEntries());
        }

        private void updateSearchGroupMatches(List<BibEntry> entries) {
            if (disposed || entries.isEmpty() || !(groupNode.getGroup() instanceof SearchGroup searchGroup)) {
                return;
            }
            long revision = ++matchRevision;
            entries.forEach(entry -> pendingMatches.put(entry.getId(), revision));
            SearchContext searchContext = stateManager.getSearchContext(databaseContext);
            BackgroundTask<List<SearchGroupMatch>> indexTask = BackgroundTask.wrap(() -> {
                List<SearchGroupMatch> matches = new ArrayList<>(entries.size());
                for (BibEntry entry : entries) {
                    if (Thread.currentThread().isInterrupted()) {
                        break;
                    }
                    matches.add(new SearchGroupMatch(entry, searchContext.isEntryMatched(entry, searchGroup.getSearchQuery())));
                }
                return matches;
            });
            indexTask.onSuccess(matches -> applySearchGroupMatches(searchGroup, matches, revision));
            indexTask.onFailure(exception -> {
                entries.forEach(entry -> pendingMatches.remove(entry.getId(), revision));
                LOGGER.warn("Could not update matched entries for search group {}", groupNode.getName(), exception);
            });
            indexTask.onFinished(() -> searchIndexFutures.removeIf(Future::isDone));
            Future<?> future = indexTask.executeWith(taskExecutor);
            if (future != null) {
                if (disposed) {
                    future.cancel(true);
                } else if (!future.isDone()) {
                    searchIndexFutures.add(future);
                }
            }
        }

        private void applySearchGroupMatches(SearchGroup searchGroup, List<SearchGroupMatch> matches, long revision) {
            if (disposed) {
                return;
            }
            List<BibEntry> updatedEntries = new ArrayList<>(matches.size());
            for (SearchGroupMatch match : matches) {
                BibEntry entry = match.entry();
                if (!pendingMatches.remove(entry.getId(), revision) || groupNode.getGroup() != searchGroup
                        || databaseContext.getDatabase().getEntryById(entry.getId()).filter(current -> current == entry).isEmpty()) {
                    continue;
                }
                searchGroup.updateMatches(entry, match.matched());
                recordFullSearchOverride(entry.getId(), match.matched());
                updatedEntries.add(entry);
            }
            if (!updatedEntries.isEmpty()) {
                updateSearchDependentCounts(updatedEntries);
                matchUpdates.scheduleRefresh(updatedEntries);
                databaseContext.getMetaData().groupsBinding().invalidate();
                databaseContext.getDatabase().postEvent(new SearchGroupMembershipUpdatedEvent(List.copyOf(updatedEntries)));
            }
        }

        @Subscribe
        public void listen(IndexRemovedEvent event) {
            removeSearchGroupMatches(event.entries());
        }

        private void removeSearchGroupMatches(List<BibEntry> entries) {
            if (disposed || entries.isEmpty() || !(groupNode.getGroup() instanceof SearchGroup searchGroup)) {
                return;
            }
            for (BibEntry entry : entries) {
                pendingMatches.remove(entry.getId());
                searchGroup.updateMatches(entry, false);
                recordFullSearchOverride(entry.getId(), false);
            }
            updateSearchDependentCounts(entries);
            matchUpdates.scheduleRefresh(entries);
            databaseContext.getMetaData().groupsBinding().invalidate();
        }
    }

    @NullMarked
    private record SearchGroupMatch(BibEntry entry, boolean matched) {
    }
}
