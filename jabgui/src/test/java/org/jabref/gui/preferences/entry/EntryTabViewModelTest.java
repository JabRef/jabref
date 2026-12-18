package org.jabref.gui.preferences.entry;

import java.util.ArrayList;
import java.util.List;

import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.preferences.OwnerPreferences;
import org.jabref.logic.preferences.TimestampPreferences;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.UnknownField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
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
        List<Field> expectedFields = new ArrayList<>(fieldPreferences.getNonWrappableFields());
        expectedFields.add(addedField);

        viewModel.setValues();
        viewModel.nonWrappableTagsFieldProperty().add(addedField);
        viewModel.storeSettings();

        assertEquals(expectedFields, fieldPreferences.getNonWrappableFields());
    }
}
