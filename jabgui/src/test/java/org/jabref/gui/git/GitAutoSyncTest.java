package org.jabref.gui.git;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.collections.FXCollections;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.model.database.BibDatabaseContext;

import com.airhacks.afterburner.injection.Injector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GitAutoSyncTest {

    private static final Path BIB_FILE = Path.of("library.bib");

    private DialogService dialogService;
    private GitAutoSync gitAutoSync;

    @BeforeEach
    void setUp() {
        dialogService = mock(DialogService.class);
        GitHandlerRegistry gitHandlerRegistry = mock(GitHandlerRegistry.class);
        when(gitHandlerRegistry.fromAnyPath(any())).thenReturn(Optional.empty());

        gitAutoSync = new GitAutoSync(dialogService,
                gitHandlerRegistry,
                new CurrentThreadTaskExecutor(),
                mock(GuiPreferences.class, RETURNS_DEEP_STUBS),
                mock(StateManager.class),
                mock(NativeDesktop.class));
    }

    @Test
    void commitDoesNothingOutsideGitRepository() {
        gitAutoSync.commit(BIB_FILE, mock(BibDatabaseContext.class));

        verifyNoInteractions(dialogService);
    }

    @Test
    @ExtendWith(JavaFxExtension.class)
    void repositoryLookupForAutoCommitRunsOffTheFxThread() throws Exception {
        CompletableFuture<Boolean> lookupOnFxThread = new CompletableFuture<>();
        GitHandlerRegistry gitHandlerRegistry = mock(GitHandlerRegistry.class);
        when(gitHandlerRegistry.fromAnyPath(BIB_FILE)).thenAnswer(_ -> {
            lookupOnFxThread.complete(Platform.isFxApplicationThread());
            return Optional.empty();
        });
        StateManager stateManager = mock(StateManager.class);
        when(stateManager.getBackgroundTasks()).thenReturn(FXCollections.observableArrayList());
        Injector.setModelOrService(StateManager.class, stateManager);
        UiTaskExecutor taskExecutor = new UiTaskExecutor();
        try {
            GitAutoSync backgroundSync = new GitAutoSync(dialogService,
                    gitHandlerRegistry,
                    taskExecutor,
                    mock(GuiPreferences.class, RETURNS_DEEP_STUBS),
                    stateManager,
                    mock(NativeDesktop.class));

            BibDatabaseContext context = new BibDatabaseContext();
            JavaFxExtension.invokeAndWait(() -> backgroundSync.commit(BIB_FILE, context));

            assertFalse(lookupOnFxThread.get(10, TimeUnit.SECONDS));
        } finally {
            taskExecutor.shutdown();
            Injector.forgetAll();
        }
    }

    @Test
    void pullDoesNothingOutsideGitRepository() {
        gitAutoSync.pull(BIB_FILE, mock(BibDatabaseContext.class), () -> false);

        verifyNoInteractions(dialogService);
    }
}
