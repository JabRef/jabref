package org.jabref.gui.mergeentries.multiwaymerge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Supplier;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.MapChangeListener;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import org.jabref.gui.mergeentries.DiffMode;
import org.jabref.gui.mergeentries.MergeGridView;
import org.jabref.gui.mergeentries.threewaymerge.cell.FieldNameCell;
import org.jabref.gui.mergeentries.threewaymerge.cell.FieldValueCell;
import org.jabref.gui.mergeentries.threewaymerge.cell.HeaderCell;
import org.jabref.gui.mergeentries.threewaymerge.cell.MergedFieldCell;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.BaseDialog;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.gui.util.ViewModelListCellFactory;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.importer.IdBasedFetcher;
import org.jabref.logic.importer.WebFetchers;
import org.jabref.logic.importer.fetcher.DoiFetcher;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.FieldTextMapper;
import org.jabref.model.entry.field.StandardField;

import com.airhacks.afterburner.views.ViewLoader;
import com.tobiasdiez.easybind.EasyBind;
import com.tobiasdiez.easybind.EasyObservableValue;
import com.tobiasdiez.easybind.Subscription;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MultiMergeEntriesView extends BaseDialog<BibEntry> {
    public static final int ACTIVE_COLUMNS_MINIMUM = 1;

    private static final Logger LOGGER = LoggerFactory.getLogger(MultiMergeEntriesView.class);

    @FXML private MergeGridView mergeGridView;
    @FXML private Label failedSuppliers;
    @FXML private ComboBox<DiffMode> diffMode;

    private final ToggleGroup headerToggleGroup = new ToggleGroup();
    private final Map<Field, FieldRow> fieldRows = new HashMap<>();

    private final MultiMergeEntriesViewModel viewModel;
    private final TaskExecutor taskExecutor;
    private final GuiPreferences preferences;

    public MultiMergeEntriesView(GuiPreferences preferences,
                                 TaskExecutor taskExecutor) {
        this.preferences = preferences;
        this.taskExecutor = taskExecutor;

        viewModel = new MultiMergeEntriesViewModel();

        ViewLoader.view(this)
                  .load()
                  .setAsDialogPane(this);

        ButtonType mergeEntries = new ButtonType(Localization.lang("Merge entries"), ButtonBar.ButtonData.OK_DONE);
        this.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL, mergeEntries);
        this.setResultConverter(viewModel::resultConverter);

        viewModel.entriesProperty().addListener((ListChangeListener<MultiMergeEntriesViewModel.EntrySource>) c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    for (MultiMergeEntriesViewModel.EntrySource entrySourceColumn : c.getAddedSubList()) {
                        addColumn(entrySourceColumn);
                    }
                }
            }
        });

        viewModel.mergedEntryProperty().get().getFieldsObservable().addListener((MapChangeListener<Field, String>) change -> {
            if (change.wasAdded() && !fieldRows.containsKey(change.getKey())) {
                Field newField = change.getKey();
                // UI rows are never removed even if a merged field gets cleared again. Therefore the next row index
                // must be based on the current UI row count instead of the current merged-entry field count.
                int nextRowIndex = fieldRows.size();
                FieldRow fieldRow = new FieldRow(newField, nextRowIndex);
                fieldRows.put(newField, fieldRow);
                addEmptyCellsForMissingSources(newField);
            }
        });
    }

    @FXML
    public void initialize() {
        failedSuppliers.managedProperty().bind(failedSuppliers.visibleProperty());
        failedSuppliers.visibleProperty().bind(failedSuppliers.textProperty().isNotEmpty());

        viewModel.failedSuppliersProperty().addListener((_, _, _) -> {
            failedSuppliers.setText(viewModel.failedSuppliersProperty().get().isEmpty() ? "" : Localization.lang(
                    "Could not extract Metadata from: %0",
                    String.join(", ", viewModel.failedSuppliersProperty())));
            int activeColumns = viewModel.entriesProperty().get().size() - viewModel.failedSuppliersProperty().get().size();
            if (activeColumns < ACTIVE_COLUMNS_MINIMUM) {
                // [impl->req~ux.auto-close.merge-entries~1]
                close();
            }
        });
        fillDiffModes();
    }

    private void fillDiffModes() {
        diffMode.setItems(FXCollections.observableList(List.of(
                DiffMode.PLAIN,
                DiffMode.WORD,
                DiffMode.CHARACTER)));
        new ViewModelListCellFactory<DiffMode>()
                .withText(DiffMode::getDisplayText)
                .install(diffMode);
        diffMode.setValue(preferences.getMergeDialogPreferences().getMergeDiffMode());
        EasyBind.subscribe(this.diffMode.valueProperty(), mode -> preferences.getMergeDialogPreferences().setMergeDiffMode(mode));
    }

    private void addColumn(MultiMergeEntriesViewModel.EntrySource entrySourceColumn) {
        ToggleButton header = generateEntryHeader(entrySourceColumn);
        header.getStyleClass().setAll(HeaderCell.DEFAULT_STYLE_CLASS, "padding-8");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setCursor(Cursor.HAND);
        header.setMaxHeight(Double.MAX_VALUE);
        header.setMaxWidth(Double.MAX_VALUE);
        header.setMinWidth(MergeGridView.ENTRY_COLUMN_MIN_WIDTH);
        HBox.setHgrow(header, Priority.ALWAYS);

        int sourceIndex = mergeGridView.addSourceColumn(header);
        setupSourceButtonAction(header, sourceIndex);

        if (!entrySourceColumn.isLoadingProperty().getValue()) {
            writeBibEntryToColumn(entrySourceColumn, sourceIndex);
        } else {
            header.setDisable(true);
            entrySourceColumn.isLoadingProperty().addListener((_, _, newValue) -> {
                if (!newValue && entrySourceColumn.entryProperty().get() != null) {
                    writeBibEntryToColumn(entrySourceColumn, sourceIndex);
                    header.setDisable(false);
                }
            });
        }
    }

    private ToggleButton generateEntryHeader(MultiMergeEntriesViewModel.EntrySource column) {
        ToggleButton header = new ToggleButton();
        header.setToggleGroup(headerToggleGroup);
        header.textProperty().bind(column.titleProperty());

        if (column.isLoadingProperty().getValue()) {
            ProgressIndicator progressIndicator = new ProgressIndicator(-1);
            progressIndicator.setPrefHeight(20);
            progressIndicator.setMinHeight(Control.USE_PREF_SIZE);
            progressIndicator.setMaxHeight(Control.USE_PREF_SIZE);
            header.setGraphic(progressIndicator);
            progressIndicator.visibleProperty().bind(column.isLoadingProperty());
        }

        column.isLoadingProperty().addListener((_, _, newValue) -> {
            if (!newValue) {
                header.setGraphic(null);
                if (column.entryProperty().get() == null) {
                    header.setMinWidth(0);
                    header.setMaxWidth(0);
                    header.setVisible(false);
                }
            }
        });

        return header;
    }

    /// Adds [FieldValueCell] instances for all fields that are set on this source entry.
    private void writeBibEntryToColumn(MultiMergeEntriesViewModel.EntrySource entrySourceColumn, int sourceIndex) {
        BibEntry entry = entrySourceColumn.entryProperty().get();
        if (entry == null) {
            return;
        }
        for (Map.Entry<Field, String> fieldEntry : entry.getFieldsObservable().entrySet()) {
            Field field = fieldEntry.getKey();
            FieldRow fieldRow = fieldRows.get(field);
            if (fieldRow != null) {
                FieldValueCell cell = createSourceCell(fieldEntry.getValue(), field, fieldRow);
                mergeGridView.setSourceCell(sourceIndex, fieldRow.rowIndex, cell);
            }
        }

        addEmptyCellsForMissingFields(entry, sourceIndex);
    }

    private void addEmptyCellsForMissingSources(Field field) {
        List<MultiMergeEntriesViewModel.EntrySource> sources = viewModel.entriesProperty().get();
        for (int sourceIndex = 0; sourceIndex < sources.size(); sourceIndex++) {
            BibEntry sourceEntry = sources.get(sourceIndex).entryProperty().get();
            if ((sourceEntry != null) && sourceEntry.getField(field).isEmpty()) {
                addEmptyCellIfMissing(field, sourceIndex);
            }
        }
    }

    private void addEmptyCellsForMissingFields(BibEntry entry, int sourceIndex) {
        for (Field field : fieldRows.keySet()) {
            if (entry.getField(field).isEmpty()) {
                addEmptyCellIfMissing(field, sourceIndex);
            }
        }
    }

    // [impl->req~ux.merge-entries.select-empty-field~1]
    private void addEmptyCellIfMissing(Field field, int sourceIndex) {
        UiTaskExecutor.runAndWaitInJavaFXThread(() -> {
            FieldRow fieldRow = fieldRows.get(field);
            if ((fieldRow == null) || (sourceIndex >= mergeGridView.getSourceColumnCount())) {
                return;
            }
            if (!mergeGridView.hasSourceCell(sourceIndex, fieldRow.rowIndex)) {
                FieldValueCell emptyCell = createSourceCell("", field, fieldRow);
                mergeGridView.setSourceCell(sourceIndex, fieldRow.rowIndex, emptyCell);
            }
        });
    }

    private FieldValueCell createSourceCell(String content, Field field, FieldRow row) {
        Runnable lookupDoi = field.equals(StandardField.DOI) && !content.isEmpty()
                             ? () -> fetchDoi(content)
                             : null;
        FieldValueCell cell = new FieldValueCell(content, row.rowIndex, lookupDoi);
        cell.setSingleLine(!isMultilineField(field));
        cell.installValueTooltip();
        cell.setToggleGroup(row.toggleGroup);

        Runnable updateDiff = () -> {
            String comparison = row.fieldBinding.get();
            DiffMode mode = diffMode.getValue();
            cell.showDiff(comparison == null ? "" : comparison, mode == null ? DiffMode.PLAIN : mode);
        };
        updateDiff.run();
        row.subscriptions.add(EasyBind.subscribe(row.fieldBinding, _ -> updateDiff.run()));
        row.subscriptions.add(EasyBind.subscribe(diffMode.valueProperty(), _ -> updateDiff.run()));

        // An empty cell is only added so the user can explicitly clear the merged field. Auto-selecting it
        // would clear the value that was just merged (rows are created as a reaction to that value being set).
        if (!content.isEmpty() && (row.toggleGroup.getSelectedToggle() == null)) {
            cell.setSelected(true);
        }
        return cell;
    }

    private void fetchDoi(String doi) {
        DoiFetcher doiFetcher = new DoiFetcher(preferences.getImportFormatPreferences());
        addSource(Localization.lang("From DOI"), () -> {
            try {
                return doiFetcher.performSearchById(doi).get();
            } catch (FetcherException | NoSuchElementException e) {
                LOGGER.warn("Failed to fetch BibEntry for DOI {}", doi, e);
                return null;
            }
        });
    }

    /// Set up the header button so that clicking it selects all source cells in that column.
    private void setupSourceButtonAction(ToggleButton sourceButton, int sourceIndex) {
        int gridColumn = sourceIndex + 1;
        sourceButton.selectedProperty().addListener((_, _, newValue) -> {
            if (newValue) {
                mergeGridView.getBodyGrid().getChildrenUnmodifiable().stream()
                             .filter(FieldValueCell.class::isInstance)
                             .filter(node -> Objects.equals(GridPane.getColumnIndex(node), gridColumn))
                             .map(FieldValueCell.class::cast)
                             .forEach(cell -> cell.setSelected(true));
                sourceButton.setSelected(true);
            }
        });
    }

    /// Checks if the Field can be multiline.
    private boolean isMultilineField(Field field) {
        if (field.equals(StandardField.DOI)) {
            return false;
        }
        return FieldFactory.isMultiLineField(field, preferences.getFieldPreferences().getNonWrappableFields());
    }

    private String normalizeForField(Field field, String value) {
        return isMultilineField(field) ? value : MergedFieldCell.normalizeLineBreaks(value);
    }

    private static boolean isNavigationKey(KeyCode code) {
        return switch (code) {
            case TAB,
                 SHIFT,
                 CONTROL,
                 ALT,
                 META,
                 UP,
                 DOWN,
                 LEFT,
                 RIGHT,
                 HOME,
                 END,
                 PAGE_UP,
                 PAGE_DOWN,
                 ESCAPE ->
                    true;
            default ->
                    false;
        };
    }

    public void addSource(String title, BibEntry entry) {
        viewModel.addSource(new MultiMergeEntriesViewModel.EntrySource(title, entry));
    }

    public void addSource(String title, Supplier<BibEntry> supplier) {
        viewModel.addSource(new MultiMergeEntriesViewModel.EntrySource(title, supplier, taskExecutor));
    }

    public void addFetchedColumn(String title, IdBasedFetcher fetcher, String id) {
        addSource(title, () -> {
            try {
                return fetcher.performSearchById(id).orElse(null);
            } catch (FetcherException e) {
                LOGGER.warn("Failed to fetch BibEntry for {} using {}", id, title, e);
                return null;
            }
        });
    }

    /// Starts automatic identifier fetching for the columns already added via [#addSource]. Must be called after
    /// all initial sources have been added, since it only considers the columns present at call time.
    public void enableAutomaticIdentifierFetching() {
        for (MultiMergeEntriesViewModel.EntrySource entrySourceColumn : List.copyOf(viewModel.entriesProperty())) {
            if (!entrySourceColumn.isLoadingProperty().getValue()) {
                triggerAutomaticIdentifierFetch(entrySourceColumn);
            } else {
                entrySourceColumn.isLoadingProperty().addListener(new ChangeListener<>() {
                    @Override
                    public void changed(ObservableValue<? extends Boolean> observable, Boolean oldValue, Boolean isLoading) {
                        if (!isLoading) {
                            entrySourceColumn.isLoadingProperty().removeListener(this);
                            triggerAutomaticIdentifierFetch(entrySourceColumn);
                        }
                    }
                });
            }
        }
    }

    private void triggerAutomaticIdentifierFetch(MultiMergeEntriesViewModel.EntrySource entrySourceColumn) {
        BibEntry entry = entrySourceColumn.entryProperty().get();
        if (entry == null) {
            return;
        }
        viewModel.findNewFetchableIdentifiers(entry).forEach((field, value) ->
                WebFetchers.getIdBasedFetcherForField(field, preferences.getImportFormatPreferences())
                           .ifPresent(fetcher -> addFetchedColumn(
                                   Localization.lang("From %0", FieldTextMapper.getDisplayName(field)), fetcher, value)));
    }

    private class FieldRow {

        public final ToggleGroup toggleGroup = new ToggleGroup();
        private final MergedFieldCell fieldEditorCell;
        private final int rowIndex;
        private final List<Subscription> subscriptions = new ArrayList<>();

        // Reference needs to be kept, since garbage collection would otherwise destroy the subscription.
        private EasyObservableValue<@Nullable String> fieldBinding;

        public FieldRow(Field field, int rowIndex) {
            this.rowIndex = rowIndex;
            boolean singleLine = !isMultilineField(field);
            fieldEditorCell = new MergedFieldCell("", rowIndex, singleLine);

            addRow(field, singleLine);

            fieldEditorCell.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (!isNavigationKey(event.getCode()) && !(singleLine && event.getCode() == KeyCode.ENTER)) {
                    toggleGroup.selectToggle(null);
                }
            });

            toggleGroup.selectedToggleProperty().addListener((_, _, newValue) -> {
                if (newValue == null) {
                    viewModel.setMergedFieldValue(field, null);
                } else if (newValue instanceof FieldValueCell selectedCell) {
                    viewModel.setMergedFieldValue(field, normalizeForField(field, selectedCell.getText()));
                    headerToggleGroup.selectToggle(null);
                }
            });
        }

        private void addRow(Field field, boolean singleLine) {
            fieldBinding = viewModel.mergedEntryProperty().get().getFieldBinding(field).asOrdinary();
            String initialValue = fieldBinding.get();
            if (initialValue != null && singleLine) {
                String normalized = MergedFieldCell.normalizeLineBreaks(initialValue);
                if (!normalized.equals(initialValue)) {
                    viewModel.setMergedFieldValue(field, normalized);
                }
            }

            BindingsHelper.bindBidirectional(
                    fieldEditorCell.textProperty(),
                    fieldBinding,
                    text -> fieldEditorCell.setText(text == null ? "" : normalizeForField(field, text)),
                    binding -> viewModel.setMergedFieldValue(field, binding == null ? null : normalizeForField(field, binding)));

            FieldNameCell fieldHeaderCell = new FieldNameCell(FieldTextMapper.getDisplayName(field), rowIndex);
            fieldHeaderCell.setAlignment(singleLine ? Pos.CENTER_LEFT : Pos.TOP_LEFT);

            mergeGridView.addFieldRow(rowIndex, fieldHeaderCell, fieldEditorCell, List.of());
        }
    }
}
