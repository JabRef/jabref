package org.jabref.gui.preferences.entry;

import java.util.List;

import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;

import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.preferences.OwnerPreferences;
import org.jabref.logic.preferences.TimestampPreferences;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
        FieldPreferences fieldPreferences = mockFieldPreferences(initialResolvable, initialNonWrappable);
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
        verify(fieldPreferences).setNonWrappableFields(expectedNonWrappable);
        verify(fieldPreferences).setResolvableFields(initialResolvable);
    }

    @Test
    void storeSettingsKeepsResolvableAndNonWrappableFieldsSeparate() {
        FieldPreferences fieldPreferences = mockFieldPreferences(
                List.of(StandardField.AUTHOR),
                List.of(StandardField.URL));
        EntryTabViewModel viewModel = createViewModel(fieldPreferences);
        viewModel.setValues();

        viewModel.resolvableTagsFieldProperty().add(StandardField.JOURNAL);
        viewModel.nonWrappableTagsFieldProperty().add(new UnknownField("customfield"));
        viewModel.storeSettings();

        verify(fieldPreferences).setResolvableFields(List.of(StandardField.AUTHOR, StandardField.JOURNAL));
        verify(fieldPreferences).setNonWrappableFields(List.of(StandardField.URL, new UnknownField("customfield")));
    }

    private FieldPreferences mockFieldPreferences(List<Field> resolvable, List<Field> nonWrappable) {
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getResolvableFields()).thenReturn(FXCollections.observableArrayList(resolvable));
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList(nonWrappable));
        return fieldPreferences;
    }

    private EntryTabViewModel createViewModel(FieldPreferences fieldPreferences) {
        BibEntryPreferences bibEntryPreferences = mock(BibEntryPreferences.class);
        when(bibEntryPreferences.getKeywordSeparator()).thenReturn(',');
        when(bibEntryPreferences.getImportKeywordDelimiters()).thenReturn(";,");
        when(bibEntryPreferences.getImportDelimiterParsingStrategy())
                .thenReturn(BibEntryPreferences.ImportDelimiterParsingStrategy.SPLIT_ON_ALL_DELIMITERS);
        when(bibEntryPreferences.keywordSeparatorProperty()).thenReturn(new SimpleObjectProperty<>(','));
        when(bibEntryPreferences.importKeywordDelimitersProperty()).thenReturn(new SimpleStringProperty(";,"));
        when(bibEntryPreferences.importDelimiterParsingStrategyProperty())
                .thenReturn(new SimpleObjectProperty<>(BibEntryPreferences.ImportDelimiterParsingStrategy.SPLIT_ON_ALL_DELIMITERS));

        OwnerPreferences ownerPreferences = mock(OwnerPreferences.class);
        TimestampPreferences timestampPreferences = mock(TimestampPreferences.class);
        return new EntryTabViewModel(bibEntryPreferences, fieldPreferences, ownerPreferences, timestampPreferences);
    }
}
