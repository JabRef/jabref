package org.jabref.gui.preferences.entry;

import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.preferences.OwnerPreferences;
import org.jabref.logic.preferences.TimestampPreferences;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.field.UnknownField;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class EntryTabViewModelTest {

    @Test
    void storeSettingsKeepsAddedNonWrappableField() {
        FieldPreferences fieldPreferences = FieldPreferences.getDefault();
        EntryTabViewModel viewModel = new EntryTabViewModel(
                BibEntryPreferences.getDefault(),
                fieldPreferences,
                OwnerPreferences.getDefault(),
                TimestampPreferences.getDefault());
        UnknownField addedField = new UnknownField("abc");

        viewModel.setValues();
        viewModel.nonWrappableTagsFieldProperty().add(addedField);
        viewModel.storeSettings();
        assertTrue(fieldPreferences.getNonWrappableFields().contains(addedField));
    }
}
