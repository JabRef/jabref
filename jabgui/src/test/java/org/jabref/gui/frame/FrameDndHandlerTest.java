package org.jabref.gui.frame;

import java.util.List;

import javafx.scene.input.Dragboard;

import org.jabref.gui.DragAndDropDataFormats;
import org.jabref.gui.StateManager;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.gui.util.CustomLocalDragboard;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
class FrameDndHandlerTest extends JavaFxTest {
    // [utest->req~groups.drag-drop.no-native-deserialization~1]
    @Test
    void readsLocalGroupPathsWhenNativeDragboardOnlyContainsMarker() {
        StateManager stateManager = mock(StateManager.class);
        CustomLocalDragboard localDragboard = new CustomLocalDragboard();
        localDragboard.putGroupPaths(List.of("parent > child", "other"));
        when(stateManager.getLocalDragboard()).thenReturn(localDragboard);
        Dragboard dragboard = mock(Dragboard.class);
        when(dragboard.hasContent(DragAndDropDataFormats.GROUP)).thenReturn(true);
        FrameDndHandler handler = new FrameDndHandler(mock(javafx.scene.control.TabPane.class),
                () -> mock(javafx.scene.Scene.class), () -> mock(org.jabref.gui.importer.actions.OpenDatabaseAction.class), stateManager);

        assertEquals(List.of("parent > child", "other"), handler.getGroups(dragboard));
        localDragboard.clearAll();
        assertEquals(List.of(), handler.getGroups(dragboard));
        verify(dragboard, never()).getContent(any());
    }
}
