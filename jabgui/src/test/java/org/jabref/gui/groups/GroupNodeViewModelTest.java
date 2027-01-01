package org.jabref.gui.groups;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.binding.IntegerBinding;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.input.Dragboard;

import org.jabref.gui.StateManager;
import org.jabref.gui.icon.JabRefSvgIcon;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.undo.HeadlessGuiUndoManager;
import org.jabref.gui.util.CustomLocalDragboard;
import org.jabref.gui.util.DroppingMouseLocation;
import org.jabref.logic.search.NoOpSearchBackend;
import org.jabref.logic.search.SearchContext;
import org.jabref.logic.search.inmemory.InMemorySearchBackend;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.AbstractGroup;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.AutomaticKeywordGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.SearchGroup;
import org.jabref.model.groups.UnknownGroup;
import org.jabref.model.groups.WordKeywordGroup;
import org.jabref.model.search.SearchFlags;
import org.jabref.model.search.event.IndexAddedOrUpdatedEvent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
class GroupNodeViewModelTest {

    private StateManager stateManager;
    private BibDatabaseContext databaseContext;
    private GroupNodeViewModel viewModel;
    private TaskExecutor taskExecutor;
    private GuiPreferences preferences;

    @BeforeEach
    void setUp() {
        stateManager = mock(StateManager.class);
        when(stateManager.getUndoManager(any())).thenReturn(new HeadlessGuiUndoManager());
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.emptyObservableList());
        when(stateManager.getSelectedGroups(any())).thenReturn(FXCollections.observableArrayList());
        databaseContext = new BibDatabaseContext();
        taskExecutor = new CurrentThreadTaskExecutor();
        preferences = mock(GuiPreferences.class);
        when(preferences.getGroupsPreferences()).thenReturn(new GroupsPreferences(
                EnumSet.noneOf(GroupViewMode.class),
                true,
                true,
                false,
                GroupHierarchyType.INDEPENDENT,
                false
        ));
        SearchContext searchContext = new SearchContext(
                new SimpleBooleanProperty(false),
                NoOpSearchBackend::new,
                () -> new InMemorySearchBackend(databaseContext, new BibEntryPreferences(','))
        );
        when(stateManager.getSearchContext(any())).thenReturn(searchContext);

        viewModel = getViewModelForGroup(
                new WordKeywordGroup("Test group", GroupHierarchyType.INDEPENDENT, StandardField.TITLE, "search", true, ',', false));
    }

    @Test
    void getDisplayNameConvertsLatexToUnicode() {
        GroupNodeViewModel viewModel = getViewModelForGroup(
                new WordKeywordGroup("\\beta", GroupHierarchyType.INDEPENDENT, StandardField.TITLE, "search", true, ',', false));
        assertEquals("β", viewModel.getDisplayName());
    }

    @Test
    void alwaysMatchedByEmptySearchString() {
        assertTrue(viewModel.isMatchedBy(""));
    }

    @Test
    void isMatchedIfContainsPartOfSearchString() {
        assertTrue(viewModel.isMatchedBy("est"));
    }

    @Test
    void treeOfAutomaticKeywordGroupIsCombined() {
        BibEntry entryOne = new BibEntry().withField(StandardField.KEYWORDS, "A > B > B1, A > C");
        BibEntry entryTwo = new BibEntry().withField(StandardField.KEYWORDS, "A > D, E");
        BibEntry entryThree = new BibEntry().withField(StandardField.KEYWORDS, "A > B > B2");
        databaseContext.getDatabase().insertEntries(entryOne, entryTwo, entryThree);

        AutomaticKeywordGroup group = new AutomaticKeywordGroup("Keywords", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, ',', '>');
        GroupNodeViewModel groupViewModel = getViewModelForGroup(group);

        WordKeywordGroup expectedGroupA = new WordKeywordGroup("A", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A", true, ',', true);
        WordKeywordGroup expectedGroupB = new WordKeywordGroup("B", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B", true, ',', true);
        WordKeywordGroup expectedGroupB1 = new WordKeywordGroup("B1", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B > B1", true, ',', true);
        WordKeywordGroup expectedGroupB2 = new WordKeywordGroup("B2", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B > B2", true, ',', true);
        WordKeywordGroup expectedGroupC = new WordKeywordGroup("C", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > C", true, ',', true);
        WordKeywordGroup expectedGroupD = new WordKeywordGroup("D", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > D", true, ',', true);
        WordKeywordGroup expectedGroupE = new WordKeywordGroup("E", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "E", true, ',', true);
        GroupNodeViewModel expectedA = getViewModelForGroup(expectedGroupA);
        GroupTreeNode expectedB = expectedA.addSubgroup(expectedGroupB);
        expectedB.addSubgroup(expectedGroupB1);
        expectedB.addSubgroup(expectedGroupB2);
        expectedA.addSubgroup(expectedGroupC);
        expectedA.addSubgroup(expectedGroupD);
        GroupNodeViewModel expectedE = getViewModelForGroup(expectedGroupE);
        ObservableList<GroupNodeViewModel> expected = FXCollections.observableArrayList(expectedA, expectedE);

        assertEquals(expected, groupViewModel.getChildren());
    }

    @Test
    void draggedOnTopOfGroupAddsBeforeIt() {
        GroupNodeViewModel rootViewModel = getViewModelForGroup(new WordKeywordGroup("root", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A", true, ',', true));
        WordKeywordGroup groupA = new WordKeywordGroup("A", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A", true, ',', true);
        WordKeywordGroup groupB = new WordKeywordGroup("B", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B", true, ',', true);
        WordKeywordGroup groupC = new WordKeywordGroup("C", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B > B1", true, ',', true);
        GroupNodeViewModel groupAViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupA));
        GroupNodeViewModel groupBViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupB));
        GroupNodeViewModel groupCViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupC));

        groupCViewModel.draggedOn(groupBViewModel, DroppingMouseLocation.TOP);

        assertEquals(Arrays.asList(groupAViewModel, groupCViewModel, groupBViewModel), rootViewModel.getChildren());
    }

    @Test
    void draggedOnBottomOfGroupAddsAfterIt() {
        GroupNodeViewModel rootViewModel = getViewModelForGroup(new WordKeywordGroup("root", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A", true, ',', true));
        WordKeywordGroup groupA = new WordKeywordGroup("A", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A", true, ',', true);
        WordKeywordGroup groupB = new WordKeywordGroup("B", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B", true, ',', true);
        WordKeywordGroup groupC = new WordKeywordGroup("C", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B > B1", true, ',', true);
        GroupNodeViewModel groupAViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupA));
        GroupNodeViewModel groupBViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupB));
        GroupNodeViewModel groupCViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupC));

        groupCViewModel.draggedOn(groupAViewModel, DroppingMouseLocation.BOTTOM);

        assertEquals(Arrays.asList(groupAViewModel, groupCViewModel, groupBViewModel), rootViewModel.getChildren());
    }

    @Test
    void draggedOnBottomOfGroupAddsAfterItWhenSourceGroupWasBefore() {
        GroupNodeViewModel rootViewModel = getViewModelForGroup(new WordKeywordGroup("root", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A", true, ',', true));
        WordKeywordGroup groupA = new WordKeywordGroup("A", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A", true, ',', true);
        WordKeywordGroup groupB = new WordKeywordGroup("B", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B", true, ',', true);
        WordKeywordGroup groupC = new WordKeywordGroup("C", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B > B1", true, ',', true);
        GroupNodeViewModel groupAViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupA));
        GroupNodeViewModel groupBViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupB));
        GroupNodeViewModel groupCViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupC));

        groupAViewModel.draggedOn(groupBViewModel, DroppingMouseLocation.BOTTOM);

        assertEquals(Arrays.asList(groupBViewModel, groupAViewModel, groupCViewModel), rootViewModel.getChildren());
    }

    @Test
    void draggedOnTopOfGroupAddsBeforeItWhenSourceGroupWasBefore() {
        GroupNodeViewModel rootViewModel = getViewModelForGroup(new WordKeywordGroup("root", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A", true, ',', true));
        WordKeywordGroup groupA = new WordKeywordGroup("A", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A", true, ',', true);
        WordKeywordGroup groupB = new WordKeywordGroup("B", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B", true, ',', true);
        WordKeywordGroup groupC = new WordKeywordGroup("C", GroupHierarchyType.INCLUDING, StandardField.KEYWORDS, "A > B > B1", true, ',', true);
        GroupNodeViewModel groupAViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupA));
        GroupNodeViewModel groupBViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupB));
        GroupNodeViewModel groupCViewModel = getViewModelForGroup(rootViewModel.addSubgroup(groupC));

        groupAViewModel.draggedOn(groupCViewModel, DroppingMouseLocation.TOP);

        assertEquals(Arrays.asList(groupBViewModel, groupAViewModel, groupCViewModel), rootViewModel.getChildren());
    }

    @Test
    void entriesAreAddedCorrectly() {
        String groupName = "group";
        ExplicitGroup group = new ExplicitGroup(groupName, GroupHierarchyType.INDEPENDENT, ',');
        BibEntry entry = new BibEntry();
        databaseContext.getDatabase().insertEntry(entry);

        GroupNodeViewModel model = new GroupNodeViewModel(databaseContext, stateManager, taskExecutor, group, new CustomLocalDragboard(), preferences);
        model.addEntriesToGroup(databaseContext.getEntries());

        assertEquals(databaseContext.getEntries(), model.getGroupNode().getEntriesInGroup(databaseContext.getEntries()));
        assertEquals(groupName, entry.getField(StandardField.GROUPS).get());
    }

    @Test
    void addingSelectedEntriesToGroupMarksThemAsMatched() {
        BibEntry entry = new BibEntry();
        databaseContext.getDatabase().insertEntry(entry);
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList(entry));
        GroupNodeViewModel model = getViewModelForGroup(new ExplicitGroup("group", GroupHierarchyType.INDEPENDENT, ','));
        assertFalse(model.allSelectedEntriesMatchedProperty().get());

        JavaFxExtension.invokeAndWait(() -> model.addEntriesToGroup(List.of(entry)));
        JavaFxExtension.awaitEvents();

        assertTrue(model.anySelectedEntriesMatchedProperty().get());
        assertTrue(model.allSelectedEntriesMatchedProperty().get());
    }

    @Test
    void editingGroupsFieldOfSelectedEntryUpdatesMatchStatus() {
        BibEntry entry = new BibEntry();
        databaseContext.getDatabase().insertEntry(entry);
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList(entry));
        GroupNodeViewModel model = getViewModelForGroup(new ExplicitGroup("group", GroupHierarchyType.INDEPENDENT, ','));
        assertFalse(model.anySelectedEntriesMatchedProperty().get());

        JavaFxExtension.invokeAndWait(() -> entry.setField(StandardField.GROUPS, "group"));
        JavaFxExtension.awaitEvents();

        assertTrue(model.anySelectedEntriesMatchedProperty().get());
        assertTrue(model.allSelectedEntriesMatchedProperty().get());
    }

    @Test
    void editingManySelectedEntriesAtOnceReevaluatesMatchStatusOnce() {
        List<BibEntry> entries = IntStream.range(0, 20).mapToObj(_ -> new BibEntry()).toList();
        databaseContext.getDatabase().insertEntries(entries);
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList(entries));
        GroupNodeViewModel model = getViewModelForGroup(new ExplicitGroup("group", GroupHierarchyType.INDEPENDENT, ','));
        AtomicInteger evaluations = countEvaluations(model.allSelectedEntriesMatchedProperty());

        JavaFxExtension.invokeAndWait(() -> entries.forEach(entry -> entry.setField(StandardField.GROUPS, "group")));
        JavaFxExtension.awaitEvents();

        assertEquals(1, evaluations.get());
        assertTrue(model.allSelectedEntriesMatchedProperty().get());
    }

    @Test
    void editingUnselectedEntryDoesNotReevaluateMatchStatus() {
        BibEntry selectedEntry = new BibEntry();
        BibEntry unselectedEntry = new BibEntry();
        databaseContext.getDatabase().insertEntries(selectedEntry, unselectedEntry);
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList(selectedEntry));
        GroupNodeViewModel model = getViewModelForGroup(new ExplicitGroup("group", GroupHierarchyType.INDEPENDENT, ','));
        AtomicInteger evaluations = countEvaluations(model.allSelectedEntriesMatchedProperty());

        JavaFxExtension.invokeAndWait(() -> unselectedEntry.setField(StandardField.GROUPS, "group"));
        JavaFxExtension.awaitEvents();

        assertEquals(0, evaluations.get());
    }

    @Test
    void checkingWhetherAnEditAffectsTheSelectionIsSharedByChildGroups() {
        BibEntry selectedEntry = new BibEntry();
        BibEntry unselectedEntry = new BibEntry();
        databaseContext.getDatabase().insertEntries(selectedEntry, unselectedEntry);
        ObservableList<BibEntry> selection = spy(FXCollections.observableArrayList(selectedEntry));
        when(stateManager.getSelectedEntries()).thenReturn(selection);
        GroupTreeNode root = new GroupTreeNode(new AllEntriesGroup("All entries"));
        root.addSubgroup(new ExplicitGroup("first", GroupHierarchyType.INDEPENDENT, ','));
        root.addSubgroup(new ExplicitGroup("second", GroupHierarchyType.INDEPENDENT, ','));
        GroupNodeViewModel rootViewModel = getViewModelForGroup(root);

        JavaFxExtension.invokeAndWait(() -> {
            rootViewModel.getChildren().forEach(child -> child.allSelectedEntriesMatchedProperty().get());
            unselectedEntry.setField(StandardField.GROUPS, "first");
        });
        JavaFxExtension.awaitEvents();

        // Two initial evaluations plus the single check shared by the tree.
        verify(selection, times(3)).stream();

        JavaFxExtension.invokeAndWait(() -> selectedEntry.setField(StandardField.GROUPS, "first, second"));
        JavaFxExtension.awaitEvents();

        assertEquals(List.of(true, true), rootViewModel.getChildren().stream()
                                                       .map(child -> child.allSelectedEntriesMatchedProperty().get())
                                                       .toList());
        rootViewModel.dispose();
    }

    @Test
    void searchGroupHighlightUpdatesWhenItsIndexChanges() {
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Bob");
        databaseContext.getDatabase().insertEntry(entry);
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList(entry));
        SearchGroup group = new SearchGroup("Search", GroupHierarchyType.INDEPENDENT, "author=Alice", EnumSet.noneOf(SearchFlags.class));
        GroupNodeViewModel model = getViewModelForGroup(group);
        assertFalse(model.allSelectedEntriesMatchedProperty().get());

        JavaFxExtension.invokeAndWait(() -> entry.setField(StandardField.AUTHOR, "Alice"));
        JavaFxExtension.awaitEvents();
        assertFalse(model.allSelectedEntriesMatchedProperty().get());

        JavaFxExtension.invokeAndWait(() -> databaseContext.getDatabase().postEvent(new IndexAddedOrUpdatedEvent(List.of(entry))));
        JavaFxExtension.awaitEvents();
        assertTrue(model.allSelectedEntriesMatchedProperty().get());
        model.dispose();
    }

    /// Counts how often the binding is evaluated after an invalidation, as the hit count cell of the group panel does
    private static AtomicInteger countEvaluations(BooleanBinding binding) {
        AtomicInteger evaluations = new AtomicInteger();
        binding.get();
        binding.addListener((InvalidationListener) _ -> {
            evaluations.incrementAndGet();
            binding.get();
        });
        return evaluations;
    }

    @Test
    void groupContainingOnlySomeSelectedEntriesIsMatchedByAnyButNotAll() {
        BibEntry entryInGroup = new BibEntry().withField(StandardField.GROUPS, "group");
        BibEntry entryOutsideGroup = new BibEntry();
        databaseContext.getDatabase().insertEntries(entryInGroup, entryOutsideGroup);
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList(entryInGroup, entryOutsideGroup));

        GroupNodeViewModel model = getViewModelForGroup(new ExplicitGroup("group", GroupHierarchyType.INDEPENDENT, ','));

        assertTrue(model.anySelectedEntriesMatchedProperty().get());
        assertFalse(model.allSelectedEntriesMatchedProperty().get());
    }

    @Test
    void getIconPrefersJabRefSvgIcon() {
        ExplicitGroup group = new ExplicitGroup("group", GroupHierarchyType.INDEPENDENT, ',');
        group.setIconName("bibtex_library");

        GroupNodeViewModel model = getViewModelForGroup(group);
        Node graphicNode = model.getIcon().getGraphicNode();

        assertEquals("BIBTEX_LIBRARY", model.getIcon().name());
        assertEquals(JabRefSvgIcon.class, graphicNode.getClass());
    }

    @Test
    void getIconResolvesPersistedLowerCaseJabRefIconName() {
        ExplicitGroup group = new ExplicitGroup("group", GroupHierarchyType.INDEPENDENT, ',');
        group.setIconName("close");

        GroupNodeViewModel model = getViewModelForGroup(group);

        assertEquals("CLOSE_CIRCLE", model.getIcon().name());
    }

    @Test
    void getIconResolvesLegacyPersistedIkonliName() {
        ExplicitGroup group = new ExplicitGroup("group", GroupHierarchyType.INDEPENDENT, ',');
        group.setIconName("close_circle");

        GroupNodeViewModel model = getViewModelForGroup(group);

        assertEquals("CLOSE_CIRCLE", model.getIcon().name());
    }

    @Test
    void getIconResolvesPersistedProviderIkonliName() {
        ExplicitGroup group = new ExplicitGroup("group", GroupHierarchyType.INDEPENDENT, ',');
        group.setIconName("TRENDING_UP");

        GroupNodeViewModel model = getViewModelForGroup(group);

        assertEquals("TRENDING_UP", model.getIcon().name());
    }

    @Test
    void getIconResolvesPersistedProviderIkonliDescription() {
        ExplicitGroup group = new ExplicitGroup("group", GroupHierarchyType.INDEPENDENT, ',');
        group.setIconName("mdi2m-math-integral-box");

        GroupNodeViewModel model = getViewModelForGroup(group);

        assertEquals("MATH_INTEGRAL_BOX", model.getIcon().name());
    }

    private GroupNodeViewModel getViewModelForGroup(AbstractGroup group) {
        return new GroupNodeViewModel(databaseContext, stateManager, taskExecutor, group, new CustomLocalDragboard(), preferences);
    }

    private GroupNodeViewModel getViewModelForGroup(GroupTreeNode group) {
        return new GroupNodeViewModel(databaseContext, stateManager, taskExecutor, group, new CustomLocalDragboard(), preferences);
    }

    @Test
    void hitsIncludingAutomaticGroupSumsVmChildren() {
        // Two entries that will produce VM-only subgroups under the automatic group
        databaseContext.getDatabase().insertEntry(new BibEntry().withField(StandardField.KEYWORDS, "A > B"));
        databaseContext.getDatabase().insertEntry(new BibEntry().withField(StandardField.KEYWORDS, "A > C"));

        // Automatic group: its subgroups exist only in the ViewModel
        AutomaticKeywordGroup autoRoot = new AutomaticKeywordGroup(
                "Keywords",
                GroupHierarchyType.INCLUDING,   // UNION behavior expected
                StandardField.KEYWORDS,
                ',',
                '>'
        );

        GroupNodeViewModel vm = getViewModelForGroup(autoRoot);
        vm.ensureMatchedEntriesLoaded();

        // INCLUDING: automatic root sums direct matches and those of its children -> expect 2.
        assertEquals(2, vm.getHits().getValue().intValue());
    }

    @Test
    void hierarchicalCountEvaluatesEachGroupOncePerEntry() {
        BibEntry entry = new BibEntry();
        databaseContext.getDatabase().insertEntry(entry);
        AbstractGroup parentGroup = mock(AbstractGroup.class);
        when(parentGroup.getName()).thenReturn("Parent");
        when(parentGroup.getHierarchicalContext()).thenReturn(GroupHierarchyType.INCLUDING);
        AbstractGroup childGroup = mock(AbstractGroup.class);
        when(childGroup.getName()).thenReturn("Child");
        when(childGroup.getHierarchicalContext()).thenReturn(GroupHierarchyType.INDEPENDENT);

        GroupTreeNode root = new GroupTreeNode(parentGroup);
        root.addChild(new GroupTreeNode(childGroup));
        GroupNodeViewModel vm = getViewModelForGroup(root);

        vm.ensureMatchedEntriesLoaded();

        verify(parentGroup, times(1)).contains(entry);
        verify(childGroup, times(1)).contains(entry);
    }

    @Test
    void hitsIndependentAutomaticGroupIgnoresVmChildren() {
        databaseContext.getDatabase().insertEntry(new BibEntry().withField(StandardField.KEYWORDS, "A > B"));
        databaseContext.getDatabase().insertEntry(new BibEntry().withField(StandardField.KEYWORDS, "A > C"));

        AutomaticKeywordGroup autoRoot = new AutomaticKeywordGroup(
                "Keywords",
                GroupHierarchyType.INDEPENDENT, // no hierarchical aggregation
                StandardField.KEYWORDS,
                ',',
                '>'
        );

        GroupNodeViewModel vm = getViewModelForGroup(autoRoot);
        vm.ensureMatchedEntriesLoaded();

        // INDEPENDENT: automatic root has no direct matches -> expect 0.
        assertEquals(0, vm.getHits().getValue().intValue());
    }

    @Test
    void hitsAreRecomputedWhenGroupCountIsReenabledAfterSkippedRefresh() {
        databaseContext.getDatabase().insertEntry(new BibEntry().withField(StandardField.TITLE, "search"));
        GroupNodeViewModel vm = getViewModelForGroup(
                new WordKeywordGroup("Test group", GroupHierarchyType.INDEPENDENT, StandardField.TITLE, "search", true, ',', false));
        vm.ensureMatchedEntriesLoaded();
        assertEquals(1, vm.getHits().getValue().intValue());

        // A refresh arriving while counts are disabled is skipped, but must invalidate the cache
        preferences.getGroupsPreferences().setDisplayGroupCount(false);
        vm.updateMatchedEntries();
        assertEquals(0, vm.getHits().getValue().intValue());

        // Re-enabling counts (what GroupTreeView's number cell does) recomputes instead of showing the stale cache
        preferences.getGroupsPreferences().setDisplayGroupCount(true);
        vm.ensureMatchedEntriesLoaded();
        assertEquals(1, vm.getHits().getValue().intValue());
    }

    @Test
    void allEntriesCountUsesDatabaseEntryCountWithoutSchedulingFullLibraryMatching() {
        TaskExecutor recordingTaskExecutor = mock(TaskExecutor.class);
        GroupNodeViewModel allEntriesViewModel = new GroupNodeViewModel(
                databaseContext,
                stateManager,
                recordingTaskExecutor,
                new AllEntriesGroup("All entries"),
                new CustomLocalDragboard(),
                preferences);

        databaseContext.getDatabase().insertEntries(List.of(new BibEntry(), new BibEntry()));
        allEntriesViewModel.ensureMatchedEntriesLoaded();

        assertEquals(2, allEntriesViewModel.getHits().getValue().intValue());
        verify(recordingTaskExecutor, never()).schedule(any(BackgroundTask.class), anyLong(), any(TimeUnit.class));

        databaseContext.getDatabase().insertEntry(new BibEntry());

        assertEquals(3, allEntriesViewModel.getHits().getValue().intValue());
    }

    @Test
    void hitsAreUpdatedWhenMatchingEntryIsRemoved() {
        BibEntry firstEntry = new BibEntry().withField(StandardField.TITLE, "search");
        BibEntry secondEntry = new BibEntry().withField(StandardField.TITLE, "search");
        databaseContext.getDatabase().insertEntries(firstEntry, secondEntry);

        GroupNodeViewModel vm = getViewModelForGroup(
                new WordKeywordGroup("Test group", GroupHierarchyType.INDEPENDENT, StandardField.TITLE, "search", true, ',', false));
        vm.ensureMatchedEntriesLoaded();
        assertEquals(2, vm.getHits().getValue().intValue());

        databaseContext.getDatabase().removeEntry(firstEntry);

        assertEquals(1, vm.getHits().getValue().intValue());
    }

    @Test
    void hitsAreUpdatedWhenManyMatchingEntriesAreRemoved() {
        List<BibEntry> entriesToRemove = IntStream.range(0, 11)
                                                  .mapToObj(_ -> new BibEntry().withField(StandardField.TITLE, "search"))
                                                  .toList();
        BibEntry remainingEntry = new BibEntry().withField(StandardField.TITLE, "search");
        databaseContext.getDatabase().insertEntries(entriesToRemove);
        databaseContext.getDatabase().insertEntry(remainingEntry);

        viewModel.ensureMatchedEntriesLoaded();
        assertEquals(12, viewModel.getHits().getValue().intValue());

        databaseContext.getDatabase().removeEntries(entriesToRemove);

        assertEquals(1, viewModel.getHits().getValue().intValue());
    }

    @Test
    void clearingManyEntriesSchedulesGroupRefresh() {
        TaskExecutor recordingTaskExecutor = mock(TaskExecutor.class);
        new GroupNodeViewModel(
                databaseContext,
                stateManager,
                recordingTaskExecutor,
                new WordKeywordGroup("Test group", GroupHierarchyType.INDEPENDENT, StandardField.TITLE, "search", true, ',', false),
                new CustomLocalDragboard(),
                preferences);
        List<BibEntry> entriesToRemove = IntStream.range(0, 11)
                                                  .mapToObj(_ -> new BibEntry().withField(StandardField.TITLE, "search"))
                                                  .toList();
        // Each part is too small to schedule a refresh itself
        databaseContext.getDatabase().insertEntries(entriesToRemove.subList(0, 5));
        databaseContext.getDatabase().insertEntries(entriesToRemove.subList(5, 11));
        verify(recordingTaskExecutor, never()).schedule(any(BackgroundTask.class), eq(0L), eq(TimeUnit.MILLISECONDS));

        databaseContext.getDatabase().removeEntries(entriesToRemove);

        verify(recordingTaskExecutor).schedule(any(BackgroundTask.class), eq(0L), eq(TimeUnit.MILLISECONDS));
    }

    @Test
    void addingManyEntriesSchedulesGroupRefresh() {
        TaskExecutor recordingTaskExecutor = mock(TaskExecutor.class);
        new GroupNodeViewModel(
                databaseContext,
                stateManager,
                recordingTaskExecutor,
                new WordKeywordGroup("Test group", GroupHierarchyType.INDEPENDENT, StandardField.TITLE, "search", true, ',', false),
                new CustomLocalDragboard(),
                preferences);

        databaseContext.getDatabase().insertEntries(IntStream.range(0, 11)
                                                             .mapToObj(_ -> new BibEntry().withField(StandardField.TITLE, "search"))
                                                             .toList());

        verify(recordingTaskExecutor).schedule(any(BackgroundTask.class), eq(0L), eq(TimeUnit.MILLISECONDS));
    }

    @Test
    void refreshingMatchedEntriesHandlesReentrantDatabaseChange() {
        BibEntry firstEntry = new BibEntry().withField(StandardField.TITLE, "search");
        BibEntry secondEntry = new BibEntry().withField(StandardField.TITLE, "search");
        databaseContext.getDatabase().insertEntries(firstEntry, secondEntry);

        GroupNodeViewModel vm = getViewModelForGroup(
                new WordKeywordGroup("Test group", GroupHierarchyType.INDEPENDENT, StandardField.TITLE, "search", true, ',', false));
        vm.ensureMatchedEntriesLoaded();
        IntegerBinding hits = vm.getHits();
        assertEquals(2, hits.getValue().intValue());

        hits.addListener(_ -> databaseContext.getDatabase().removeEntry(secondEntry));

        vm.updateMatchedEntries();

        assertEquals(2, hits.getValue().intValue());
    }

    @Test
    void parentIncludingGroupMatchesAutomaticChildSubgroups() {
        databaseContext.getDatabase().insertEntry(new BibEntry().withField(StandardField.KEYWORDS, "A > B"));
        databaseContext.getDatabase().insertEntry(new BibEntry().withField(StandardField.KEYWORDS, "A > C"));

        ExplicitGroup parentGroup = new ExplicitGroup("Parent", GroupHierarchyType.INCLUDING, ',');
        GroupTreeNode parentNode = new GroupTreeNode(parentGroup);
        AutomaticKeywordGroup autoGroup = new AutomaticKeywordGroup(
                "Keywords",
                GroupHierarchyType.INCLUDING,
                StandardField.KEYWORDS,
                ',',
                '>'
        );
        parentNode.addChild(new GroupTreeNode(autoGroup));

        GroupNodeViewModel parentVm = getViewModelForGroup(parentNode);
        parentVm.ensureMatchedEntriesLoaded();

        assertEquals(2, parentVm.getHits().getValue().intValue());
    }

    @Test
    void findGroupNodeViewModelReturnsExactInstanceByIdentityWithDuplicateGroups() {
        ExplicitGroup parentGroup = new ExplicitGroup("Parent", GroupHierarchyType.INDEPENDENT, ',');
        GroupTreeNode parentNode = new GroupTreeNode(parentGroup);

        WordKeywordGroup duplicateGroup1 = new WordKeywordGroup("Duplicate", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, "tag", true, ',', false);
        WordKeywordGroup duplicateGroup2 = new WordKeywordGroup("Duplicate", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, "tag", true, ',', false);

        GroupTreeNode childNode1 = parentNode.addSubgroup(duplicateGroup1);
        GroupTreeNode childNode2 = parentNode.addSubgroup(duplicateGroup2);

        GroupNodeViewModel parentVm = getViewModelForGroup(parentNode);

        GroupNodeViewModel foundVm1 = parentVm.findGroupNodeViewModel(childNode1).orElseThrow();
        GroupNodeViewModel foundVm2 = parentVm.findGroupNodeViewModel(childNode2).orElseThrow();

        assertEquals(childNode1, foundVm1.getGroupNode());
        assertEquals(childNode2, foundVm2.getGroupNode());
        assertSame(childNode1, foundVm1.getGroupNode());
        assertSame(childNode2, foundVm2.getGroupNode());
    }

    // [utest->req~groups.search-moves.preserve-membership~1]
    @Test
    void movingSearchGroupReusesMembershipAndPendingUpdates() {
        taskExecutor = spy(new CurrentThreadTaskExecutor());
        SearchContext searchContext = spy(stateManager.getSearchContext(databaseContext));
        when(stateManager.getSearchContext(any())).thenReturn(searchContext);
        BibEntry matching = new BibEntry().withField(StandardField.AUTHOR, "Alice");
        BibEntry edited = new BibEntry().withField(StandardField.AUTHOR, "Bob");
        databaseContext.getDatabase().insertEntries(matching, edited);

        GroupTreeNode root = new GroupTreeNode(new AllEntriesGroup("All entries"));
        GroupTreeNode source = root.addSubgroup(new ExplicitGroup("Source", GroupHierarchyType.INCLUDING, ','));
        GroupTreeNode destination = root.addSubgroup(new ExplicitGroup("Destination", GroupHierarchyType.INCLUDING, ','));
        SearchGroup searchGroup = new SearchGroup("Search", GroupHierarchyType.INDEPENDENT, "author=Alice", EnumSet.noneOf(SearchFlags.class));
        GroupTreeNode searchNode = source.addSubgroup(searchGroup);
        getViewModelForGroup(root).dispose();
        GroupNodeViewModel rootView = getViewModelForGroup(root);
        GroupNodeViewModel sourceView = rootView.findGroupNodeViewModel(source).orElseThrow();
        GroupNodeViewModel destinationView = rootView.findGroupNodeViewModel(destination).orElseThrow();
        GroupNodeViewModel draggedView = rootView.getChildByPath(searchNode.getPath()).orElseThrow();
        JavaFxExtension.awaitEvents();

        AtomicReference<BackgroundTask<?>> queuedUpdate = new AtomicReference<>();
        CompletableFuture<Void> pendingUpdate = new CompletableFuture<>();
        doAnswer(invocation -> {
            queuedUpdate.set(invocation.getArgument(0));
            return pendingUpdate;
        }).doCallRealMethod().when(taskExecutor).execute(any(BackgroundTask.class));

        JavaFxExtension.invokeAndWait(() -> {
            edited.setField(StandardField.AUTHOR, "Alice");
            databaseContext.getDatabase().postEvent(new IndexAddedOrUpdatedEvent(List.of(edited)));
            draggedView.moveTo(destinationView);
            assertSame(draggedView, destinationView.getChildren().getFirst());
            assertEquals(List.of(), sourceView.getChildren());
            assertTrue(searchGroup.contains(matching));
            assertFalse(pendingUpdate.isCancelled());
            new CurrentThreadTaskExecutor().execute(queuedUpdate.get());
            assertTrue(searchGroup.contains(edited));
            rootView.dispose();
        });
        verify(searchContext, times(2)).search(any());
    }

    // [utest->req~groups.search-refresh.background~1]
    @Test
    void backgroundSearchPreservesNewerEntryUpdates() throws Exception {
        taskExecutor = spy(new CurrentThreadTaskExecutor());
        SearchContext searchContext = spy(stateManager.getSearchContext(databaseContext));
        when(stateManager.getSearchContext(any())).thenReturn(searchContext);
        doAnswer(invocation -> {
            assertFalse(Platform.isFxApplicationThread());
            return invocation.callRealMethod();
        }).when(searchContext).search(any());

        AtomicReference<BackgroundTask<?>> queuedSearch = new AtomicReference<>();
        doAnswer(invocation -> {
            queuedSearch.set(invocation.getArgument(0));
            return new CompletableFuture<>();
        }).doCallRealMethod().when(taskExecutor).schedule(any(BackgroundTask.class), anyLong(), eq(TimeUnit.MILLISECONDS));

        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Alice");
        databaseContext.getDatabase().insertEntry(entry);
        SearchGroup searchGroup = new SearchGroup("Search", GroupHierarchyType.INDEPENDENT, "author=Alice", EnumSet.noneOf(SearchFlags.class));
        AtomicReference<GroupNodeViewModel> model = new AtomicReference<>();
        JavaFxExtension.invokeAndWait(() -> model.set(getViewModelForGroup(searchGroup)));
        verify(searchContext, never()).search(any());

        finishSearchAfterEntryUpdate(queuedSearch.get(), entry);
        JavaFxExtension.awaitEvents();
        assertFalse(searchGroup.contains(entry));
        verify(searchContext, times(1)).search(any());
        JavaFxExtension.invokeAndWait(model.get()::dispose);
    }

    private <T> void finishSearchAfterEntryUpdate(BackgroundTask<T> search, BibEntry entry) throws Exception {
        T results = search.call();
        JavaFxExtension.invokeAndWait(() -> {
            entry.setField(StandardField.AUTHOR, "Bob");
            databaseContext.getDatabase().postEvent(new IndexAddedOrUpdatedEvent(List.of(entry)));
            search.getOnSuccess().accept(results);
        });
    }

    // [utest->req~groups.union-count.hierarchy~1]
    @Test
    void unionCountsRefiningChildMatchesUsingTheSameRulesAsTheTable() {
        JavaFxExtension.invokeAndWait(() -> {
            BibEntry childOnly = new BibEntry().withField(StandardField.KEYWORDS, "beta");
            BibEntry edited = new BibEntry().withField(StandardField.KEYWORDS, "other");
            databaseContext.getDatabase().insertEntries(childOnly, edited);

            GroupTreeNode root = new GroupTreeNode(new AllEntriesGroup("All entries"));
            GroupTreeNode union = root.addSubgroup(new WordKeywordGroup("Alpha", GroupHierarchyType.INCLUDING,
                    StandardField.KEYWORDS, "alpha", true, ',', false));
            union.addSubgroup(new WordKeywordGroup("Beta", GroupHierarchyType.REFINING,
                    StandardField.KEYWORDS, "beta", true, ',', false));

            GroupNodeViewModel rootView = getViewModelForGroup(root);
            GroupNodeViewModel unionView = rootView.getChildren().getFirst();
            GroupNodeViewModel refiningView = unionView.getChildren().getFirst();
            unionView.ensureMatchedEntriesLoaded();
            refiningView.ensureMatchedEntriesLoaded();

            assertTrue(union.getSearchMatcher().isMatch(childOnly));
            assertEquals(1, unionView.getHits().get());
            assertEquals(0, refiningView.getHits().get());

            edited.setField(StandardField.KEYWORDS, "beta");
            assertEquals(2, unionView.getHits().get());
            assertEquals(0, refiningView.getHits().get());
            rootView.dispose();
        });
    }

    // [utest->req~groups.union-count.search-updates~1]
    @Test
    void searchChildEntryEditsUpdateAllIncludingAncestors() {
        JavaFxExtension.invokeAndWait(() -> {
            BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Bob");
            databaseContext.getDatabase().insertEntry(entry);

            GroupTreeNode root = new GroupTreeNode(new AllEntriesGroup("All entries"));
            GroupTreeNode outerUnion = root.addSubgroup(new ExplicitGroup("Outer", GroupHierarchyType.INCLUDING, ','));
            GroupTreeNode innerUnion = outerUnion.addSubgroup(new ExplicitGroup("Inner", GroupHierarchyType.INCLUDING, ','));
            innerUnion.addSubgroup(new SearchGroup("Alice", GroupHierarchyType.INDEPENDENT, "author=Alice", EnumSet.noneOf(SearchFlags.class)));
            outerUnion.addSubgroup(new WordKeywordGroup("Keep", GroupHierarchyType.INDEPENDENT,
                    StandardField.KEYWORDS, "keep", true, ',', false));

            GroupNodeViewModel rootView = getViewModelForGroup(root);
            GroupNodeViewModel outerView = rootView.getChildren().getFirst();
            GroupNodeViewModel innerView = outerView.getChildren().getFirst();
            GroupNodeViewModel searchView = innerView.getChildren().getFirst();
            List<GroupNodeViewModel> affectedGroups = List.of(outerView, innerView, searchView);
            affectedGroups.forEach(GroupNodeViewModel::ensureMatchedEntriesLoaded);
            List<IntegerBinding> counts = affectedGroups.stream().map(GroupNodeViewModel::getHits).toList();
            assertEquals(List.of(0, 0, 0), counts.stream().map(IntegerBinding::get).toList());

            entry.setField(StandardField.AUTHOR, "Alice");
            databaseContext.getDatabase().postEvent(new IndexAddedOrUpdatedEvent(List.of(entry)));
            assertEquals(List.of(1, 1, 1), counts.stream().map(IntegerBinding::get).toList());

            entry.setField(StandardField.KEYWORDS, "keep");
            entry.setField(StandardField.AUTHOR, "Bob");
            databaseContext.getDatabase().postEvent(new IndexAddedOrUpdatedEvent(List.of(entry)));
            assertEquals(List.of(1, 0, 0), counts.stream().map(IntegerBinding::get).toList());
            rootView.dispose();
        });
    }

    @Test
    void disposingCancelsSearchIndexTasksAndPreventsUpdates() {
        SearchGroup searchGroup = new SearchGroup("Search", GroupHierarchyType.INDEPENDENT, "author=Alice", EnumSet.noneOf(SearchFlags.class));
        GroupNodeViewModel searchVm = getViewModelForGroup(searchGroup);

        searchVm.dispose();

        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Alice");
        databaseContext.getDatabase().postEvent(new IndexAddedOrUpdatedEvent(List.of(entry)));

        assertEquals(0, searchVm.getHits().getValue().intValue());
    }

    @Test
    void parentHitCountUpdatesWhenSubgroupMoves() {
        databaseContext.getDatabase().insertEntry(
                new BibEntry().withField(StandardField.KEYWORDS, "read"));
        databaseContext.getDatabase().insertEntry(
                new BibEntry().withField(StandardField.KEYWORDS, "skimmed"));

        GroupTreeNode rootNode = new GroupTreeNode(
                new AllEntriesGroup("All entries"));

        GroupTreeNode parentNode = rootNode.addSubgroup(
                new ExplicitGroup("Parent", GroupHierarchyType.INCLUDING, ','));

        GroupTreeNode readNode = parentNode.addSubgroup(
                new WordKeywordGroup("Read", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "read", true, ',', false));

        parentNode.addSubgroup(
                new WordKeywordGroup("Skimmed", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "skimmed", true, ',', false));

        GroupNodeViewModel rootVm = getViewModelForGroup(rootNode);

        GroupNodeViewModel parentVm =
                rootVm.findGroupNodeViewModel(parentNode).orElseThrow();

        parentVm.ensureMatchedEntriesLoaded();

        assertEquals(2, parentVm.getHits().getValue().intValue());

        GroupNodeViewModel readVm =
                rootVm.findGroupNodeViewModel(readNode).orElseThrow();

        readVm.moveTo(rootVm);

        assertEquals(1, parentVm.getHits().getValue().intValue());

        readVm = rootVm.findGroupNodeViewModel(readNode).orElseThrow();
        readVm.moveTo(parentVm);

        assertEquals(2, parentVm.getHits().getValue().intValue());
    }

    @Test
    void ancestorHitCountUpdatesWhenNestedSubgroupMoves() {
        databaseContext.getDatabase().insertEntry(
                new BibEntry().withField(StandardField.KEYWORDS, "read"));

        GroupTreeNode rootNode = new GroupTreeNode(
                new AllEntriesGroup("All entries"));

        GroupTreeNode ancestorNode = rootNode.addSubgroup(
                new ExplicitGroup("Research", GroupHierarchyType.INCLUDING, ','));

        GroupTreeNode parentNode = ancestorNode.addSubgroup(
                new ExplicitGroup("Reading Status", GroupHierarchyType.INCLUDING, ','));

        GroupTreeNode readNode = rootNode.addSubgroup(
                new WordKeywordGroup("Read", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "read", true, ',', false));

        GroupNodeViewModel rootVm = getViewModelForGroup(rootNode);
        GroupNodeViewModel ancestorVm = rootVm.findGroupNodeViewModel(ancestorNode).orElseThrow();
        GroupNodeViewModel parentVm = rootVm.findGroupNodeViewModel(parentNode).orElseThrow();

        ancestorVm.ensureMatchedEntriesLoaded();
        parentVm.ensureMatchedEntriesLoaded();

        assertEquals(0, ancestorVm.getHits().getValue().intValue());
        assertEquals(0, parentVm.getHits().getValue().intValue());

        GroupNodeViewModel readVm = rootVm.findGroupNodeViewModel(readNode).orElseThrow();
        readVm.moveTo(parentVm);

        assertEquals(1, parentVm.getHits().getValue().intValue());
        assertEquals(1, ancestorVm.getHits().getValue().intValue());

        readVm = rootVm.findGroupNodeViewModel(readNode).orElseThrow();
        readVm.moveTo(rootVm);

        assertEquals(0, parentVm.getHits().getValue().intValue());
        assertEquals(0, ancestorVm.getHits().getValue().intValue());
    }

    @Test
    void intersectionHitCountUpdatesWhenSubgroupMoves() {
        databaseContext.getDatabase().insertEntry(
                new BibEntry().withField(StandardField.KEYWORDS, "alpha, beta"));
        databaseContext.getDatabase().insertEntry(
                new BibEntry().withField(StandardField.KEYWORDS, "beta"));
        databaseContext.getDatabase().insertEntry(
                new BibEntry().withField(StandardField.KEYWORDS, "alpha"));

        GroupTreeNode rootNode = new GroupTreeNode(
                new AllEntriesGroup("All entries"));
        GroupTreeNode parentNode = rootNode.addSubgroup(
                new WordKeywordGroup("Alpha", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "alpha", true, ',', false));
        GroupTreeNode childNode = parentNode.addSubgroup(
                new WordKeywordGroup("Beta", GroupHierarchyType.REFINING,
                        StandardField.KEYWORDS, "beta", true, ',', false));

        GroupNodeViewModel rootVm = getViewModelForGroup(rootNode);
        GroupNodeViewModel parentVm =
                rootVm.findGroupNodeViewModel(parentNode).orElseThrow();
        GroupNodeViewModel childVm =
                rootVm.findGroupNodeViewModel(childNode).orElseThrow();

        childVm.ensureMatchedEntriesLoaded();
        assertEquals(1, childVm.getHits().getValue().intValue());

        childVm.moveTo(rootVm);

        childVm = rootVm.findGroupNodeViewModel(childNode).orElseThrow();
        childVm.ensureMatchedEntriesLoaded();
        assertEquals(2, childVm.getHits().getValue().intValue());

        childVm.moveTo(parentVm);

        childVm = rootVm.findGroupNodeViewModel(childNode).orElseThrow();
        childVm.ensureMatchedEntriesLoaded();
        assertEquals(1, childVm.getHits().getValue().intValue());
    }

    @Test
    void reorderingSubgroupDoesNotTriggerCountRefresh() {
        taskExecutor = spy(new CurrentThreadTaskExecutor());

        databaseContext.getDatabase().insertEntries(
                new BibEntry().withField(StandardField.KEYWORDS, "read"),
                new BibEntry().withField(StandardField.KEYWORDS, "skimmed"));

        GroupTreeNode rootNode = new GroupTreeNode(
                new AllEntriesGroup("All entries"));

        GroupTreeNode parentNode = rootNode.addSubgroup(
                new ExplicitGroup("Parent", GroupHierarchyType.INCLUDING, ','));

        GroupTreeNode readNode = parentNode.addSubgroup(
                new WordKeywordGroup("Read", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "read", true, ',', false));

        parentNode.addSubgroup(
                new WordKeywordGroup("Skimmed", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "skimmed", true, ',', false));

        GroupNodeViewModel rootVm = getViewModelForGroup(rootNode);
        GroupNodeViewModel parentVm = rootVm.findGroupNodeViewModel(parentNode).orElseThrow();

        parentVm.ensureMatchedEntriesLoaded();
        assertEquals(2, parentVm.getHits().getValue().intValue());

        verify(taskExecutor, times(1))
                .schedule(any(BackgroundTask.class), anyLong(), eq(TimeUnit.MILLISECONDS));

        GroupNodeViewModel readVm = rootVm.findGroupNodeViewModel(readNode).orElseThrow();
        readVm.moveTo(parentVm);

        assertSame(readNode, parentNode.getChildAt(1).orElseThrow());
        assertEquals(2, parentVm.getHits().getValue().intValue());

        verify(taskExecutor, times(1))
                .schedule(any(BackgroundTask.class), anyLong(), eq(TimeUnit.MILLISECONDS));
    }

    @Test
    void hitCountUpdatesWhenHierarchyChangesDuringMatching() {
        BibEntry entry = new BibEntry().withField(StandardField.KEYWORDS, "read");
        databaseContext.getDatabase().insertEntry(entry);

        GroupTreeNode rootNode = new GroupTreeNode(
                new AllEntriesGroup("All entries"));

        GroupTreeNode parentNode = rootNode.addSubgroup(
                new ExplicitGroup("Parent", GroupHierarchyType.INCLUDING, ','));

        WordKeywordGroup triggerGroup = spy(
                new WordKeywordGroup("Trigger", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "trigger", true, ',', false));

        WordKeywordGroup readGroup = spy(
                new WordKeywordGroup("Read", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "read", true, ',', false));

        parentNode.addSubgroup(triggerGroup);
        GroupTreeNode readNode = parentNode.addSubgroup(readGroup);

        parentNode.addSubgroup(
                new WordKeywordGroup("Other", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "other", true, ',', false));

        GroupNodeViewModel rootVm = getViewModelForGroup(rootNode);
        GroupNodeViewModel parentVm = rootVm.findGroupNodeViewModel(parentNode).orElseThrow();

        AtomicInteger matchCalls = new AtomicInteger();

        doAnswer(_ -> {
            if (matchCalls.getAndIncrement() == 0) {
                rootVm.findGroupNodeViewModel(readNode).orElseThrow().moveTo(rootVm);
            }
            return false;
        }).when(triggerGroup).contains(entry);

        parentVm.ensureMatchedEntriesLoaded();

        assertEquals(0, parentVm.getHits().getValue().intValue());
        assertTrue(matchCalls.get() >= 2);
        verify(readGroup, times(1)).contains(entry);
    }

    @Test
    void refiningChildDoesNotMatchEntriesExcludedByIncludingParent() {
        BibEntry matchingEntry = new BibEntry()
                .withField(StandardField.KEYWORDS, "alpha, beta");
        BibEntry childOnlyEntry = new BibEntry()
                .withField(StandardField.KEYWORDS, "beta");

        databaseContext.getDatabase().insertEntries(matchingEntry, childOnlyEntry);

        GroupTreeNode rootNode = new GroupTreeNode(
                new AllEntriesGroup("All entries"));

        GroupTreeNode parentNode = rootNode.addSubgroup(
                new WordKeywordGroup("Alpha", GroupHierarchyType.INCLUDING,
                        StandardField.KEYWORDS, "alpha", true, ',', false));

        GroupTreeNode childNode = parentNode.addSubgroup(
                new WordKeywordGroup("Beta", GroupHierarchyType.REFINING,
                        StandardField.KEYWORDS, "beta", true, ',', false));

        GroupNodeViewModel rootVm = getViewModelForGroup(rootNode);
        GroupNodeViewModel childVm = rootVm.findGroupNodeViewModel(childNode).orElseThrow();

        assertTrue(childNode.matches(matchingEntry));
        assertFalse(childNode.matches(childOnlyEntry));

        childVm.ensureMatchedEntriesLoaded();

        assertEquals(1, childVm.getHits().getValue().intValue());
    }

    @Test
    void nestedRefiningGroupsDoNotRepeatAncestorMatching() {
        BibEntry entry = new BibEntry()
                .withField(StandardField.KEYWORDS, "alpha, beta, gamma");

        databaseContext.getDatabase().insertEntry(entry);

        WordKeywordGroup ancestorGroup = spy(
                new WordKeywordGroup("Alpha", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "alpha", true, ',', false));

        GroupTreeNode rootNode = new GroupTreeNode(
                new AllEntriesGroup("All entries"));

        GroupTreeNode ancestorNode = rootNode.addSubgroup(ancestorGroup);

        GroupTreeNode parentNode = ancestorNode.addSubgroup(
                new WordKeywordGroup("Beta", GroupHierarchyType.REFINING,
                        StandardField.KEYWORDS, "beta", true, ',', false));

        GroupTreeNode childNode = parentNode.addSubgroup(
                new WordKeywordGroup("Gamma", GroupHierarchyType.REFINING,
                        StandardField.KEYWORDS, "gamma", true, ',', false));

        GroupNodeViewModel rootVm = getViewModelForGroup(rootNode);
        GroupNodeViewModel childVm = rootVm.findGroupNodeViewModel(childNode).orElseThrow();

        childVm.ensureMatchedEntriesLoaded();

        assertEquals(1, childVm.getHits().getValue().intValue());

        verify(ancestorGroup, times(1)).contains(entry);
    }

    @Test
    void refiningGroupMatchesStopAtIndependentParent() {
        BibEntry entry = new BibEntry()
                .withField(StandardField.KEYWORDS, "alpha, beta");

        databaseContext.getDatabase().insertEntry(entry);

        GroupTreeNode rootNode = new GroupTreeNode(
                new AllEntriesGroup("All entries"));

        GroupTreeNode ancestorNode = rootNode.addSubgroup(
                new WordKeywordGroup("Outer", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "outer", true, ',', false));

        GroupTreeNode parentNode = ancestorNode.addSubgroup(
                new WordKeywordGroup("Alpha", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "alpha", true, ',', false));

        GroupTreeNode childNode = parentNode.addSubgroup(
                new WordKeywordGroup("Beta", GroupHierarchyType.REFINING,
                        StandardField.KEYWORDS, "beta", true, ',', false));

        GroupNodeViewModel rootVm = getViewModelForGroup(rootNode);
        GroupNodeViewModel childVm = rootVm.findGroupNodeViewModel(childNode).orElseThrow();

        assertTrue(childNode.matches(entry));
        assertTrue(childNode.getSearchMatcher().isMatch(entry));

        childVm.ensureMatchedEntriesLoaded();
        assertEquals(1, childVm.getHits().getValue().intValue());

        databaseContext.getDatabase().insertEntry(
                new BibEntry().withField(StandardField.KEYWORDS, "alpha, beta"));

        assertEquals(2, childVm.getHits().getValue().intValue());
    }

    @Test
    void unknownGroupCanOnlyBeMovedOrRemoved() {
        GroupNodeViewModel unknownGroup = getViewModelForGroup(new UnknownGroup("From the future", "FutureGroup:From the future;0;"));

        assertTrue(unknownGroup.canBeDragged());
        assertTrue(unknownGroup.canRemove());
        assertFalse(unknownGroup.isEditable());
        assertFalse(unknownGroup.canAddEntriesIn());
        assertFalse(unknownGroup.canAddGroupsIn());
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            TOP,    true
            CENTER, false
            BOTTOM, true
            """)
    void groupsCanBeDroppedNextToUnknownGroupButNotIntoIt(DroppingMouseLocation mouseLocation, boolean expected) {
        GroupTreeNode root = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
        root.addSubgroup(new UnknownGroup("From the future", "FutureGroup:From the future;0;"));
        GroupNodeViewModel unknownGroup = getViewModelForGroup(root).getChildren().getFirst();

        assertEquals(expected, unknownGroup.canDropGroupsAt(mouseLocation));
    }

    @ParameterizedTest
    @EnumSource(DroppingMouseLocation.class)
    void groupsCannotBeDroppedAroundSubgroupOfUnknownGroupExceptIntoIt(DroppingMouseLocation mouseLocation) {
        GroupTreeNode unknownGroup = GroupTreeNode.fromGroup(new UnknownGroup("From the future", "FutureGroup:From the future;0;"));
        unknownGroup.addSubgroup(new ExplicitGroup("Child", GroupHierarchyType.INDEPENDENT, ','));
        GroupNodeViewModel child = getViewModelForGroup(unknownGroup).getChildren().getFirst();

        assertEquals(mouseLocation == DroppingMouseLocation.CENTER, child.canDropGroupsAt(mouseLocation));
    }

    @Test
    void filesCannotBeDroppedOnUnknownGroup() {
        Dragboard dragboard = mock(Dragboard.class);
        when(dragboard.hasFiles()).thenReturn(true);

        assertFalse(getViewModelForGroup(new UnknownGroup("From the future", "FutureGroup:From the future;0;")).acceptableDrop(dragboard));
        assertTrue(viewModel.acceptableDrop(dragboard));
    }
}
