package org.jabref.gui.preferences.external;

import java.util.List;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
class ExternalTabViewModelTest {

    @Test
    void commandLinesKeepSpacesAndApostrophesWithinArguments() {
        assertEquals(
                List.of("/usr/bin/gnome-terminal", "--title=O'Brien's Library", "--working-directory=%DIR%"),
                ExternalTabViewModel.toCommandArguments("""
                        /usr/bin/gnome-terminal
                        --title=O'Brien's Library
                        --working-directory=%DIR%"""));
    }

    @Test
    void browsingForExecutableKeepsArguments() {
        assertEquals(
                "/new location/terminal\n--working-directory=%DIR%",
                ExternalTabViewModel.replaceExecutable(
                        "/old location/terminal\n--working-directory=%DIR%", "/new location/terminal"));
    }

    @Test
    void editingArgumentsPreservesExecutableAndArgumentBoundaries() {
        assertEquals(List.of("C:\\Program Files\\terminal.exe", "--title=O'Brien's Library", "%DIR%"),
                ExternalTabViewModel.toCommandArguments(ExternalTabViewModel.replaceArguments(
                        "C:\\Program Files\\terminal.exe\n/old", "--title=O'Brien's Library\r\n%DIR%")));
    }

    @Test
    void confirmingUnchangedArgumentsPreservesStoredEmptyArgument() {
        List<String> storedCommand = List.of("terminal", "");
        String command = String.join("\n", storedCommand);

        String confirmed = ExternalTabViewModel.replaceArguments(command, ExternalTabViewModel.getArguments(command));

        assertEquals(storedCommand, ExternalTabViewModel.toCommandArguments(confirmed));
    }

    @Test
    void confirmingUnchangedCommandWithoutArgumentsKeepsNoArguments() {
        assertEquals(List.of("terminal"), ExternalTabViewModel.toCommandArguments(
                ExternalTabViewModel.replaceArguments("terminal", "")));
    }

    @Test
    void clearingArgumentsRemovesStoredEmptyArgument() {
        assertEquals(List.of("terminal"), ExternalTabViewModel.toCommandArguments(
                ExternalTabViewModel.getExecutable(String.join("\n", List.of("terminal", "")))));
    }

    @Test
    void deletingArgumentTextRemovesArguments() {
        assertEquals(List.of("terminal"), ExternalTabViewModel.toCommandArguments(
                ExternalTabViewModel.replaceArguments("terminal\n--old", "")));
    }

    @Test
    void pastedWindowsLineEndingsDoNotBecomePartOfArguments() {
        assertEquals(
                List.of("C:\\Program Files\\ConEmu\\ConEmu64.exe", "/dir", "%DIR%"),
                ExternalTabViewModel.toCommandArguments("C:\\Program Files\\ConEmu\\ConEmu64.exe\r\n/dir\r\n%DIR%"));
    }
}
