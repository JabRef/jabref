package org.jabref.gui.mergeentries.threewaymerge;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;

import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.mergeentries.MergeGridView;
import org.jabref.gui.mergeentries.threewaymerge.cell.HeaderCell;
import org.jabref.gui.mergeentries.threewaymerge.fieldsmerger.FieldMergerFactory;
import org.jabref.gui.mergeentries.threewaymerge.toolbar.ThreeWayMergeToolbar;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldProperty;

public class ThreeWayMergeView extends VBox {
    public static final int GRID_COLUMN_MIN_WIDTH = MergeGridView.ENTRY_COLUMN_MIN_WIDTH;

    public static final String LEFT_DEFAULT_HEADER = Localization.lang("Left Entry");
    public static final String RIGHT_DEFAULT_HEADER = Localization.lang("Right Entry");

    private final ThreeWayMergeToolbar toolbar;
    private final HeaderCell leftHeaderCell;
    private final HeaderCell rightHeaderCell;
    private final MergeGridView mergeGridView;

    private final ThreeWayMergeViewModel viewModel;
    private final List<FieldRowView> fieldRows = new ArrayList<>();

    private final GuiPreferences preferences;
    private final NativeDesktop nativeDesktop;
    private StateManager stateManager;

    private final FieldMergerFactory fieldMergerFactory;
    private final String keywordSeparator;

    public ThreeWayMergeView(BibEntry leftEntry, BibEntry rightEntry, String leftHeader, String rightHeader, GuiPreferences preferences, StateManager stateManager, NativeDesktop nativeDesktop) {
        this.preferences = preferences;
        this.nativeDesktop = nativeDesktop;
        this.stateManager = stateManager;

        viewModel = new ThreeWayMergeViewModel(
                safeClone(leftEntry, rightEntry),
                safeClone(rightEntry, leftEntry),
                leftHeader,
                rightHeader);
        Character separator = stateManager.getActiveDatabase()
                                          .map(databaseContext -> databaseContext.getKeywordSeparator(preferences.getBibEntryPreferences().getKeywordSeparator()))
                                          .orElse(preferences.getBibEntryPreferences().getKeywordSeparator());
        this.fieldMergerFactory = new FieldMergerFactory(separator);
        this.keywordSeparator = separator.toString();

        leftHeaderCell = new HeaderCell(leftHeader);
        rightHeaderCell = new HeaderCell(rightHeader);
        mergeGridView = new MergeGridView(new HeaderCell(""), new HeaderCell(Localization.lang("Merged entry")));
        mergeGridView.addSourceColumn(leftHeaderCell);
        mergeGridView.addSourceColumn(rightHeaderCell);
        mergeGridView.getScrollPane().setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        toolbar = new ThreeWayMergeToolbar();

        initializeMergeGridPane();
        initializeToolbar();

        this.setPrefHeight(Screen.getPrimary().getBounds().getHeight() * 0.76);
        this.setPrefWidth(Screen.getPrimary().getBounds().getWidth() * 0.97);

        getChildren().addAll(toolbar, mergeGridView);

        getStyleClass().add("three-way-merge");
    }

    public ThreeWayMergeView(BibEntry leftEntry, BibEntry rightEntry, GuiPreferences preferences, StateManager stateManager, NativeDesktop nativeDesktop) {
        this(leftEntry, rightEntry, LEFT_DEFAULT_HEADER, RIGHT_DEFAULT_HEADER, preferences, stateManager, nativeDesktop);
    }

    private void initializeToolbar() {
        toolbar.setOnSelectLeftEntryValuesButtonClicked(this::selectLeftEntryValues);
        toolbar.setOnSelectRightEntryValuesButtonClicked(this::selectRightEntryValues);

        toolbar.showDiffProperty().addListener(_ -> updateDiff());
        toolbar.diffViewProperty().addListener(_ -> updateDiff());
        toolbar.diffHighlightingMethodProperty().addListener(_ -> updateDiff());
        toolbar.hideEqualFieldsProperty().addListener(_ -> showOrHideEqualFields());

        updateDiff();
        showOrHideEqualFields();
    }

    private void showOrHideEqualFields() {
        for (int fieldIndex = 0; fieldIndex < fieldRows.size(); fieldIndex++) {
            FieldRowView row = fieldRows.get(fieldIndex);
            boolean shouldHide = toolbar.shouldHideEqualFields() && row.hasEqualLeftAndRightValues();
            mergeGridView.setRowVisible(fieldIndex, !shouldHide);
        }
    }

    private void updateDiff() {
        if (toolbar.shouldShowDiffs()) {
            for (FieldRowView row : fieldRows) {
                if ("Groups".equals(row.getFieldNameCell().getText()) && (row.getLeftValueCell().getText().contains(keywordSeparator) || row.getRightValueCell().getText().contains(keywordSeparator))) {
                    row.showDiff(new ShowDiffConfig(toolbar.getDiffView(), new GroupDiffMode(keywordSeparator)));
                } else {
                    row.showDiff(new ShowDiffConfig(toolbar.getDiffView(), toolbar.getDiffHighlightingMethod()));
                }
            }
        } else {
            fieldRows.forEach(FieldRowView::hideDiff);
        }
    }

    private void initializeMergeGridPane() {
        for (int fieldIndex = 0; fieldIndex < viewModel.numberOfVisibleFields(); fieldIndex++) {
            addRow(fieldIndex);
        }
    }

    private Field getFieldAtIndex(int index) {
        return viewModel.getVisibleFields().get(index);
    }

    private void addRow(int fieldIndex) {
        Field field = getFieldAtIndex(fieldIndex);

        FieldRowView fieldRow;
        if (field.getProperties().contains(FieldProperty.PERSON_NAMES)) {
            fieldRow = new PersonsNameFieldRowView(field, getLeftEntry(), getRightEntry(), getMergedEntry(), fieldMergerFactory, preferences, nativeDesktop, stateManager, fieldIndex);
        } else {
            fieldRow = new FieldRowView(field, getLeftEntry(), getRightEntry(), getMergedEntry(), fieldMergerFactory, preferences, nativeDesktop, stateManager, fieldIndex);
        }

        fieldRows.add(fieldIndex, fieldRow);

        mergeGridView.addFieldRow(
                fieldIndex,
                fieldRow.getFieldNameCell(),
                fieldRow.getMergedValueCell(),
                List.of(fieldRow.getLeftValueCell(), fieldRow.getRightValueCell()));
    }

    public BibEntry getMergedEntry() {
        return viewModel.getMergedEntry();
    }

    public void setLeftHeader(String leftHeader) {
        leftHeaderCell.setText(leftHeader);
    }

    public void setRightHeader(String rightHeader) {
        rightHeaderCell.setText(rightHeader);
    }

    public void selectLeftEntryValues() {
        fieldRows.forEach(FieldRowView::selectLeftValue);
    }

    public void selectRightEntryValues() {
        fieldRows.forEach(FieldRowView::selectRightValue);
    }

    public void showDiff(ShowDiffConfig diffConfig) {
        toolbar.setDiffView(diffConfig.diffView());
        toolbar.setDiffHighlightingMethod(diffConfig.diffHighlightingMethod());
        toolbar.setShowDiff(true);
    }

    public BibEntry getLeftEntry() {
        return viewModel.getLeftEntry();
    }

    public BibEntry getRightEntry() {
        return viewModel.getRightEntry();
    }

    public void saveConfiguration() {
        toolbar.saveToolbarConfiguration();
    }

    public void autoSelectBetterFields() {
        for (FieldRowView row : fieldRows) {
            row.autoSelectBetterValue();
        }
    }

    private static BibEntry safeClone(BibEntry primary, BibEntry peer) {
        if (primary != null) {
            return new BibEntry(primary);
        }
        BibEntry placeholder = peer != null && peer.getType() != null
                               ? new BibEntry(peer.getType())
                               : new BibEntry();
        if (peer != null) {
            peer.getCitationKey().ifPresent(placeholder::withCitationKey);
        }
        return placeholder;
    }
}
