package org.jabref.gui;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ProgressIndicator;

import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.util.ControlHelper;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.StandardEntryType;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class SavedLibrarySnapshotTest {
    // [utest->req~ux.library-comparison.background~1]
    @Test
    void workerBuildUsesCapturedContentsDespiteLaterLiveEdits(@TempDir Path tempDir) throws Exception {
        BibEntry entry = new BibEntry(StandardEntryType.Article).withCitationKey("captured")
                                                                .withField(StandardField.TITLE, "Captured title").withUserComments("Captured comments");
        entry.getFieldMap().put(new UnknownField("blank"), "");
        entry.setParsedSerialization("@Article{captured, title={Captured title}}");
        BibtexString string = new BibtexString("journal", "Captured journal");
        BibDatabase source = new BibDatabase(List.of(entry));
        source.setPreamble("Captured preamble");
        source.addString(string);
        BibDatabaseContext live = new BibDatabaseContext(source);
        live.setDatabasePath(tempDir.resolve("captured.bib"));
        live.setMode(BibDatabaseMode.BIBLATEX);

        SavedLibrarySnapshot snapshot = UiTaskExecutor.callAndWaitInJavaFXThread(() -> SavedLibrarySnapshot.capture(live));
        UiTaskExecutor.runAndWaitInJavaFXThread(() -> {
            entry.withCitationKey("edited").withField(StandardField.TITLE, "Edited title").withUserComments("Edited comments");
            entry.setType(StandardEntryType.Book);
            string.setContent("Edited journal");
            source.setPreamble("Edited preamble");
            source.removeEntry(entry);
            live.setMode(BibDatabaseMode.BIBTEX);
            live.setDatabasePath(tempDir.resolve("edited.bib"));
        });

        try (var worker = Executors.newSingleThreadExecutor()) {
            BibDatabaseContext captured = worker.submit(() -> {
                assertFalse(Platform.isFxApplicationThread());
                return snapshot.toLibrary();
            }).get(10, TimeUnit.SECONDS);

            assertEquals(Optional.of(tempDir.resolve("captured.bib")), captured.getDatabasePath());
            assertEquals(BibDatabaseMode.BIBLATEX, captured.getMode());
            assertEquals(Optional.of("Captured preamble"), captured.getDatabase().getPreamble());
            BibEntry copy = captured.getDatabase().getEntryByCitationKey("captured").orElseThrow();
            assertNotSame(entry, copy);
            assertEquals(StandardEntryType.Article, copy.getType());
            assertEquals(Optional.of("Captured title"), copy.getField(StandardField.TITLE));
            assertEquals("Captured comments", copy.getUserComments());
            assertEquals(Optional.of(""), copy.getField(new UnknownField("blank")));
            assertFalse(copy.hasChanged());
            assertEquals("@Article{captured, title={Captured title}}", copy.getParsedSerialization());
            assertEquals(Optional.empty(), captured.getDatabase().getEntryByCitationKey("edited"));
            assertEquals("Captured journal", captured.getDatabase().getStringByName("journal").orElseThrow().getContent());
            assertNotSame(live.getMetaData(), captured.getMetaData());
        }
    }

    // [utest->req~ux.library-comparison.progress~1]
    @Test
    void taskCapturesOnFxAfterProgressStartsAndBuildsOnWorker() throws Exception {
        BibEntry entry = spy(new BibEntry().withCitationKey("captured").withField(StandardField.TITLE, "Title"));
        BibDatabaseContext live = new BibDatabaseContext(new BibDatabase(List.of(entry)));
        CompletableFuture<BibDatabaseContext> completed = new CompletableFuture<>();
        Button button = UiTaskExecutor.callAndWaitInJavaFXThread(() -> new Button("Show diff"));
        doAnswer(invocation -> {
            assertTrue(Platform.isFxApplicationThread());
            assertTrue(button.isDisabled());
            assertInstanceOf(ProgressIndicator.class, button.getGraphic());
            return invocation.callRealMethod();
        }).when(entry).getFieldMap();

        try (var worker = Executors.newSingleThreadExecutor()) {
            TaskExecutor tasks = mock(TaskExecutor.class);
            doAnswer(invocation -> {
                BackgroundTask<?> task = invocation.getArgument(0);
                return worker.submit(UiTaskExecutor.getJavaFXTask(task));
            }).when(tasks).execute(any());
            var task = SavedLibrarySnapshot.createTask(live)
                                           .then(library -> BackgroundTask.wrap(() -> {
                                               assertFalse(Platform.isFxApplicationThread());
                                               return library;
                                           }))
                                           .onSuccess(completed::complete)
                                           .onFailure(completed::completeExceptionally);
            UiTaskExecutor.runAndWaitInJavaFXThread(() -> ControlHelper.executeWithProgress(button, "Calculating", task, tasks));

            assertEquals(1, completed.get(10, TimeUnit.SECONDS).getDatabase().getEntryCount());
            UiTaskExecutor.runAndWaitInJavaFXThread(() -> {
                assertFalse(button.isDisabled());
                assertEquals("Show diff", button.getText());
            });
        }
    }
}
