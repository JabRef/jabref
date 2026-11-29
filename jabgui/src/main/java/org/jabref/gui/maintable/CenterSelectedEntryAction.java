package org.jabref.gui.maintable;

import java.util.Optional;
import java.util.function.Supplier;

import org.jabref.gui.LibraryTab;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.ActionHelper;
import org.jabref.gui.actions.SimpleCommand;

import org.jspecify.annotations.NullMarked;

/// Scrolls the selected entry to the center of the main table.
/// Runs from the View menu (accelerator), so it works regardless of which node has focus.
public class CenterSelectedEntryAction extends SimpleCommand {

    private final Supplier<LibraryTab> libraryTabSupplier;

    @NullMarked
    public CenterSelectedEntryAction(Supplier<LibraryTab> libraryTabSupplier, StateManager stateManager) {
        this.libraryTabSupplier = libraryTabSupplier;
        this.executable.bind(ActionHelper.needsEntriesSelected(stateManager));
    }

    @Override
    public void execute() {
        Optional.ofNullable(libraryTabSupplier.get())
                .ifPresent(tab -> tab.getMainTable().centerSelectedEntry());
    }
}
