package org.jabref.gui.fieldeditors;

import java.util.List;

import javafx.scene.input.Dragboard;
import javafx.stage.Stage;

import org.jabref.gui.DialogService;
import org.jabref.gui.DragAndDropDataFormats;
import org.jabref.gui.autocompleter.EmptySuggestionProvider;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.gui.util.CustomLocalDragboard;
import org.jabref.logic.integrity.FieldCheckers;
import org.jabref.logic.undo.JabRefUndoManager;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.Keyword;
import org.jabref.model.entry.field.StandardField;

import com.airhacks.afterburner.injection.Injector;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
class GroupsEditorDropTest extends JavaFxTest {
    private final CustomLocalDragboard localDragboard = new CustomLocalDragboard();
    private GroupsEditor editor;

    @Override
    public void start(Stage stage) {
        Injector.setModelOrService(DialogService.class, mock(DialogService.class));
        Injector.setModelOrService(ClipBoardManager.class, mock(ClipBoardManager.class));
        Injector.setModelOrService(KeyBindingRepository.class, new KeyBindingRepository());
        editor = new GroupsEditor(StandardField.GROUPS, new EmptySuggestionProvider(), mock(FieldCheckers.class),
                BibEntryPreferences.getDefault(), new BibDatabaseContext(), new JabRefUndoManager(), localDragboard);
        editor.bindToEntry(new BibEntry());
    }

    @AfterAll
    static void tearDown() {
        Injector.forgetAll();
    }

    // [utest->req~groups.drag-drop.no-native-deserialization~1]
    @Test
    void addsLocalGroupPathsWithNativeMarkerWithoutReadingNativePayload() {
        Dragboard dragboard = mock(Dragboard.class);
        when(dragboard.hasContent(DragAndDropDataFormats.GROUP)).thenReturn(true);
        localDragboard.putGroupPaths(List.of("parent > child", "other"));
        interact(() -> {
            assertTrue(editor.handleGroupDrop(dragboard));
            assertEquals(List.of(new Keyword("child"), new Keyword("other")), List.copyOf(editor.tagsField.getTags()));
            assertFalse(editor.handleGroupDrop(dragboard));
            localDragboard.clearAll();
            assertFalse(editor.handleGroupDrop(dragboard));
        });
        verify(dragboard, never()).getContent(any());
    }
}
