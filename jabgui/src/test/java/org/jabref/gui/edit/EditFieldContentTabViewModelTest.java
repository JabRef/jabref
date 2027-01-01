package org.jabref.gui.edit;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import javafx.collections.FXCollections;

import org.jabref.gui.DialogService;
import org.jabref.gui.Notifications;
import org.jabref.gui.StateManager;
import org.jabref.gui.edit.automaticfieldeditor.editfieldcontent.EditFieldContentViewModel;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.undo.CompoundEdit;

import com.dlsc.gemsfx.infocenter.Notification;
import com.dlsc.gemsfx.infocenter.NotificationGroup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
class EditFieldContentTabViewModelTest {
    EditFieldContentViewModel editFieldContentViewModel;
    BibEntry entryA;
    BibEntry entryB;

    BibDatabase bibDatabase;

    StateManager stateManager = mock(StateManager.class, Answers.RETURNS_DEEP_STUBS);
    DialogService dialogService = mock(DialogService.class, Answers.RETURNS_DEEP_STUBS);
    NotificationGroup<Object, Notification<Object>> notificationGroup = new NotificationGroup<>("");

    @BeforeEach
    void setup() {
        entryA = new BibEntry(BibEntry.DEFAULT_TYPE)
                .withField(StandardField.YEAR, "2015")
                .withField(StandardField.DATE, "2014");

        entryB = new BibEntry(BibEntry.DEFAULT_TYPE)
                .withField(StandardField.DATE, "1998")
                .withField(StandardField.YEAR, "");

        bibDatabase = new BibDatabase();
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList(entryA, entryB));

        when(dialogService.getNotificationGroups()).thenReturn(List.of(notificationGroup));
        doAnswer(invocation -> {
            notificationGroup.getNotifications().add(invocation.getArgument(0));
            return null;
        }).when(dialogService).notify(any(Notifications.UiNotification.class));

        editFieldContentViewModel = new EditFieldContentViewModel(
                bibDatabase,
                List.of(entryA, entryB),
                mock(CompoundEdit.class),
                dialogService,
                stateManager);
    }

    @Test
    void setFieldValueShouldNotDoAnythingIfOverwriteFieldContentIsNotEnabled() {
        editFieldContentViewModel.overwriteFieldContentProperty().set(false);
        editFieldContentViewModel.selectedFieldProperty().set(StandardField.YEAR);
        editFieldContentViewModel.fieldValueProperty().set("2001");
        editFieldContentViewModel.setFieldValue();

        assertEquals(Optional.of("2015"), entryA.getField(StandardField.YEAR));
    }

    @Test
    void setFieldValueShouldSetFieldValueIfOverwriteFieldContentIsEnabled() {
        editFieldContentViewModel.overwriteFieldContentProperty().set(true);
        editFieldContentViewModel.selectedFieldProperty().set(StandardField.YEAR);
        editFieldContentViewModel.fieldValueProperty().set("2001");
        editFieldContentViewModel.setFieldValue();

        assertEquals(Optional.of("2001"), entryA.getField(StandardField.YEAR));
    }

    @Test
    void setFieldValueShouldSetFieldValueIfFieldContentIsEmpty() {
        editFieldContentViewModel.overwriteFieldContentProperty().set(false);
        editFieldContentViewModel.selectedFieldProperty().set(StandardField.YEAR);
        editFieldContentViewModel.fieldValueProperty().set("2001");
        editFieldContentViewModel.setFieldValue();

        assertEquals(Optional.of("2001"), entryB.getField(StandardField.YEAR));
    }

    @Test
    void appendToFieldValueShouldDoNothingIfOverwriteFieldContentIsNotEnabled() {
        editFieldContentViewModel.overwriteFieldContentProperty().set(false);
        editFieldContentViewModel.selectedFieldProperty().set(StandardField.YEAR);
        editFieldContentViewModel.fieldValueProperty().set("0");
        editFieldContentViewModel.appendToFieldValue();

        assertEquals(Optional.of("2015"), entryA.getField(StandardField.YEAR));
    }

    @Test
    void appendToFieldValueShouldAppendFieldValueIfOverwriteFieldContentIsEnabled() {
        editFieldContentViewModel.overwriteFieldContentProperty().set(true);
        editFieldContentViewModel.selectedFieldProperty().set(StandardField.YEAR);
        editFieldContentViewModel.fieldValueProperty().set("0");
        editFieldContentViewModel.appendToFieldValue();

        assertEquals(Optional.of("20150"), entryA.getField(StandardField.YEAR));
    }

    @Test
    void getAllFieldsShouldNeverBeEmpty() {
        assertNotEquals(0, editFieldContentViewModel.getAllFields().size());
    }

    @Test
    void getSelectedFieldShouldHaveADefaultValue() {
        assertNotEquals(null, editFieldContentViewModel.getSelectedField());
    }

    @ParameterizedTest
    @MethodSource("setFieldValueAffectedEntriesCases")
    void setFieldValueShouldReportCorrectAffectedEntriesCount(boolean secondEntryAlreadyHasValue, String expectedAffectedEntries) {
        if (secondEntryAlreadyHasValue) {
            entryB.setField(StandardField.YEAR, "2015");
        }
        editFieldContentViewModel.overwriteFieldContentProperty().set(true);
        editFieldContentViewModel.selectedFieldProperty().set(StandardField.YEAR);
        editFieldContentViewModel.fieldValueProperty().set("2015");
        editFieldContentViewModel.setFieldValue();

        Notification<Object> notification = notificationGroup.getNotifications().getLast();
        assertEquals(expectedAffectedEntries, notification.getSummary());
    }

    private static Stream<Arguments> setFieldValueAffectedEntriesCases() {
        return Stream.of(
                Arguments.of(true, "0 / 2 affected entries"),
                Arguments.of(false, "1 / 2 affected entries"));
    }

    @Test
    void appendToFieldValueShouldReportZeroAffectedEntriesWhenAppendValueIsEmpty() {
        editFieldContentViewModel.overwriteFieldContentProperty().set(true);
        editFieldContentViewModel.selectedFieldProperty().set(StandardField.YEAR);
        editFieldContentViewModel.fieldValueProperty().set("");
        editFieldContentViewModel.appendToFieldValue();

        Notification<Object> notification = notificationGroup.getNotifications().getLast();
        assertEquals("0 / 2 affected entries", notification.getSummary());
    }

    @ParameterizedTest
    @MethodSource("setFieldValueClearingCases")
    void setFieldValueShouldClearFieldValueAfterExecution(Field field, boolean overwriteFieldContent, Optional<String> expectedEntryAValue, Optional<String> expectedEntryBValue) {
        editFieldContentViewModel.overwriteFieldContentProperty().set(overwriteFieldContent);
        editFieldContentViewModel.selectedFieldProperty().set(field);
        editFieldContentViewModel.fieldValueProperty().set("2024");
        editFieldContentViewModel.setFieldValue();

        assertEquals("", editFieldContentViewModel.fieldValueProperty().get());
        assertEquals(expectedEntryAValue, entryA.getField(field));
        assertEquals(expectedEntryBValue, entryB.getField(field));
    }

    private static Stream<Arguments> setFieldValueClearingCases() {
        return Stream.of(
                Arguments.of(StandardField.YEAR, true, Optional.of("2024"), Optional.of("2024")),
                Arguments.of(StandardField.DATE, false, Optional.of("2014"), Optional.of("1998")));
    }
}
