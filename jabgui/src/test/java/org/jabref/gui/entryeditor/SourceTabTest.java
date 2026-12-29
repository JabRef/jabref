package org.jabref.gui.entryeditor;

import java.util.List;
import java.util.Optional;

import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.keyboard.KeyBinding;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.search.SearchType;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.undo.HeadlessGuiUndoManager;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.bibtex.FieldWriter;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.util.DummyFileUpdateMonitor;
import org.jabref.support.DisabledOnCIServer;

import io.github.kusoroadeolu.veneer.BibTeXSyntaxHighlighter;
import jfx.incubator.scene.control.richtext.CodeArea;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
class SourceTabTest {

    private Stage stage;
    private Scene scene;
    private CodeArea area;
    private TabPane pane;
    private SourceTab sourceTab;
    private FieldPreferences fieldPreferences;
    private BibEntryTypesManager entryTypesManager;
    private KeyBindingRepository keyBindingRepository;
    private OptionalObjectProperty<BibDatabaseContext> activeDatabase;
    private StateManager stateManager;
    private DialogService dialogService;

    @BeforeEach
    void setUp() {
        JavaFxExtension.invokeAndWait(() -> {
            Stage stage = new Stage();
            area = new CodeArea();
            area.appendText("some example\n text to go here\n across a couple of \n lines....");
            stateManager = mock(StateManager.class);
            when(stateManager.activeSearchQuery(SearchType.NORMAL_SEARCH)).thenReturn(OptionalObjectProperty.empty());
            when(stateManager.searchQueryProperty()).thenReturn(mock(StringProperty.class));
            activeDatabase = OptionalObjectProperty.empty();
            when(stateManager.activeDatabaseProperty()).thenReturn(activeDatabase);
            when(stateManager.activeTabProperty()).thenReturn(OptionalObjectProperty.empty());
            keyBindingRepository = spy(new KeyBindingRepository(List.of(), List.of()));
            keyBindingRepository.put(KeyBinding.SAVE_LIBRARY, "Ctrl+S");
            ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
            when(importFormatPreferences.bibEntryPreferences().getKeywordSeparator()).thenReturn(',');
            fieldPreferences = mock(FieldPreferences.class);
            when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.emptyObservableList());
            entryTypesManager = mock(BibEntryTypesManager.class);
            dialogService = mock(DialogService.class);

            sourceTab = new SourceTab(

                    fieldPreferences,
                    importFormatPreferences,
                    new DummyFileUpdateMonitor(),
                    dialogService,
                    entryTypesManager,
                    keyBindingRepository,
                    stateManager,
                    new BibTeXSyntaxHighlighter()
            );
            pane = new TabPane(
                    new Tab("main area", area),
                    new Tab("other tab", new Label("some text")),
                    sourceTab
            );
            scene = new Scene(pane);
            this.stage = stage;

            stage.setScene(scene);
            stage.setWidth(400);
            stage.setHeight(400);
            stage.show();

            // select the area's tab
            pane.getSelectionModel().select(0);
        });
    }

    @ParameterizedTest
    @EnumSource(BibDatabaseMode.class)
    void sourceLabelUpdatesWhenStartupDatabaseBecomesAvailable(BibDatabaseMode mode) {
        BibDatabaseContext database = new BibDatabaseContext();
        database.setMode(mode);

        JavaFxExtension.invokeAndWait(() -> {
            activeDatabase.set(Optional.of(database));

            assertEquals(Localization.lang("%0 source", mode.getFormattedName()), sourceTab.getText());
            assertEquals(Localization.lang("Show/edit %0 source", mode.getFormattedName()), sourceTab.getTooltip().getText());
        });
    }

    @Test
    void sourceLabelResetsWhenDatabaseCloses() {
        JavaFxExtension.invokeAndWait(() -> {
            activeDatabase.set(Optional.of(new BibDatabaseContext()));
            activeDatabase.set(Optional.empty());

            assertEquals(Localization.lang("Source"), sourceTab.getText());
            assertEquals(Localization.lang("Show/edit source"), sourceTab.getTooltip().getText());
        });
    }

    @Test
    void switchingFromSourceTabDoesNotThrowException() {
        BibEntry entry = new BibEntry();
        entry.setField(new UnknownField("test"), "testvalue");

        // Update source editor. In production currentEntry is bound to the view model; here we drive the
        // property directly, since notifyAboutFocus no longer sets it.
        JavaFxExtension.invokeAndWait(() -> pane.getSelectionModel().select(2));
        JavaFxExtension.invokeAndWait(() -> {
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        // Switch to different tab & update entry
        JavaFxExtension.invokeAndWait(() -> pane.getSelectionModel().select(1));
        JavaFxExtension.invokeAndWait(() -> stage.setWidth(600));
        JavaFxExtension.invokeAndWait(() -> entry.setField(new UnknownField("test"), "new value"));

        // No exception should be thrown
        JavaFxExtension.awaitEvents();
    }

    @Test
    void replacingLongSourceWithShortSourceDoesNotThrowException() {
        BibEntry longEntry = new BibEntry()
                .withField(new UnknownField("author"), "Author")
                .withField(new UnknownField("title"), "Title")
                .withField(new UnknownField("year"), "2026")
                .withField(new UnknownField("publisher"), "Publisher");
        BibEntry shortEntry = new BibEntry().withField(new UnknownField("title"), "Short title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(longEntry);
            sourceTab.notifyAboutFocus(longEntry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            sourceTab.currentEntryProperty().set(shortEntry);
            sourceTab.notifyAboutFocus(shortEntry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            assertTrue(sourceArea.getText().contains("title = {Short title}"));
            assertFalse(sourceArea.getText().contains("publisher = {Publisher}"));
        });
    }

    @Test
    void updatingPreviouslyBoundEntryDoesNotResetCurrentSource() {
        BibEntry firstEntry = new BibEntry().withField(new UnknownField("title"), "First entry");
        BibEntry secondEntry = new BibEntry().withField(new UnknownField("title"), "Second entry");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(firstEntry);
            sourceTab.notifyAboutFocus(firstEntry);

            sourceTab.currentEntryProperty().set(secondEntry);
            sourceTab.notifyAboutFocus(secondEntry);

            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.clear();
            sourceArea.appendText("Unsaved source for the second entry");

            firstEntry.setField(new UnknownField("author"), "Author");
            assertEquals("Unsaved source for the second entry", sourceArea.getText());
        });
    }

    @Test
    @DisabledOnCIServer("Depends on https://bugs.openjdk.org/browse/JDK-8391883 ")
    void saveKeybindingWritesBackToRenderedEntryInsteadOfCurrentSelection() {
        BibEntry firstEntry = new BibEntry().withField(StandardField.TITLE, "First entry");
        BibEntry secondEntry = new BibEntry().withField(StandardField.TITLE, "Second entry");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(firstEntry);
            sourceTab.notifyAboutFocus(firstEntry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            String editedSource = sourceArea.getText().replace("First entry", "Edited first entry");
            sourceArea.clear();
            sourceArea.appendText(editedSource);

            // Simulate the selection model having advanced before the deferred tab refresh runs.
            sourceTab.currentEntryProperty().set(secondEntry);
            Event.fireEvent(sourceArea, new KeyEvent(KeyEvent.KEY_PRESSED, "s", "S", KeyCode.S, false, true, false, false));

            assertEquals("Edited first entry", firstEntry.getField(StandardField.TITLE).orElseThrow());
            assertEquals("Second entry", secondEntry.getField(StandardField.TITLE).orElseThrow());
        });
    }

    @Test
    void switchingToEqualContentEntryRebindsByIdentity() {
        BibEntry firstEntry = new BibEntry().withField(StandardField.TITLE, "Same title");
        BibEntry secondEntry = new BibEntry().withField(StandardField.TITLE, "Same title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(firstEntry);
            sourceTab.notifyAboutFocus(firstEntry);

            sourceTab.currentEntryProperty().set(secondEntry);
            sourceTab.notifyAboutFocus(secondEntry);
            secondEntry.setField(StandardField.AUTHOR, "Author");

            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            assertTrue(sourceArea.getText().contains("author = {Author}"));
            assertTrue(sourceArea.getText().contains("title  = {Same title}"));
        });
    }

    /// Editing the source and leaving the code area must write every kind of change back to the entry,
    /// so the field editors and the entry table show the edited data.
    /// See https://github.com/JabRef/jabref/issues/9219
    @Test
    void editedSourceIsWrittenBackToEntryOnFocusLoss() {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("old")
                .withField(StandardField.TITLE, "Old title")
                .withField(StandardField.AUTHOR, "Old author")
                .withField(StandardField.YEAR, "2000");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.requestFocus();
            assertTrue(sourceArea.isFocused());
            sourceArea.clear();
            sourceArea.appendText("""
                    @Book{new,
                      author  = {Old author},
                      title   = {New title},
                      journal = {New journal},
                    }
                    """);
            // Focus loss stores the visible source
            pane.requestFocus();
            assertFalse(sourceArea.isFocused());
        });
        JavaFxExtension.awaitEvents();

        assertEquals(StandardEntryType.Book, entry.getType());
        assertEquals(Optional.of("new"), entry.getCitationKey());
        assertEquals(Optional.of("New title"), entry.getField(StandardField.TITLE));
        assertEquals(Optional.of("New journal"), entry.getField(StandardField.JOURNAL));
        assertEquals(Optional.of("Old author"), entry.getField(StandardField.AUTHOR));
        assertEquals(Optional.empty(), entry.getField(StandardField.YEAR));
    }

    @Test
    void editedSourceIsWrittenBackWhenSwitchingToAnotherEntry() {
        BibEntry firstEntry = new BibEntry().withField(StandardField.TITLE, "First entry");
        BibEntry secondEntry = new BibEntry().withField(StandardField.TITLE, "Second entry");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(firstEntry);
            sourceTab.notifyAboutFocus(firstEntry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            String editedSource = sourceArea.getText().replace("First entry", "Edited first entry");
            sourceArea.clear();
            sourceArea.appendText(editedSource);

            sourceTab.currentEntryProperty().set(secondEntry);
            sourceTab.notifyAboutFocus(secondEntry);
        });
        JavaFxExtension.awaitEvents();

        assertEquals(Optional.of("Edited first entry"), firstEntry.getField(StandardField.TITLE));
        assertEquals(Optional.of("Second entry"), secondEntry.getField(StandardField.TITLE));
        verifyNoInteractions(dialogService);
    }

    @Test
    void leavingSourceTabWithPlainTextShowsErrorAndLeavesEntryUnchanged() {
        BibEntry entry = new BibEntry(StandardEntryType.PhdThesis)
                .withCitationKey("key2026")
                .withField(StandardField.TITLE, "Valid thesis title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.clear();
            sourceArea.appendText("This is plain text without a BibTeX entry");
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showErrorDialogAndWait(
                Localization.lang("Failed to parse Bib(La)TeX"),
                Localization.lang("No entries available")
        );
        assertEquals(StandardEntryType.PhdThesis, entry.getType());
        assertEquals(Optional.of("key2026"), entry.getCitationKey());
        assertEquals(Optional.of("Valid thesis title"), entry.getField(StandardField.TITLE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   \n  "})
    void leavingSourceTabWithEmptyOrBlankSourceShowsErrorAndLeavesEntryUnchanged(String blankSource) {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("key2026")
                .withField(StandardField.TITLE, "Valid article title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.requestFocus();
            sourceArea.clear();
            sourceArea.appendText(blankSource);
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showErrorDialogAndWait(
                Localization.lang("Failed to parse Bib(La)TeX"),
                Localization.lang("No entries available")
        );
        assertEquals(Optional.of("key2026"), entry.getCitationKey());
        assertEquals(Optional.of("Valid article title"), entry.getField(StandardField.TITLE));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            """
                    @Article{changedKey
                      title = {Changed title}
                    }
                    """,
            """
                    @Article{changedKey,
                      title = {Truncated title
                    """
    })
    void parserWarningsDoNotPartiallyOverwriteEntry(String sourceWithWarnings) {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("originalKey")
                .withField(StandardField.TITLE, "Original title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.clear();
            sourceArea.appendText(sourceWithWarnings);
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showErrorDialogAndWait(
                eq(Localization.lang("Failed to parse Bib(La)TeX")),
                anyString()
        );
        assertEquals(Optional.of("originalKey"), entry.getCitationKey());
        assertEquals(Optional.of("Original title"), entry.getField(StandardField.TITLE));
    }

    @Test
    void unbalancedBracesShowErrorWithoutPartialMutations() {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("originalKey")
                .withField(StandardField.AUTHOR, "Original author")
                .withField(StandardField.TITLE, "Original title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        String unbalancedNote = "Unbalanced } { brace";
        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.clear();
            sourceArea.appendText("""
                    @Book{changedKey,
                      title = "Valid changed title",
                      note  = "%s",
                    }
                    """.formatted(unbalancedNote));
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showErrorDialogAndWait(
                Localization.lang("Failed to parse Bib(La)TeX"),
                String.join("\n", FieldWriter.checkBalancedBraces(unbalancedNote))
        );
        assertEquals(StandardEntryType.Article, entry.getType());
        assertEquals(Optional.of("originalKey"), entry.getCitationKey());
        assertEquals(Optional.of("Original author"), entry.getField(StandardField.AUTHOR));
        assertEquals(Optional.of("Original title"), entry.getField(StandardField.TITLE));
        assertEquals(Optional.empty(), entry.getField(StandardField.NOTE));
    }

    @Test
    void focusLossAndEntrySwitchShowErrorDialogOnlyOnce() {
        BibEntry firstEntry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("first")
                .withField(StandardField.TITLE, "First entry");
        BibEntry secondEntry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("second")
                .withField(StandardField.TITLE, "Second entry");

        doAnswer(_ -> {
            pane.requestFocus();
            sourceTab.currentEntryProperty().set(secondEntry);
            sourceTab.notifyAboutFocus(secondEntry);
            return null;
        }).when(dialogService).showErrorDialogAndWait(anyString(), anyString());

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(firstEntry);
            sourceTab.notifyAboutFocus(firstEntry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.requestFocus();
            sourceArea.clear();
            sourceArea.appendText("invalid bibtex");
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showErrorDialogAndWait(anyString(), anyString());
        assertEquals(Optional.of("First entry"), firstEntry.getField(StandardField.TITLE));
        assertEquals(Optional.of("Second entry"), secondEntry.getField(StandardField.TITLE));
    }

    @Test
    void multipleEntriesShowWarningOnceAndLeaveEntryUnchanged() {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("originalKey")
                .withField(StandardField.TITLE, "Original title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.requestFocus();
            sourceArea.clear();
            sourceArea.appendText("""
                    @Article{firstChanged,
                      title = {First changed}
                    }

                    @Book{secondEntry,
                      title = {Second entry}
                    }
                    """);
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showWarningDialogAndWait(
                Localization.lang("Problem with parsing entry"),
                Localization.lang("Parsing failed because more than one entry was found. Please check your BibTeX syntax.")
        );
        verifyNoMoreInteractions(dialogService);
        assertEquals(StandardEntryType.Article, entry.getType());
        assertEquals(Optional.of("originalKey"), entry.getCitationKey());
        assertEquals(Optional.of("Original title"), entry.getField(StandardField.TITLE));
    }

    @Test
    void fixingRejectedSourceAfterReturningToTabUpdatesEntryWithoutError() {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("originalKey")
                .withField(StandardField.TITLE, "Original title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.requestFocus();
            sourceArea.clear();
            sourceArea.appendText("invalid bibtex");
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showErrorDialogAndWait(anyString(), anyString());
        assertEquals(Optional.of("Original title"), entry.getField(StandardField.TITLE));

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.clear();
            sourceArea.appendText("""
                    @Article{fixedKey,
                      title = {Fixed title}
                    }
                    """);
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showErrorDialogAndWait(anyString(), anyString());
        assertEquals(Optional.of("fixedKey"), entry.getCitationKey());
        assertEquals(Optional.of("Fixed title"), entry.getField(StandardField.TITLE));
    }

    @Test
    void leavingSourceTabTwiceWithUnchangedInvalidSourceShowsErrorOnlyOnce() {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("originalKey")
                .withField(StandardField.TITLE, "Original title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.requestFocus();
            sourceArea.clear();
            sourceArea.appendText("invalid bibtex");
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> pane.getSelectionModel().select(sourceTab));
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.requestFocus();
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showErrorDialogAndWait(anyString(), anyString());
        verifyNoMoreInteractions(dialogService);
        assertEquals(Optional.of("originalKey"), entry.getCitationKey());
        assertEquals(Optional.of("Original title"), entry.getField(StandardField.TITLE));
    }

    @Test
    void savingTwiceWithUnchangedInvalidSourceShowsErrorEachTime() {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("originalKey")
                .withField(StandardField.TITLE, "Original title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.requestFocus();
            sourceArea.clear();
            sourceArea.appendText("invalid bibtex");

            // Avoid KeyCharacterCombination.match() which throws UnsupportedOperationException in JavaFX Headless Glass (JDK-8391883).
            doReturn(Optional.of(KeyBinding.SAVE_LIBRARY)).when(keyBindingRepository).mapToKeyBinding(any(KeyEvent.class));
            KeyEvent saveEvent = new KeyEvent(KeyEvent.KEY_PRESSED, "s", "S", KeyCode.S, false, true, false, false);
            Event.fireEvent(sourceArea, saveEvent);
            Event.fireEvent(sourceArea, saveEvent);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(2)).showErrorDialogAndWait(
                Localization.lang("Failed to parse Bib(La)TeX"),
                Localization.lang("No entries available")
        );
        assertEquals(Optional.of("originalKey"), entry.getCitationKey());
        assertEquals(Optional.of("Original title"), entry.getField(StandardField.TITLE));
    }

    @Test
    void switchingEntryWithInvalidSourceMentionsChangesWereDiscarded() {
        BibEntry firstEntry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("first")
                .withField(StandardField.TITLE, "First entry");
        BibEntry secondEntry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("second")
                .withField(StandardField.TITLE, "Second entry");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(firstEntry);
            sourceTab.notifyAboutFocus(firstEntry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.requestFocus();
            sourceArea.clear();
            sourceArea.appendText("invalid bibtex");

            sourceTab.currentEntryProperty().set(secondEntry);
            sourceTab.notifyAboutFocus(secondEntry);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showErrorDialogAndWait(
                eq(Localization.lang("Failed to parse Bib(La)TeX")),
                contains(Localization.lang("Your changes to the previous entry were discarded."))
        );
        assertEquals(Optional.of("first"), firstEntry.getCitationKey());
        assertEquals(Optional.of("First entry"), firstEntry.getField(StandardField.TITLE));
    }

    @Test
    void editingOtherFieldWithWhitespaceCitationKeyIsRejectedWithoutStrippingKey() {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("bad key")
                .withField(StandardField.TITLE, "Original title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            String editedSource = sourceArea.getText().replace("Original title", "Edited title");
            sourceArea.requestFocus();
            sourceArea.clear();
            sourceArea.appendText(editedSource);
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        verify(dialogService, times(1)).showErrorDialogAndWait(
                eq(Localization.lang("Failed to parse Bib(La)TeX")),
                anyString()
        );
        assertEquals(Optional.of("bad key"), entry.getCitationKey());
        assertEquals(Optional.of("Original title"), entry.getField(StandardField.TITLE));
    }

    @Test
    void undoingSourceEditRestoresPreviousCitationKey() {
        BibDatabaseContext database = new BibDatabaseContext();
        HeadlessGuiUndoManager undoManager = new HeadlessGuiUndoManager();
        when(stateManager.getActiveDatabase()).thenReturn(Optional.of(database));
        when(stateManager.getUndoManager(database)).thenReturn(undoManager);
        activeDatabase.set(Optional.of(database));

        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("oldKey")
                .withField(StandardField.TITLE, "Original title");

        JavaFxExtension.invokeAndWait(() -> {
            pane.getSelectionModel().select(sourceTab);
            sourceTab.currentEntryProperty().set(entry);
            sourceTab.notifyAboutFocus(entry);
        });
        JavaFxExtension.awaitEvents();

        JavaFxExtension.invokeAndWait(() -> {
            CodeArea sourceArea = (CodeArea) sourceTab.getContent();
            sourceArea.requestFocus();
            sourceArea.clear();
            sourceArea.appendText("""
                    @Article{newKey,
                      title = {Updated title}
                    }
                    """);
            pane.getSelectionModel().select(1);
        });
        JavaFxExtension.awaitEvents();

        assertEquals(Optional.of("newKey"), entry.getCitationKey());
        assertEquals(Optional.of("Updated title"), entry.getField(StandardField.TITLE));

        assertTrue(undoManager.undo().isPresent());

        assertEquals(Optional.of("oldKey"), entry.getCitationKey());
        assertEquals(Optional.of("Original title"), entry.getField(StandardField.TITLE));
    }
}
