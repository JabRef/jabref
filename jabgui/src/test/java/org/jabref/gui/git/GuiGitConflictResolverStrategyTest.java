package org.jabref.gui.git;

import java.util.List;
import java.util.Optional;

import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.logic.git.conflicts.ThreeWayEntryConflict;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
class GuiGitConflictResolverStrategyTest extends JavaFxTest {

    @Test
    void cancellingConflictOfLocallyDeletedEntryResolvesNothing() {
        BibEntry base = new BibEntry().withCitationKey("key");
        BibEntry remote = new BibEntry(base).withField(StandardField.TITLE, "Changed remotely");
        ThreeWayEntryConflict conflict = new ThreeWayEntryConflict(base, null, remote);
        GitConflictResolverDialog dialog = mock(GitConflictResolverDialog.class);
        when(dialog.resolveConflict(conflict)).thenReturn(Optional.empty());

        assertEquals(List.of(), new GuiGitConflictResolverStrategy(dialog).resolveConflicts(List.of(conflict)));
    }
}
