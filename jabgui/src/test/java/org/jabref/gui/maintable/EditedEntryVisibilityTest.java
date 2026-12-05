package org.jabref.gui.maintable;

import java.util.Comparator;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.transformation.SortedList;
import javafx.scene.Scene;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.stage.Stage;

import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
class EditedEntryVisibilityTest extends JavaFxTest {
    private final SimpleBooleanProperty editorShowing = new SimpleBooleanProperty(true);
    private TableView<BibEntryTableViewModel> table;
    private EditedEntryVisibility visibility;

    @Override
    public void start(Stage stage) {
        table = new TableView<>();
        var context = new BibDatabaseContext();
        var formatter = new SimpleObjectProperty<>(new MainTableFieldValueFormatter(NameDisplayPreferences.getDefault(), context));
        var title = FieldFactory.parseOrFields("title");
        var source = FXCollections.<BibEntryTableViewModel>observableArrayList(value -> value.getEntry().getObservables());
        for (int index = 0; index < 100; index++) {
            var row = new BibEntryTableViewModel(new BibEntry().withField(StandardField.TITLE, "%03d".formatted(index)), context, formatter);
            row.getFields(title).getValue();
            source.add(row);
        }
        table.setItems(new SortedList<>(new RowValueUpdatesList(source), Comparator.comparing(row -> row.getFields(title).getValue())));
        TableColumn<BibEntryTableViewModel, String> column = new TableColumn<>("Title");
        column.setCellValueFactory(value -> value.getValue().getFields(title));
        table.getColumns().add(column);
        visibility = new EditedEntryVisibility(table, editorShowing);
        stage.setScene(new Scene(table, 400, 250));
        stage.show();
        table.applyCss();
        table.layout();
    }

    // [utest->req~entry-editor.reveal-edited-entry~1]
    @Test
    void closingEditorImmediatelyAfterEditRevealsMovedEntry() {
        interact(() -> {
            var edited = table.getItems().getFirst();
            table.getSelectionModel().select(edited);
            edited.getEntry().setField(StandardField.TITLE, "ZZZ");
            visibility.markEdited(edited.getEntry());
            editorShowing.set(false);
        });
        awaitEvents();
        interact(() -> {
            assertLastEntryVisible();
            visibility.dispose();
        });
    }

    @Test
    void unrelatedBackgroundChangePreservesPendingReveal() {
        try (var executor = Executors.newSingleThreadExecutor()) {
            interact(() -> {
                var edited = table.getItems().getFirst();
                var unrelated = table.getItems().get(1).getEntry();
                table.getSelectionModel().select(edited);
                edited.getEntry().setField(StandardField.TITLE, "ZZZ");
                visibility.markEdited(edited.getEntry());
                assertDoesNotThrow(() -> executor.submit(() -> visibility.markEdited(unrelated)).get(10, TimeUnit.SECONDS));
                editorShowing.set(false);
            });
        }
        awaitEvents();
        interact(() -> {
            assertLastEntryVisible();
            visibility.dispose();
        });
    }

    @Test
    void selectedBackgroundChangeRecordsPendingReveal() {
        try (var executor = Executors.newSingleThreadExecutor()) {
            interact(() -> {
                var edited = table.getItems().getFirst();
                table.getSelectionModel().select(edited);
                edited.getEntry().setField(StandardField.TITLE, "ZZZ");
                assertDoesNotThrow(() -> executor.submit(() -> visibility.markEdited(edited.getEntry())).get(10, TimeUnit.SECONDS));
                editorShowing.set(false);
            });
        }
        awaitEvents();
        interact(() -> {
            assertLastEntryVisible();
            visibility.dispose();
        });
    }

    @Test
    void selectingAnotherEntryBeforeRevealPreservesSelectionAndViewport() {
        interact(() -> {
            var edited = table.getItems().getFirst();
            var newlySelected = table.getItems().get(1);
            table.getSelectionModel().select(edited);
            edited.getEntry().setField(StandardField.TITLE, "ZZZ");
            visibility.markEdited(edited.getEntry());
            editorShowing.set(false);
            table.getSelectionModel().select(newlySelected);
        });
        awaitEvents();
        interact(() -> {
            assertEquals("001", table.getSelectionModel().getSelectedItem().getEntry().getField(StandardField.TITLE).orElseThrow());
            assertEquals(0, ((VirtualFlow<?>) table.lookup(".virtual-flow")).getFirstVisibleCell().getIndex());
            visibility.dispose();
        });
    }

    @Test
    void revealingAnAlreadyVisibleEntryDoesNotMoveViewport() {
        interact(() -> {
            var edited = table.getItems().get(3);
            table.getSelectionModel().select(edited);
            edited.getEntry().setField(StandardField.TITLE, "003 changed");
            visibility.markEdited(edited.getEntry());
            editorShowing.set(false);
        });
        awaitEvents();
        interact(() -> {
            assertEquals(3, table.getSelectionModel().getSelectedIndex());
            assertEquals(0, ((VirtualFlow<?>) table.lookup(".virtual-flow")).getFirstVisibleCell().getIndex());
            visibility.dispose();
        });
    }

    @Test
    void disposingBeforeQueuedRevealLeavesViewportAlone() {
        interact(() -> {
            var edited = table.getItems().getFirst();
            table.getSelectionModel().select(edited);
            edited.getEntry().setField(StandardField.TITLE, "ZZZ");
            visibility.markEdited(edited.getEntry());
            editorShowing.set(false);
            visibility.dispose();
        });
        awaitEvents();
        interact(() -> assertEquals(0, ((VirtualFlow<?>) table.lookup(".virtual-flow")).getFirstVisibleCell().getIndex()));
    }

    private void assertLastEntryVisible() {
        table.layout();
        assertEquals(99, table.getSelectionModel().getSelectedIndex());
        VirtualFlow<?> flow = (VirtualFlow<?>) table.lookup(".virtual-flow");
        flow.layout();
        assertTrue(flow.getFirstVisibleCell().getIndex() <= 99);
        assertTrue(flow.getLastVisibleCell().getIndex() >= 99);
    }
}
