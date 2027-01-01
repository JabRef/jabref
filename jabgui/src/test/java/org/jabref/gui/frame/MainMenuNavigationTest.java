package org.jabref.gui.frame;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToolBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import org.jabref.gui.testutils.JavaFxExtension;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.jabref.gui.testutils.JavaFxExtension.invokeAndWait;
import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class MainMenuNavigationTest {

    @Test
    void arrowKeysStayInTextFieldWhenClosedMenuBarIsHovered() {
        AtomicInteger afterLeft = new AtomicInteger();
        AtomicInteger afterRight = new AtomicInteger();
        AtomicInteger afterCtrlLeft = new AtomicInteger();
        AtomicInteger afterDown = new AtomicInteger();

        invokeAndWait(() -> {
            MenuBar menuBar = new MenuBar(
                    new Menu("File", null, new MenuItem("New")),
                    new Menu("Edit", null, new MenuItem("Copy")),
                    new Menu("Library", null, new MenuItem("Properties")));
            MainMenu.installTextInputArrowKeyGuard(menuBar);

            TextField searchField = new TextField("test one");
            VBox root = new VBox(menuBar, searchField);
            Scene scene = new Scene(root, 400, 200);
            Stage stage = new Stage();
            stage.setScene(scene);
            stage.show();

            try {
                searchField.requestFocus();
                searchField.positionCaret(4);

                Node editMenuButton = menuBar.lookupAll(".menu-bar .menu").stream().skip(1).findFirst().orElseThrow();
                Event.fireEvent(editMenuButton, new MouseEvent(
                        MouseEvent.MOUSE_ENTERED, 0, 0, 0, 0, MouseButton.NONE, 0,
                        false, false, false, false, false, false, false, false, false, false, null));

                fireKeyPressed(searchField, KeyCode.LEFT, false);
                afterLeft.set(searchField.getCaretPosition());

                fireKeyPressed(searchField, KeyCode.RIGHT, false);
                afterRight.set(searchField.getCaretPosition());

                fireKeyPressed(searchField, KeyCode.LEFT, true);
                afterCtrlLeft.set(searchField.getCaretPosition());

                fireKeyPressed(searchField, KeyCode.DOWN, false);
                afterDown.set(searchField.getCaretPosition());
            } finally {
                stage.close();
            }
        });

        assertEquals(3, afterLeft.get());
        assertEquals(4, afterRight.get());
        assertEquals(0, afterCtrlLeft.get());
        assertEquals(8, afterDown.get());
    }

    @Test
    void arrowKeysStayWithOpenMenuWhenMenuIsShowing() {
        AtomicInteger caretAfterRight = new AtomicInteger();

        invokeAndWait(() -> {
            Menu editMenu = new Menu("Edit", null, new MenuItem("Copy"));
            MenuBar menuBar = new MenuBar(
                    new Menu("File", null, new MenuItem("New")),
                    editMenu,
                    new Menu("Library", null, new MenuItem("Properties")));
            MainMenu.installTextInputArrowKeyGuard(menuBar);

            TextField searchField = new TextField("test one");
            VBox root = new VBox(menuBar, searchField);
            Scene scene = new Scene(root, 400, 200);
            Stage stage = new Stage();
            stage.setScene(scene);
            stage.show();

            try {
                searchField.requestFocus();
                searchField.positionCaret(4);
                editMenu.show();

                fireKeyPressed(searchField, KeyCode.RIGHT, false);
                caretAfterRight.set(searchField.getCaretPosition());
            } finally {
                editMenu.hide();
                stage.close();
            }
        });

        assertEquals(4, caretAfterRight.get());
    }

    private static void fireKeyPressed(Node target, KeyCode code, boolean controlDown) {
        Event.fireEvent(target, new KeyEvent(
                KeyEvent.KEY_PRESSED, "", "", code,
                false, controlDown, false, false));
    }

    @Test
    void tabAndShiftTabTraverseMenuBarAndToolbarInOrder() {
        List<String> forwardOrder = new ArrayList<>();
        List<String> reverseOrder = new ArrayList<>();
        List<Boolean> traversableStates = new ArrayList<>();
        MenuBar[] menuBarHolder = new MenuBar[1];
        Scene[] sceneHolder = new Scene[1];
        Stage[] stageHolder = new Stage[1];

        invokeAndWait(() -> {
            MenuBar menuBar = new MenuBar(
                    new Menu("File", null, new MenuItem("New")),
                    new Menu("Edit", null, new MenuItem("Copy")),
                    new Menu("Library", null, new MenuItem("Properties")));
            MainMenu.installTextInputArrowKeyGuard(menuBar);
            MainMenu.makeMenusFocusTraversable(menuBar);

            Button newButton = new Button("New");
            Button openButton = new Button("Open");
            Button saveButton = new Button("Save");
            TextField searchField = new TextField();
            ToolBar toolBar = new ToolBar(newButton, openButton, saveButton, searchField);

            VBox root = new VBox(menuBar, toolBar);
            Scene scene = new Scene(root, 600, 200);
            Stage stage = new Stage();
            stage.setScene(scene);
            stage.show();
            root.applyCss();
            root.layout();

            menuBarHolder[0] = menuBar;
            sceneHolder[0] = scene;
            stageHolder[0] = stage;
        });

        invokeAndWait(() -> {
            MenuBar menuBar = menuBarHolder[0];
            Scene scene = sceneHolder[0];
            Stage stage = stageHolder[0];
            try {
                menuBar.lookupAll(".container > .menu")
                       .forEach(node -> traversableStates.add(node.isFocusTraversable()));

                Node firstMenu = menuBar.lookupAll(".container > .menu").iterator().next();
                firstMenu.requestFocus();
                forwardOrder.add(describeNode(scene.getFocusOwner()));
                for (int i = 0; i < 6; i++) {
                    fireTab(scene.getFocusOwner(), false);
                    forwardOrder.add(describeNode(scene.getFocusOwner()));
                }

                reverseOrder.add(describeNode(scene.getFocusOwner()));
                for (int i = 0; i < 6; i++) {
                    fireTab(scene.getFocusOwner(), true);
                    reverseOrder.add(describeNode(scene.getFocusOwner()));
                }
            } finally {
                stage.close();
            }
        });

        assertEquals(List.of(true, true, true), traversableStates);
        assertEquals(List.of("File", "Edit", "Library", "New", "Open", "Save", "TextField"), forwardOrder);
        assertEquals(List.of("TextField", "Save", "Open", "New", "Library", "Edit", "File"), reverseOrder);
    }

    private static void fireTab(Node target, boolean shiftDown) {
        Event.fireEvent(target, new KeyEvent(
                KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB,
                shiftDown, false, false, false));
    }

    private static String describeNode(Node node) {
        if (node instanceof Labeled labeled) {
            return labeled.getText();
        }
        return node.getClass().getSimpleName();
    }
}
