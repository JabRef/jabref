package org.jabref.gui.git;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.logic.git.GitSyncService;
import org.jabref.logic.git.conflicts.ThreeWayEntryConflict;
import org.jabref.logic.git.merge.execution.GitMergeApplier;
import org.jabref.logic.git.model.MergePlan;
import org.jabref.logic.git.model.PullPlan;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import com.airhacks.afterburner.injection.Injector;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class GitPullActionTest extends JavaFxTest {

    private static final Path BIB_FILE = Path.of("library.bib");

    private DialogService dialogService;
    private StateManager stateManager;
    private GuiPreferences guiPreferences;
    private GitHandlerRegistry gitHandlerRegistry;
    private NativeDesktop nativeDesktop;
    private BibDatabaseContext activeLibrary;
    private GitPullAction gitPullAction;

    @BeforeEach
    void setUp() {
        dialogService = mock(DialogService.class);
        stateManager = mock(StateManager.class);
        guiPreferences = mock(GuiPreferences.class);
        gitHandlerRegistry = mock(GitHandlerRegistry.class);
        nativeDesktop = mock(NativeDesktop.class);

        Injector.setModelOrService(GitHandlerRegistry.class, gitHandlerRegistry);

        BibDatabase library = new BibDatabase();
        activeLibrary = new BibDatabaseContext(library);
        activeLibrary.setDatabasePath(BIB_FILE);

        OptionalObjectProperty<BibDatabaseContext> activeLibraryProperty = OptionalObjectProperty.ofNullable(activeLibrary);
        when(stateManager.getActiveDatabase()).thenReturn(Optional.of(activeLibrary));
        when(stateManager.activeDatabaseProperty()).thenReturn(activeLibraryProperty);

        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class);
        when(guiPreferences.getImportFormatPreferences()).thenReturn(importFormatPreferences);

        gitPullAction = new GitPullAction(
                dialogService,
                stateManager,
                guiPreferences,
                new CurrentThreadTaskExecutor(),
                gitHandlerRegistry,
                nativeDesktop
        );
    }

    @Test
    void cancellingConflictResolutionDoesNotApplyAutoPlan() throws Exception {
        BibEntry base = new BibEntry().withCitationKey("key1");
        BibEntry local = new BibEntry(base).withField(StandardField.TITLE, "Local Title");
        BibEntry remote = new BibEntry(base).withField(StandardField.TITLE, "Remote Title");
        ThreeWayEntryConflict conflict = new ThreeWayEntryConflict(base, local, remote);

        MergePlan autoPlan = MergePlan.empty();
        RevCommit localHead = mock(RevCommit.class);
        RevCommit remoteCommit = mock(RevCommit.class);
        PullPlan pullPlan = PullPlan.of(
                org.jabref.logic.git.status.SyncStatus.DIVERGED,
                Optional.empty(),
                localHead,
                remoteCommit,
                autoPlan,
                List.of(conflict)
        );

        try (MockedStatic<GitSyncService> gitSyncServiceMock = mockStatic(GitSyncService.class);
             MockedStatic<GitMergeApplier> gitMergeApplierMock = mockStatic(GitMergeApplier.class);
             MockedConstruction<GuiGitConflictResolverStrategy> resolverConstruction =
                     mockConstruction(GuiGitConflictResolverStrategy.class, (mock, context) -> {
                         when(mock.resolveConflicts(List.of(conflict))).thenReturn(List.of());
                     })) {

            GitSyncService mockService = mock(GitSyncService.class);
            gitSyncServiceMock.when(() -> GitSyncService.create(any(), any())).thenReturn(mockService);
            when(mockService.prepareMerge(any(), any())).thenReturn(Optional.of(pullPlan));

            gitPullAction.execute();

            gitMergeApplierMock.verify(() -> GitMergeApplier.applyAutoPlan(any(), any()), never());
        }
    }
}
