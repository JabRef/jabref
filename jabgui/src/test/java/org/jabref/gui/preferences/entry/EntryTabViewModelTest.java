package org.jabref.gui.preferences.entry;

import java.util.List;

import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.preferences.OwnerPreferences;
import org.jabref.logic.preferences.TimestampPreferences;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EntryTabViewModelTest {

    @Test
    void storeSettingsPersistsAddedNonWrappableField() {
        List<Field> initialResolvable = List.of(StandardField.AUTHOR, StandardField.TITLE);
        List<Field> initialNonWrappable = List.of(
                StandardField.FILE,
                StandardField.DOI,
                StandardField.ISBN,
                StandardField.ISSN,
                StandardField.URL);
        FieldPreferences fieldPreferences = new FieldPreferences(true, initialResolvable, initialNonWrappable);
        EntryTabViewModel viewModel = createViewModel(fieldPreferences);
        viewModel.setValues();

        Field customField = new UnknownField("abc");
        viewModel.nonWrappableTagsFieldProperty().add(customField);
        viewModel.storeSettings();

        List<Field> expectedNonWrappable = List.of(
                StandardField.FILE,
                StandardField.DOI,
                StandardField.ISBN,
                StandardField.ISSN,
                StandardField.URL,
                customField);
        assertEquals(expectedNonWrappable, fieldPreferences.getNonWrappableFields());
        assertEquals(initialResolvable, fieldPreferences.getResolvableFields());

        EntryTabViewModel reopenedViewModel = createViewModel(fieldPreferences);
        reopenedViewModel.setValues();
        assertEquals(expectedNonWrappable, reopenedViewModel.nonWrappableTagsFieldProperty().getValue());
    }

    @Test
    void storeSettingsKeepsResolvableAndNonWrappableFieldsSeparate() {
        FieldPreferences fieldPreferences = new FieldPreferences(
                true,
                List.of(StandardField.AUTHOR),
                List.of(StandardField.URL));
        EntryTabViewModel viewModel = createViewModel(fieldPreferences);
        viewModel.setValues();

        viewModel.resolvableTagsFieldProperty().add(StandardField.JOURNAL);
        viewModel.nonWrappableTagsFieldProperty().add(new UnknownField("customfield"));
        viewModel.storeSettings();

        assertEquals(List.of(StandardField.AUTHOR, StandardField.JOURNAL), fieldPreferences.getResolvableFields());
        assertEquals(List.of(StandardField.URL, new UnknownField("customfield")), fieldPreferences.getNonWrappableFields());
    }

    private EntryTabViewModel createViewModel(FieldPreferences fieldPreferences) {
        BibEntryPreferences bibEntryPreferences = new BibEntryPreferences(
                ',',
                ";,",
                BibEntryPreferences.ImportDelimiterParsingStrategy.SPLIT_ON_ALL_DELIMITERS);
        OwnerPreferences ownerPreferences = new OwnerPreferences(false, "tester", false);
        TimestampPreferences timestampPreferences = new TimestampPreferences(
                false,
                false,
                false,
                StandardField.TIMESTAMP,
                "yyyy-MM-dd");
        return new EntryTabViewModel(bibEntryPreferences, fieldPreferences, ownerPreferences, timestampPreferences);
    }
}
