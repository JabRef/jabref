package org.jabref.gui.preferences.external;

import java.util.List;

import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TextField;

import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.logic.l10n.Localization;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
class ExternalTabTest extends JavaFxTest {

    @Test
    void loadingTabContainingPathPreservesStoredCommand() {
        interact(() -> {
            var command = new SimpleStringProperty("");
            TextField field = ExternalTab.commandField(command, new CheckBox());
            List<String> storedCommand = List.of("/some\tpath/terminal", "--argument");

            command.set(String.join("\n", storedCommand));

            assertEquals(storedCommand, ExternalTabViewModel.toCommandArguments(command.get()));
            assertFalse(field.isEditable());
            assertEquals(Localization.lang("This path contains tab characters. Use Browse to change it."), field.getTooltip().getText());
        });
    }

    @Test
    void browsingToTabContainingPathPreservesPathAndArguments() {
        interact(() -> {
            var command = new SimpleStringProperty("/old/terminal\n--argument");
            TextField field = ExternalTab.commandField(command, new CheckBox());

            command.set(ExternalTabViewModel.replaceExecutable(command.get(), "/new\tpath/terminal"));

            assertEquals(List.of("/new\tpath/terminal", "--argument"), ExternalTabViewModel.toCommandArguments(command.get()));
            assertFalse(field.isEditable());

            command.set(ExternalTabViewModel.replaceExecutable(command.get(), "/normal/terminal"));

            assertEquals("/normal/terminal", field.getText());
            assertTrue(field.isEditable());
        });
    }

    @Test
    void initiallyTabContainingPathIsFlaggedWithoutChangingCommand() {
        interact(() -> {
            var command = new SimpleStringProperty("/some\tpath/terminal\n");
            TextField field = ExternalTab.commandField(command, new CheckBox());

            assertEquals(List.of("/some\tpath/terminal", ""), ExternalTabViewModel.toCommandArguments(command.get()));
            assertFalse(field.isEditable());
        });
    }

    @Test
    void argumentUpdatePreservesUndoHistoryForTwoPathEdits() {
        interact(() -> {
            var command = new SimpleStringProperty("/original/terminal\n--old");
            TextField field = ExternalTab.commandField(command, new CheckBox());

            field.replaceText(0, field.getLength(), "/first/terminal");
            field.replaceText(0, field.getLength(), "/second/terminal");
            command.set(ExternalTabViewModel.replaceArguments(command.get(), "--new"));

            field.undo();
            assertEquals(List.of("/first/terminal", "--new"), ExternalTabViewModel.toCommandArguments(command.get()));
            field.undo();
            assertEquals(List.of("/original/terminal", "--new"), ExternalTabViewModel.toCommandArguments(command.get()));
        });
    }
}
