package org.jabref.gui.edit.automaticfieldeditor.copyormovecontent;

import java.util.List;
import java.util.Optional;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.undo.CompoundEdit;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class CopyOrMoveFieldContentTabViewModelTest {

    @Test
    void copyValueFillsAbsentFieldAndUndoRemovesItAgain() {
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, "Relativity");
        CompoundEdit edit = new CompoundEdit("copy");
        CopyOrMoveFieldContentTabViewModel viewModel = new CopyOrMoveFieldContentTabViewModel(
                new BibDatabase(List.of(entry)),
                List.of(entry),
                edit,
                mock(DialogService.class),
                mock(StateManager.class, Answers.RETURNS_DEEP_STUBS));
        viewModel.fromFieldProperty().set(StandardField.TITLE);
        viewModel.toFieldProperty().set(StandardField.BOOKTITLE);

        viewModel.copyValue();
        assertEquals(Optional.of("Relativity"), entry.getField(StandardField.BOOKTITLE));

        edit.toChangeSet().inverted().apply();
        assertEquals(Optional.empty(), entry.getField(StandardField.BOOKTITLE));
    }
}
