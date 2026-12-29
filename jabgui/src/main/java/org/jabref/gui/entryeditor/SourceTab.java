package org.jabref.gui.entryeditor;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.collections.ObservableList;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.ActionFactory;
import org.jabref.gui.actions.SimpleCommand;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.bibtexhighlighter.BibTeXCodeArea;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.keyboard.CodeAreaKeyBindings;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.search.SearchType;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.bibtex.BibEntryWriter;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.bibtex.FieldWriter;
import org.jabref.logic.exporter.BibWriter;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.fileformat.BibtexParser;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.Field;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableChangeType;
import org.jabref.model.undo.UndoableFieldChange;
import org.jabref.model.util.FileUpdateMonitor;

import com.tobiasdiez.easybind.EasyBind;
import com.tobiasdiez.easybind.Subscription;
import io.github.kusoroadeolu.veneer.BibTeXSyntaxHighlighter;
import jfx.incubator.scene.control.richtext.SyntaxDecorator;
import jfx.incubator.scene.control.richtext.TextPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SourceTab extends EntryEditorTab {

    private static final Logger LOGGER = LoggerFactory.getLogger(SourceTab.class);
    private final FieldPreferences fieldPreferences;
    private final InvalidationListener entryTypeListener = _ -> updateCodeArea();
    private final InvalidationListener entryFieldsListener = _ -> updateCodeArea();
    private final Subscription activeDatabaseSubscription;
    private final Subscription searchQuerySubscription;
    private final Subscription selectedSubscription;
    private final ImportFormatPreferences importFormatPreferences;
    private final FileUpdateMonitor fileMonitor;
    private final DialogService dialogService;
    private final BibEntryTypesManager entryTypesManager;
    private final KeyBindingRepository keyBindingRepository;
    private final StateManager stateManager;
    private BibTeXCodeArea codeArea;
    private BibEntry previousEntry;
    private String lastRenderedSource = "";
    private Optional<String> lastRejectedSource = Optional.empty();
    private boolean isStoringSource;
    private final BibTeXSyntaxHighlighter bibTeXSyntaxHighlighter;

    public SourceTab(
            FieldPreferences fieldPreferences,
            ImportFormatPreferences importFormatPreferences,
            FileUpdateMonitor fileMonitor,
            DialogService dialogService,
            BibEntryTypesManager entryTypesManager,
            KeyBindingRepository keyBindingRepository,
            StateManager stateManager,
            BibTeXSyntaxHighlighter bibTeXSyntaxHighlighter) {
        this.stateManager = stateManager;
        this.bibTeXSyntaxHighlighter = bibTeXSyntaxHighlighter;
        this.setGraphic(IconTheme.JabRefIcons.SOURCE.getGraphicNode());
        this.fieldPreferences = fieldPreferences;
        this.importFormatPreferences = importFormatPreferences;
        this.fileMonitor = fileMonitor;
        this.dialogService = dialogService;
        this.entryTypesManager = entryTypesManager;
        this.keyBindingRepository = keyBindingRepository;

        activeDatabaseSubscription = EasyBind.subscribe(stateManager.activeDatabaseProperty(), database -> database.ifPresentOrElse(context -> {
            BibDatabaseMode mode = context.getMode();
            this.setText(Localization.lang("%0 source", mode.getFormattedName()));
            this.setTooltip(new Tooltip(Localization.lang("Show/edit %0 source", mode.getFormattedName())));
        }, () -> {
            this.setText(Localization.lang("Source"));
            this.setTooltip(new Tooltip(Localization.lang("Show/edit source")));
        }));
        searchQuerySubscription = EasyBind.subscribe(stateManager.activeSearchQuery(SearchType.NORMAL_SEARCH), _ -> Platform.runLater(this::refreshCodeAreaDecorator));
        selectedSubscription = EasyBind.listen(selectedProperty(), (_, wasSelected, isSelected) -> {
            if (wasSelected && !isSelected) {
                storeVisibleSource(false);
            }
        });
    }

    private void refreshCodeAreaDecorator() {
        if (codeArea == null) {
            return;
        }
        SyntaxDecorator currentDecorator = codeArea.getSyntaxDecorator();
        codeArea.setSyntaxDecorator(null);
        codeArea.setSyntaxDecorator(currentDecorator);
    }

    /// Serializes the entry and associates its field positions with the exact source sent to the editor.
    private String getSourceString(BibEntry entry, BibDatabaseMode type, FieldPreferences fieldPreferences) throws IOException {
        try (StringWriter writer = new StringWriter()) {
            BibWriter bibWriter = new BibWriter(writer, "\n"); // JavaFX works with LF only
            FieldWriter fieldWriter = new FieldWriter(fieldPreferences);
            BibEntryWriter bibEntryWriter = new BibEntryWriter(fieldWriter, entryTypesManager);
            bibEntryWriter.write(entry, bibWriter, type, true);
            String source = writer.toString();
            codeArea.setSourceFieldPositions(source, bibEntryWriter.getFieldPositions());
            return source;
        }
    }

    private void setupSourceEditor() {
        codeArea = new BibTeXCodeArea(stateManager, bibTeXSyntaxHighlighter);
        codeArea.setOnInputMethodTextChanged(event -> {
            String committed = event.getCommitted();
            if (!committed.isEmpty()) {
                TextPos caretPos = codeArea.getCaretPosition();
                codeArea.getModel().replace(null, caretPos, caretPos, committed);
            }
        });

        codeArea.addEventFilter(KeyEvent.KEY_PRESSED, event -> CodeAreaKeyBindings.call(codeArea, event, keyBindingRepository));
        codeArea.addEventFilter(KeyEvent.KEY_PRESSED, this::listenForSaveKeybinding);

        ActionFactory factory = new ActionFactory();
        ContextMenu contextMenu = new ContextMenu();
        contextMenu.getItems().addAll(
                factory.createMenuItem(StandardActions.CUT, new EditAction(StandardActions.CUT)),
                factory.createMenuItem(StandardActions.COPY, new EditAction(StandardActions.COPY)),
                factory.createMenuItem(StandardActions.PASTE, new EditAction(StandardActions.PASTE)),
                factory.createMenuItem(StandardActions.SELECT_ALL, new EditAction(StandardActions.SELECT_ALL))
        );

        contextMenu.getStyleClass().add("context-menu");
        codeArea.setContextMenu(contextMenu);

        codeArea.focusedProperty().addListener((_, _, onFocus) -> {
            if (!onFocus) {
                Scene scene = codeArea.getScene();
                Window window = scene == null ? null : scene.getWindow();
                if (window != null && !window.isFocused()) {
                    return;
                }
                storeVisibleSource(false);
            }
        });

        this.setContent(codeArea);
    }

    private void updateCodeArea() {
        UiTaskExecutor.runAndWaitInJavaFXThread(() -> {
            if (codeArea == null) {
                setupSourceEditor();
            }

            if (previousEntry == null) {
                codeArea.setEditable(false);
                codeArea.replaceText(TextPos.ZERO, codeArea.getDocumentEnd(), "");
                lastRenderedSource = "";
                lastRejectedSource = Optional.empty();
                return;
            }

            BibDatabaseMode mode = stateManager.getActiveDatabase().map(BibDatabaseContext::getMode)
                                               .orElse(BibDatabaseMode.BIBLATEX);
            try {
                // [impl->req~entry-editor.source-tab.atomic-replacement~1]
                codeArea.replaceText(TextPos.ZERO, codeArea.getDocumentEnd(),
                        getSourceString(previousEntry, mode, fieldPreferences));
                codeArea.setEditable(true);
                Platform.runLater(this::refreshCodeAreaDecorator);
            } catch (IOException ex) {
                codeArea.setEditable(false);
                codeArea.replaceText(TextPos.ZERO, codeArea.getDocumentEnd(), ex.getMessage() + "\n\n" +
                        Localization.lang("Correct the entry, and reopen editor to display/edit source."));
                LOGGER.debug("Incorrect entry", ex);
            }
            lastRenderedSource = codeArea.getText();
            lastRejectedSource = Optional.empty();
        });
    }

    @Override
    protected void bindToEntry(BibEntry entry) {
        if (previousEntry != null) {
            removeEntryListeners(previousEntry);
            storeVisibleSource(false, true);
        }
        this.previousEntry = entry;

        updateCodeArea();

        entry.typeProperty().addListener(entryTypeListener);
        entry.getFieldsObservable().addListener(entryFieldsListener);
    }

    @Override
    protected void dispose() {
        if (previousEntry != null) {
            removeEntryListeners(previousEntry);
            previousEntry = null;
        }
        activeDatabaseSubscription.unsubscribe();
        searchQuerySubscription.unsubscribe();
        selectedSubscription.unsubscribe();
    }

    private void removeEntryListeners(BibEntry entry) {
        entry.typeProperty().removeListener(entryTypeListener);
        entry.getFieldsObservable().removeListener(entryFieldsListener);
    }

    private void storeVisibleSource(boolean isExplicitSave) {
        storeVisibleSource(isExplicitSave, false);
    }

    // [impl->req~entry-editor.source-tab.atomic-replacement~1] — keep the visible source paired with the entry it was rendered from even while selection changes are still settling
    private void storeVisibleSource(boolean isExplicitSave, boolean isSwitchingEntry) {
        if (codeArea == null || !codeArea.isEditable() || isStoringSource) {
            return;
        }

        String currentText = codeArea.getText();
        if (currentText.equals(lastRenderedSource)
                || (!isExplicitSave && Optional.of(currentText).equals(lastRejectedSource))) {
            return;
        }

        isStoringSource = true;
        try {
            storeSource(previousEntry, currentText, isSwitchingEntry);
        } finally {
            isStoringSource = false;
        }
    }

    private void showParseError(String invalidSource, String message, boolean isSwitchingEntry) {
        lastRejectedSource = Optional.of(invalidSource);
        String fullMessage = isSwitchingEntry
                             ? message + "\n\n" + Localization.lang("Your changes to the previous entry were discarded.")
                             : message;
        dialogService.showErrorDialogAndWait(Localization.lang("Failed to parse Bib(La)TeX"), fullMessage);
    }

    private List<String> collectBraceErrors(BibEntry existingEntry, BibEntry parsedEntry) {
        List<String> braceErrors = new ArrayList<>();
        for (Map.Entry<Field, String> field : parsedEntry.getFieldMap().entrySet()) {
            String newValue = field.getValue();
            if (!Optional.of(newValue).equals(existingEntry.getField(field.getKey()))) {
                braceErrors.addAll(FieldWriter.checkBalancedBraces(newValue));
            }
        }
        return braceErrors;
    }

    private void storeSource(BibEntry outOfFocusEntry, String text, boolean isSwitchingEntry) {
        if (outOfFocusEntry == null) {
            return;
        }
        if (StringUtil.isBlank(text)) {
            showParseError(text, Localization.lang("No entries available"), isSwitchingEntry);
            return;
        }

        BibtexParser bibtexParser = new BibtexParser(importFormatPreferences, fileMonitor);
        ParserResult parserResult;
        try {
            parserResult = bibtexParser.parse(Reader.of(text));
        } catch (IOException ex) {
            LOGGER.debug("Incorrect source", ex);
            String errorMessage = Optional.ofNullable(ex.getLocalizedMessage())
                                          .filter(message -> !message.isBlank())
                                          .orElseGet(ex::toString);
            showParseError(text, errorMessage, isSwitchingEntry);
            return;
        }
        BibDatabase database = parserResult.getDatabase();

        if (database.getEntryCount() > 1) {
            LOGGER.error("More than one entry found.");
            lastRejectedSource = Optional.of(text);
            String message = Localization.lang("Parsing failed because more than one entry was found. Please check your BibTeX syntax.");
            if (isSwitchingEntry) {
                message = message + "\n\n" + Localization.lang("Your changes to the previous entry were discarded.");
            }
            // We use the error dialog as the notification is hidden
            dialogService.showWarningDialogAndWait(
                    Localization.lang("Problem with parsing entry"),
                    message
            );
            return;
        }

        if (!database.hasEntries()) {
            if (parserResult.hasWarnings()) {
                LOGGER.warn("Could not store entry: {}", parserResult.warnings());
                showParseError(text, parserResult.getErrorMessage(), isSwitchingEntry);
                return;
            } else {
                LOGGER.warn("No entries found.");
                showParseError(text, Localization.lang("No entries available"), isSwitchingEntry);
                return;
            }
        }

        if (parserResult.hasWarnings()) {
            LOGGER.warn("Failed to parse Bib(La)TeX: {}", parserResult.warnings());
            showParseError(text, parserResult.getErrorMessage(), isSwitchingEntry);
            return;
        }

        BibEntry newEntry = database.getEntries().getFirst();
        List<String> braceErrors = collectBraceErrors(outOfFocusEntry, newEntry);
        if (!braceErrors.isEmpty()) {
            showParseError(text, String.join("\n", braceErrors), isSwitchingEntry);
            return;
        }

        CompoundEdit compound = new CompoundEdit(Localization.lang("source edit"));
        newEntry.getCitationKey()
                .ifPresentOrElse(
                        key -> compound.addEdit(outOfFocusEntry.setCitationKey(key)),
                        () -> compound.addEdit(outOfFocusEntry.clearCitationKey()));

        // First, remove fields that the user has removed.
        for (Map.Entry<Field, String> field : outOfFocusEntry.getFieldMap().entrySet()) {
            Field fieldName = field.getKey();
            String fieldValue = field.getValue();

            if (!newEntry.hasField(fieldName)) {
                compound.applyEdit(new UndoableFieldChange(outOfFocusEntry, fieldName, fieldValue, ""));
            }
        }

        // Then set all fields that have been set by the user.
        for (Map.Entry<Field, String> field : newEntry.getFieldMap().entrySet()) {
            Field fieldName = field.getKey();
            String oldValue = outOfFocusEntry.getField(fieldName).orElse("");
            String newValue = field.getValue();
            if (!oldValue.equals(newValue)) {
                compound.applyEdit(new UndoableFieldChange(outOfFocusEntry, fieldName, oldValue, newValue));
            }
        }

        // See if the user has changed the entry type:
        if (!Objects.equals(newEntry.getType(), outOfFocusEntry.getType())) {
            compound.applyEdit(new UndoableChangeType(outOfFocusEntry, outOfFocusEntry.getType(), newEntry.getType()));
        }
        stateManager.getActiveDatabase().ifPresent(databaseContext ->
                stateManager.getUndoManager(databaseContext).addEdit(compound.toChangeSet()));

        ObservableList<BibEntry> selectedEntries = stateManager.getSelectedEntries();
        if (selectedEntries == null || selectedEntries.isEmpty()) {
            stateManager.activeTabProperty().get().ifPresent(libraryTab ->
                    libraryTab.getMainTable().clearAndSelect(outOfFocusEntry)
            );
        }

        lastRenderedSource = codeArea.getText();
        lastRejectedSource = Optional.empty();
    }

    private void listenForSaveKeybinding(KeyEvent event) {
        keyBindingRepository.mapToKeyBinding(event).ifPresent(binding -> {
            switch (binding) {
                case SAVE_LIBRARY,
                     SAVE_ALL,
                     SAVE_LIBRARY_AS ->
                        storeVisibleSource(true);
            }
        });
    }

    private class EditAction extends SimpleCommand {

        private final StandardActions command;

        public EditAction(StandardActions command) {
            this.command = command;
        }

        @Override
        public void execute() {
            switch (command) {
                case COPY ->
                        codeArea.copy();
                case CUT ->
                        codeArea.cut();
                case PASTE ->
                        codeArea.paste();
                case SELECT_ALL ->
                        codeArea.selectAll();
            }
            codeArea.requestFocus();
        }
    }
}
