package org.jabref.gui.libraryproperties.preamble;

import java.util.Optional;

import org.jabref.logic.undo.JabRefUndoManager;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@NullMarked
class PreamblePropertiesViewModelTest {

    private final BibDatabase database = new BibDatabase();
    private final BibDatabaseContext databaseContext = new BibDatabaseContext(database);
    private final JabRefUndoManager undoManager = new JabRefUndoManager();
    private final PreamblePropertiesViewModel viewModel = new PreamblePropertiesViewModel(databaseContext, undoManager);

    @Test
    void replacingThePreambleWithBlankTextCanBeUndone() {
        database.setPreamble("preamble");
        viewModel.preambleProperty().setValue("  ");

        viewModel.storeSettings(databaseContext.getMetaData());
        assertEquals(Optional.empty(), database.getPreamble());

        undoManager.undo();
        assertEquals(Optional.of("preamble"), database.getPreamble());
    }

    @Test
    void blankTextWithoutAPreviousPreambleRecordsNothing() {
        viewModel.preambleProperty().setValue("  ");

        viewModel.storeSettings(databaseContext.getMetaData());

        assertFalse(undoManager.canUndo());
    }
}
