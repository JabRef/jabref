package org.jabref.gui.groups;

import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import javafx.animation.PauseTransition;
import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.DragEvent;
import javafx.stage.Stage;
import javafx.util.Duration;

import org.jabref.gui.DialogService;
import org.jabref.gui.JabRefGuiStateManager;
import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.gui.collab.groupchange.GroupChange;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.bibtex.comparator.GroupDiff;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.util.FileUpdateMonitor;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.jabref.gui.testutils.JavaFxExtension.invokeAndWait;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class GroupTreeViewTest {

    private GroupTreeView view;
    private BibDatabaseContext library;

    @BeforeEach
    void setUp() {
        invokeAndWait(() -> {
            GroupTreeNode root = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
            root.getGroup().setExpanded(true);
            for (int group = 1; group <= 50; group++) {
                root.addSubgroup(new ExplicitGroup("Group " + group, GroupHierarchyType.INDEPENDENT, ','));
            }
            library = new BibDatabaseContext();
            library.getMetaData().setGroups(root);
            JabRefGuiStateManager stateManager = new JabRefGuiStateManager();
            stateManager.getOpenDatabases().add(library);
            stateManager.setActiveDatabase(library);

            GuiPreferences preferences = mock(GuiPreferences.class);
            when(preferences.getKeyBindingRepository()).thenReturn(mock(KeyBindingRepository.class));
            when(preferences.getGroupsPreferences()).thenReturn(new GroupsPreferences(
                    EnumSet.noneOf(GroupViewMode.class), false, false, false, GroupHierarchyType.INDEPENDENT, false));
            view = new GroupTreeView(stateManager, mock(BibEntryTypesManager.class), preferences, mock(DialogService.class),
                    mock(AiService.class), mock(FileUpdateMonitor.class), new CurrentThreadTaskExecutor(), mock(NativeDesktop.class));
            Stage stage = new Stage();
            stage.setScene(new Scene(view, 400, 300));
            stage.show();
        });
    }

    @Test
    void groupFilterWaitsForTheLastEdit() throws InterruptedException {
        TextInputControl filterField = JavaFxExtension.lookup(view, "#group-filter-bar", TextInputControl.class);
        TreeTableView<?> tree = JavaFxExtension.lookup(view, "#group-tree", TreeTableView.class);
        CountDownLatch filterApplied = new CountDownLatch(1);
        AtomicLong elapsed = new AtomicLong();
        invokeAndWait(() -> {
            assertEquals(51, tree.getExpandedItemCount());
            AtomicLong lastEdit = new AtomicLong(System.nanoTime());
            tree.expandedItemCountProperty().addListener((_, _, count) -> {
                if (count.intValue() == 2) {
                    elapsed.set(System.nanoTime() - lastEdit.get());
                    filterApplied.countDown();
                }
            });
            filterField.setText("4");
            PauseTransition nextEdit = new PauseTransition(Duration.millis(200));
            nextEdit.setOnFinished(_ -> {
                lastEdit.set(System.nanoTime());
                filterField.appendText("2");
            });
            nextEdit.play();
        });

        assertTrue(filterApplied.await(5, TimeUnit.SECONDS), "The final group filter was not applied");
        assertTrue(elapsed.get() >= TimeUnit.MILLISECONDS.toNanos(350), "The group filter was applied before the debounce interval elapsed");
        invokeAndWait(() -> assertEquals(List.of("Group 42"),
                tree.getRoot().getChildren().stream().map(item -> ((GroupNodeViewModel) item.getValue()).getDisplayName()).toList()));
    }

    /// A new view model would determine the entries of the group again, which for a search group means running its query.
    @Test
    void externallyReorderedGroupKeepsItsViewModel() {
        TreeTableView<?> tree = JavaFxExtension.lookup(view, "#group-tree", TreeTableView.class);
        MetaData onDisk = new MetaData();
        GroupTreeNode rootOnDisk = library.getMetaData().getGroups().orElseThrow().copySubtree();
        rootOnDisk.getChildren().get(4).moveTo(rootOnDisk, 0);
        onDisk.setGroups(rootOnDisk);
        invokeAndWait(() -> {
            Object fifthGroup = tree.getRoot().getChildren().get(4).getValue();

            GroupDiff diff = GroupDiff.compare(library.getMetaData(), onDisk).orElseThrow();
            new GroupChange(diff, library, mock(DatabaseChangeResolverFactory.class)).applyChange(new CompoundEdit("test"));

            assertSame(fifthGroup, tree.getRoot().getChildren().getFirst().getValue());
        });
    }

    @Test
    void dragScrollRepeatsUntilTheDragExits() throws InterruptedException {
        TreeTableView<?> tree = JavaFxExtension.lookup(view, "#group-tree", TreeTableView.class);
        ScrollBar scrollBar = JavaFxExtension.lookup(tree, ".scroll-bar", ScrollBar.class, bar -> bar.getOrientation() == Orientation.VERTICAL);
        CountDownLatch scrollTicks = new CountDownLatch(2);
        CountDownLatch afterExit = new CountDownLatch(1);
        AtomicLong firstTick = new AtomicLong();
        invokeAndWait(() -> {
            DragEvent drag = mock(DragEvent.class);
            when(drag.getY()).thenReturn(tree.getHeight() - 1);
            long start = System.nanoTime();
            scrollBar.valueProperty().addListener((_, oldValue, newValue) -> {
                if (newValue.doubleValue() > oldValue.doubleValue()) {
                    firstTick.compareAndSet(0, System.nanoTime() - start);
                    scrollTicks.countDown();
                }
            });
            tree.getOnDragEntered().handle(drag);
            tree.getOnDragOver().handle(drag);
            assertEquals(0.0, scrollBar.getValue());
        });
        assertTrue(scrollTicks.await(5, TimeUnit.SECONDS), "The drag did not produce repeated scrolling");
        assertTrue(firstTick.get() >= TimeUnit.MILLISECONDS.toNanos(75), "Scrolling began before the first timer interval");

        invokeAndWait(() -> {
            tree.getOnDragExited().handle(mock(DragEvent.class));
            double stoppedAt = scrollBar.getValue();
            PauseTransition waitAfterExit = new PauseTransition(Duration.millis(250));
            waitAfterExit.setOnFinished(_ -> {
                assertEquals(stoppedAt, scrollBar.getValue());
                afterExit.countDown();
            });
            waitAfterExit.play();
        });
        assertTrue(afterExit.await(5, TimeUnit.SECONDS), "The drag-exit check did not finish");
    }
}
