package org.jabref.gui.groups;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;

import org.jabref.gui.StateManager;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.gui.util.CustomLocalDragboard;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.fileformat.BibtexParser;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
@ExtendWith(JavaFxExtension.class)
@EnabledIfSystemProperty(named = "groupHighlightPerformance", matches = "true")
class GroupHighlightPerformanceTest {
    private static final Path LIBRARY = Path.of("..", "generated-large-library.bib");
    private static final Path RESULTS = Path.of("build", "group-highlight-performance.csv");
    private static final int WARMUP_TRIALS = 15;
    private static final int MEASURED_TRIALS = 35;
    private static final String GROUP = "Benchmark assignment";
    private static final Runnable NO_SETUP = () -> {
    };
    private final List<String> results = new ArrayList<>();
    private final List<Node> badges = new ArrayList<>();

    @Test
    void compareHighlightWorkloads() throws Exception {
        ImportFormatPreferences importPreferences = mock(ImportFormatPreferences.class, RETURNS_DEEP_STUBS);
        when(importPreferences.bibEntryPreferences().getKeywordSeparator()).thenReturn(',');
        when(importPreferences.fieldPreferences().getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        ParserResult parsed;
        try (Reader reader = Files.newBufferedReader(LIBRARY)) {
            parsed = new BibtexParser(importPreferences).parse(reader);
        }

        BibDatabaseContext context = new BibDatabaseContext(parsed.getDatabase(), parsed.getMetaData());
        List<BibEntry> entries = context.getDatabase().getEntriesSnapshot();
        ObservableList<BibEntry> selection = FXCollections.observableArrayList();
        StateManager state = mock(StateManager.class);
        when(state.getSelectedEntries()).thenReturn(selection);
        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getGroupsPreferences()).thenReturn(new GroupsPreferences(
                EnumSet.noneOf(GroupViewMode.class), true, true, false, GroupHierarchyType.INDEPENDENT, false));
        CurrentThreadTaskExecutor executor = new CurrentThreadTaskExecutor();
        CustomLocalDragboard dragboard = new CustomLocalDragboard();
        List<String> names = new ArrayList<>(List.of(GROUP, "To discuss", "Core reading", "Background", "Literature review", "Replication study", "Teaching"));
        IntStream.range(names.size(), 32).mapToObj(i -> "Benchmark group " + i).forEach(names::add);
        GroupTreeNode rootNode = new GroupTreeNode(new AllEntriesGroup("All entries"));
        names.forEach(name -> rootNode.addSubgroup(new ExplicitGroup(name, GroupHierarchyType.INDEPENDENT, ',')));
        GroupNodeViewModel root = UiTaskExecutor.callAndWaitInJavaFXThread(
                () -> new GroupNodeViewModel(context, state, executor, rootNode, dragboard, preferences));
        try {
            measureWorkloads(entries, selection, rootNode, root.getChildren());
        } finally {
            JavaFxExtension.invokeAndWait(root::dispose);
        }
        Files.write(RESULTS, results);
    }

    private void measureWorkloads(List<BibEntry> entries, ObservableList<BibEntry> selection,
                                  GroupTreeNode rootNode, List<GroupNodeViewModel> groups) throws Exception {
        JavaFxExtension.invokeAndWait(() -> {
            for (GroupNodeViewModel model : groups) {
                for (Node badge : List.of(new StackPane(), new Text())) {
                    BindingsHelper.includePseudoClassWhen(badge, PseudoClass.getPseudoClass("selected-any"), model.anySelectedEntriesMatchedProperty());
                    BindingsHelper.includePseudoClassWhen(badge, PseudoClass.getPseudoClass("selected-all"), model.allSelectedEntriesMatchedProperty());
                    badges.add(badge);
                }
            }
        });

        results.add("java=" + System.getProperty("java.runtime.version") + ",entries=" + entries.size() + ",groups=" + groups.size());
        results.add("workload,sample,wall_ms,matched");
        List<BibEntry> edited = entries.subList(0, 100);
        List<BibEntry> selectionA = entries.subList(1000, 26000);
        List<BibEntry> selectionB = entries.subList(26000, 51000);
        GroupNodeViewModel target = groups.getFirst();

        for (int iteration = -WARMUP_TRIALS; iteration < MEASURED_TRIALS; iteration++) {
            sample("select-25000", iteration, NO_SETUP, () -> selection.setAll(selectionA), target);
            sample("edit-100-with-25000-unrelated-selected", iteration, NO_SETUP,
                    () -> edited.forEach(entry -> entry.setField(StandardField.NOTE, "benchmark note")), target);
            sample("edit-100-with-no-selection", iteration, selection::clear,
                    () -> edited.forEach(entry -> entry.setField(StandardField.NOTE, "second benchmark note")), target);
            JavaFxExtension.invokeAndWait(() -> selection.setAll(selectionB));
        }

        List<String> original = edited.stream().map(entry -> entry.getField(StandardField.GROUPS).orElse("")).toList();
        Runnable prepareAssignment = () -> {
            for (int i = 0; i < edited.size(); i++) {
                edited.get(i).setField(StandardField.GROUPS, original.get(i));
            }
            selection.setAll(edited);
            target.allSelectedEntriesMatchedProperty().get();
        };
        for (int iteration = -WARMUP_TRIALS; iteration < MEASURED_TRIALS; iteration++) {
            sample("assign-100-selected", iteration, prepareAssignment, () -> target.addEntriesToGroup(edited), target);
        }

        JavaFxExtension.invokeAndWait(() -> {
            for (int i = 32; i < 512; i++) {
                rootNode.addSubgroup(new ExplicitGroup("Offscreen group " + i, GroupHierarchyType.INDEPENDENT, ','));
                // Materialize the view model so it receives entry updates without a visible badge.
                groups.getLast();
            }
            selection.setAll(selectionA);
        });
        BibEntry firstUnselectedEntry = entries.getFirst();
        for (int iteration = -WARMUP_TRIALS; iteration < MEASURED_TRIALS; iteration++) {
            String value = (iteration & 1) == 0 ? "updated note" : "alternate note";
            sample("edit-one-unselected-512-groups", iteration, NO_SETUP,
                    () -> firstUnselectedEntry.setField(StandardField.NOTE, value), target);
        }
    }

    private void sample(String label, int iteration, Runnable setup, Runnable work, GroupNodeViewModel target) throws Exception {
        JavaFxExtension.invokeAndWait(setup);
        CompletableFuture<Long> result = new CompletableFuture<>();
        JavaFxExtension.invokeAndWait(() -> {
            long start = System.nanoTime();
            work.run();
            Platform.runLater(() -> result.complete(System.nanoTime() - start));
        });
        long nanos = result.get(30, TimeUnit.SECONDS);
        boolean matched = UiTaskExecutor.callAndWaitInJavaFXThread(() -> target.allSelectedEntriesMatchedProperty().get());
        if (iteration >= 0) {
            results.add(String.format(Locale.ROOT, "%s,%d,%.6f,%b", label, iteration, nanos / 1_000_000.0, matched));
        }
    }
}
