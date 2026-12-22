package org.jabref.gui.collab.groupchange;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.IntStream;

import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SplitPane;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;

import org.jabref.gui.DialogService;
import org.jabref.gui.collab.DatabaseChangeDetailsView;
import org.jabref.gui.collab.DatabaseChangeDetailsViewFactory;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffHighlighter;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffTextArea;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.bibtex.comparator.GroupDiff;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.MetaData;

import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.StyleAttribute;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
@ResourceLock("Localization.lang")
@ExtendWith(JavaFxExtension.class)
class GroupChangeDetailsViewTest {

    // [utest->req~jabgui.autosaveandbackup.reveal-reviewed-file~1]
    @Test
    void onDiskLinkRevealsTheComparedBackup() throws IOException {
        Path reviewedBackup = Path.of("custom backups", "reading-list-backup.bib");
        DialogService dialogService = mock();
        NativeDesktop nativeDesktop = mock();
        JavaFxExtension.invokeAndWait(() -> {
            GroupChange change = mock();
            when(change.getName()).thenReturn("Modified groups tree");
            when(change.getGroupDiff()).thenReturn(GroupDiff.compare(metadata("Old"), metadata("New")).orElseThrow());
            var factory = new DatabaseChangeDetailsViewFactory(mock(), dialogService, mock(), mock(), mock(), mock(), nativeDesktop, Optional.of(reviewedBackup));

            DatabaseChangeDetailsView view = factory.create(change);
            new Scene(view);
            view.applyCss();
            Hyperlink header = assertInstanceOf(Hyperlink.class, view.lookup(".hyperlink"));
            header.fire();
        });
        verify(nativeDesktop).openFolderAndSelectFile(reviewedBackup, dialogService);
    }

    @ParameterizedTest
    @EnumSource(DiffHighlighter.BasicDiffMethod.class)
    void highlightsRenamedGroup(DiffHighlighter.BasicDiffMethod diffMethod) {
        JavaFxExtension.invokeAndWait(() -> {
            SplitPane comparison = comparison("Old", "New", diffMethod);
            assertEquals("Before", ((Label) ((VBox) comparison.getItems().getFirst()).getChildren().getFirst()).getText());
            assertEquals("After", ((Label) ((VBox) comparison.getItems().getLast()).getChildren().getFirst()).getText());
            assertEquals("Old\n", textArea(comparison, 0).getText());
            assertEquals("New\n", textArea(comparison, 1).getText());
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_1, true), textArea(comparison, 0).getStyleAttributeMap(TextPos.ZERO, false));
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_2, true), textArea(comparison, 1).getStyleAttributeMap(TextPos.ZERO, false));
            assertFalse(textArea(comparison, 0).isEditable());
            assertFalse(textArea(comparison, 1).isEditable());
        });
    }

    @ParameterizedTest
    @CsvSource({
            "'', Added, 1, true",
            "Removed, '', 0, false"
    })
    void highlightsAddedOrRemovedTree(String before, String after, int highlightedSide, boolean addition) {
        JavaFxExtension.invokeAndWait(() -> {
            SplitPane comparison = comparison(before, after, DiffHighlighter.BasicDiffMethod.CHARS);
            assertEquals(before.isEmpty() ? "" : before + '\n', textArea(comparison, 0).getText());
            assertEquals(after.isEmpty() ? "" : after + '\n', textArea(comparison, 1).getText());
            StyleAttribute<Boolean> style = addition ? StyleAttributeMap.TEXT_HIGHLIGHT_3 : StyleAttributeMap.TEXT_HIGHLIGHT_1;
            assertEquals(StyleAttributeMap.of(style, true), textArea(comparison, highlightedSide).getStyleAttributeMap(TextPos.ZERO, false));
        });
    }

    @Test
    void scrollsLongAndWideGroupDiffsIndependently() {
        JavaFxExtension.invokeAndWait(() -> {
            GroupTreeNode groups = new GroupTreeNode(new ExplicitGroup("Root", GroupHierarchyType.INDEPENDENT, ','));
            IntStream.range(0, 80).forEach(index -> groups.addChild(new GroupTreeNode(
                    new ExplicitGroup("Group " + index + " long name".repeat(12), GroupHierarchyType.INDEPENDENT, ','))));
            SplitPane diff = GroupChangeDetailsView.createGroupDiffSplitPane(
                    Optional.of(groups), Optional.of(groups), "Before", "After", DiffHighlighter.BasicDiffMethod.CHARS);
            StackPane root = new StackPane(diff);
            new Scene(root, 500, 300);
            root.applyCss();
            root.layout();

            VBox diffContainer = (VBox) diff.getItems().getFirst();
            SplitPane comparison = (SplitPane) diffContainer.getChildren().getFirst();
            DiffTextArea left = textArea(comparison, 0);
            DiffTextArea right = textArea(comparison, 1);
            ScrollBar leftVertical = visibleScrollBar(left, Orientation.VERTICAL);
            ScrollBar rightVertical = visibleScrollBar(right, Orientation.VERTICAL);
            ScrollBar leftHorizontal = visibleScrollBar(left, Orientation.HORIZONTAL);

            double rightInitialPosition = rightVertical.getValue();
            left.moveDocumentEnd();
            root.layout();
            assertTrue(leftVertical.getValue() > leftVertical.getMin());
            assertEquals(rightInitialPosition, rightVertical.getValue());
            Node row = left.lookupAll("*").stream()
                           .filter(node -> node instanceof Text text && text.getText().contains("long name"))
                           .findFirst().orElseThrow();
            row.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, 10, 10, 10, 10, false, false, false, false,
                    false, false, -80, 0, -80, 0, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                    ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, new PickResult(row, 10, 10)));
            root.layout();
            assertTrue(leftHorizontal.getValue() > leftHorizontal.getMin());
        });
    }

    private ScrollBar visibleScrollBar(DiffTextArea area, Orientation orientation) {
        return area.lookupAll(".scroll-bar").stream()
                   .filter(ScrollBar.class::isInstance)
                   .map(ScrollBar.class::cast)
                   .filter(bar -> bar.getOrientation() == orientation && bar.isVisible())
                   .findFirst().orElseThrow();
    }

    private SplitPane comparison(String before, String after, DiffHighlighter.BasicDiffMethod diffMethod) {
        GroupChange change = mock(GroupChange.class);
        when(change.getGroupDiff()).thenReturn(GroupDiff.compare(metadata(before), metadata(after)).orElseThrow());
        GroupChangeDetailsView view = new GroupChangeDetailsView(change, "Groups", "Before", "After", diffMethod);
        VBox container = (VBox) view.getChildren().getFirst();
        SplitPane outerPane = (SplitPane) container.getChildren().getLast();
        VBox diffContainer = (VBox) outerPane.getItems().getFirst();
        return (SplitPane) diffContainer.getChildren().getFirst();
    }

    private MetaData metadata(String name) {
        MetaData metadata = new MetaData();
        if (!name.isEmpty()) {
            metadata.setGroups(new GroupTreeNode(new ExplicitGroup(name, GroupHierarchyType.INDEPENDENT, ',')));
        }
        return metadata;
    }

    private DiffTextArea textArea(SplitPane comparison, int side) {
        VBox container = (VBox) comparison.getItems().get(side);
        return (DiffTextArea) container.getChildren().getLast();
    }
}
