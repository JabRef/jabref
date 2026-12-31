package org.jabref.gui.git;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.git.conflicts.GitConflictResolverStrategy;
import org.jabref.logic.git.conflicts.ThreeWayEntryConflict;
import org.jabref.logic.git.model.BookkeepingResult;
import org.jabref.logic.git.model.MergePlan;
import org.jabref.logic.git.model.PullPlan;
import org.jabref.logic.git.status.SyncStatus;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import com.airhacks.afterburner.injection.Injector;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GitPullActionTest {

    @TempDir
    Path tempDir;

    private DialogService dialogService;
    private StateManager stateManager;
    private GuiPreferences guiPreferences;
    private GitHandlerRegistry gitHandlerRegistry;
    private NativeDesktop nativeDesktop;

    private BibDatabase library;
    private BibDatabaseContext activeLibrary;
    private Path bibFilePath;

    @BeforeEach
    void setUp() {
        dialogService = mock(DialogService.class);
        stateManager = mock(StateManager.class);
        guiPreferences = mock(GuiPreferences.class, RETURNS_DEEP_STUBS);
        gitHandlerRegistry = mock(GitHandlerRegistry.class);
        nativeDesktop = mock(NativeDesktop.class);

        when(gitHandlerRegistry.fromAnyPath(any())).thenReturn(Optional.empty());
        Injector.setModelOrService(GitHandlerRegistry.class, gitHandlerRegistry);

        bibFilePath = tempDir.resolve("library.bib");
        library = new BibDatabase();
        activeLibrary = new BibDatabaseContext(library);
        activeLibrary.setDatabasePath(bibFilePath);

        when(stateManager.getActiveDatabase()).thenReturn(Optional.of(activeLibrary));
        when(stateManager.activeDatabaseProperty()).thenReturn(OptionalObjectProperty.ofNullable(activeLibrary));
    }

    @AfterEach
    void tearDown() {
        Injector.forgetAll();
    }

    @Test
    void cancellingPullLeavesAutoMergedChangesUnapplied() {
        BibEntry existingEntry = new BibEntry()
                .withCitationKey("existing")
                .withField(StandardField.TITLE, "Original Title");
        BibEntry entryToDelete = new BibEntry()
                .withCitationKey("toDelete")
                .withField(StandardField.TITLE, "Keep If Cancelled");
        BibEntry conflictingLocal = new BibEntry()
                .withCitationKey("conflictKey")
                .withField(StandardField.TITLE, "Local Title");
        library.insertEntries(existingEntry, entryToDelete, conflictingLocal);

        BibEntry remoteNewEntry = new BibEntry()
                .withCitationKey("remoteAdded")
                .withField(StandardField.TITLE, "Remote Added");
        BibEntry conflictingRemote = new BibEntry()
                .withCitationKey("conflictKey")
                .withField(StandardField.TITLE, "Remote Title");

        MergePlan autoPlan = new MergePlan(
                Map.of("existing", Map.of(StandardField.TITLE, "Patched Title")),
                List.of(remoteNewEntry),
                List.of("toDelete")
        );
        ThreeWayEntryConflict conflict = new ThreeWayEntryConflict(conflictingLocal, conflictingLocal, conflictingRemote);
        PullPlan pullPlan = PullPlan.of(
                SyncStatus.DIVERGED,
                Optional.empty(),
                mock(RevCommit.class),
                mock(RevCommit.class),
                autoPlan,
                List.of(conflict)
        );

        boolean[] finalized = {false};
        GitPullAction action = createAction(pullPlan, _ -> List.of(), () -> {
            finalized[0] = true;
            return BookkeepingResult.fastForward();
        });

        action.execute();

        assertEquals(Optional.of("Original Title"), existingEntry.getField(StandardField.TITLE));
        assertEquals(Optional.empty(), library.getEntryByCitationKey("remoteAdded"));
        assertEquals(Optional.of(entryToDelete), library.getEntryByCitationKey("toDelete"));
        assertEquals(Optional.of("Local Title"), conflictingLocal.getField(StandardField.TITLE));
        assertFalse(finalized[0]);
        verify(dialogService).notify(Localization.lang("Pull canceled."));
    }

    @Test
    void resolvingConflictsAppliesAutoMergedAndResolvedChanges() {
        BibEntry existingEntry = new BibEntry()
                .withCitationKey("existing")
                .withField(StandardField.TITLE, "Original Title");
        BibEntry entryToDelete = new BibEntry()
                .withCitationKey("toDelete")
                .withField(StandardField.TITLE, "Delete Me");
        BibEntry conflictingLocal = new BibEntry()
                .withCitationKey("conflictKey")
                .withField(StandardField.TITLE, "Local Title");
        library.insertEntries(existingEntry, entryToDelete, conflictingLocal);

        BibEntry remoteNewEntry = new BibEntry()
                .withCitationKey("remoteAdded")
                .withField(StandardField.TITLE, "Remote Added");
        BibEntry conflictingRemote = new BibEntry()
                .withCitationKey("conflictKey")
                .withField(StandardField.TITLE, "Remote Title");
        BibEntry resolvedEntry = new BibEntry()
                .withCitationKey("conflictKey")
                .withField(StandardField.TITLE, "Resolved Title");

        MergePlan autoPlan = new MergePlan(
                Map.of("existing", Map.of(StandardField.TITLE, "Patched Title")),
                List.of(remoteNewEntry),
                List.of("toDelete")
        );
        ThreeWayEntryConflict conflict = new ThreeWayEntryConflict(conflictingLocal, conflictingLocal, conflictingRemote);
        PullPlan pullPlan = PullPlan.of(
                SyncStatus.DIVERGED,
                Optional.empty(),
                mock(RevCommit.class),
                mock(RevCommit.class),
                autoPlan,
                List.of(conflict)
        );

        boolean[] finalized = {false};
        GitPullAction action = createAction(pullPlan, _ -> List.of(resolvedEntry), () -> {
            finalized[0] = true;
            return BookkeepingResult.fastForward();
        });

        action.execute();

        assertEquals(Optional.of("Patched Title"), existingEntry.getField(StandardField.TITLE));
        assertEquals(Optional.of(remoteNewEntry), library.getEntryByCitationKey("remoteAdded"));
        assertEquals(Optional.empty(), library.getEntryByCitationKey("toDelete"));
        assertEquals(Optional.of("Resolved Title"), conflictingLocal.getField(StandardField.TITLE));
        assertTrue(finalized[0]);
    }

    @Test
    void pullWithoutConflictsAppliesAutoMergedChanges() {
        BibEntry existingEntry = new BibEntry()
                .withCitationKey("existing")
                .withField(StandardField.TITLE, "Original Title");
        BibEntry entryToDelete = new BibEntry()
                .withCitationKey("toDelete")
                .withField(StandardField.TITLE, "Delete Me");
        library.insertEntries(existingEntry, entryToDelete);

        BibEntry remoteNewEntry = new BibEntry()
                .withCitationKey("remoteAdded")
                .withField(StandardField.TITLE, "Remote Added");

        MergePlan autoPlan = new MergePlan(
                Map.of("existing", Map.of(StandardField.TITLE, "Patched Title")),
                List.of(remoteNewEntry),
                List.of("toDelete")
        );
        PullPlan pullPlan = PullPlan.of(
                SyncStatus.BEHIND,
                Optional.empty(),
                mock(RevCommit.class),
                mock(RevCommit.class),
                autoPlan,
                List.of()
        );

        GitConflictResolverStrategy resolver = mock(GitConflictResolverStrategy.class);
        boolean[] finalized = {false};
        GitPullAction action = createAction(pullPlan, resolver, () -> {
            finalized[0] = true;
            return BookkeepingResult.fastForward();
        });

        action.execute();

        assertEquals(Optional.of("Patched Title"), existingEntry.getField(StandardField.TITLE));
        assertEquals(Optional.of(remoteNewEntry), library.getEntryByCitationKey("remoteAdded"));
        assertEquals(Optional.empty(), library.getEntryByCitationKey("toDelete"));
        assertTrue(finalized[0]);
        verifyNoInteractions(resolver);
    }

    private GitPullAction createAction(PullPlan pullPlan,
                                       GitConflictResolverStrategy resolver,
                                       Supplier<BookkeepingResult> finalizeSupplier) {
        return new GitPullAction(
                dialogService,
                stateManager,
                guiPreferences,
                new CurrentThreadTaskExecutor(),
                gitHandlerRegistry,
                nativeDesktop) {
            @Override
            Optional<PullPlan> prepareMergeResult(BibDatabaseContext databaseContext, Path bibPath, GitHandlerRegistry registry) {
                return Optional.of(pullPlan);
            }

            @Override
            GitConflictResolverStrategy createConflictResolver() {
                return resolver;
            }

            @Override
            BookkeepingResult saveAndFinalize(Path bibPath, BibDatabaseContext databaseContext, PullPlan plan) {
                return finalizeSupplier.get();
            }
        };
    }
}
