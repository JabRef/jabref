package org.jabref.gui.libraryproperties.preamble;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import org.jabref.gui.libraryproperties.PropertiesTabViewModel;
import org.jabref.logic.undo.UndoManager;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.undo.UndoablePreambleChange;

public class PreamblePropertiesViewModel implements PropertiesTabViewModel {
    private final StringProperty preambleProperty = new SimpleStringProperty("");

    private final BibDatabaseContext databaseContext;
    private final UndoManager undoManager;

    PreamblePropertiesViewModel(BibDatabaseContext databaseContext, UndoManager undoManager) {
        this.undoManager = undoManager;
        this.databaseContext = databaseContext;
    }

    @Override
    public void setValues(MetaData metaData) {
        preambleProperty.setValue(databaseContext.getDatabase().getPreamble().orElse(""));
    }

    @Override
    public void storeSettings(MetaData metaData) {
        // BibDatabase reports a blank preamble as absent, so recording the raw blank text would make the change impossible to undo
        String newPreamble = preambleProperty.getValue().isBlank() ? "" : preambleProperty.getValue();
        if (!databaseContext.getDatabase().getPreamble().orElse("").equals(newPreamble)) {
            undoManager.applyEdit(new UndoablePreambleChange(databaseContext.getDatabase(), databaseContext.getDatabase().getPreamble().orElse(""), newPreamble));
        }
    }

    public StringProperty preambleProperty() {
        return this.preambleProperty;
    }
}
