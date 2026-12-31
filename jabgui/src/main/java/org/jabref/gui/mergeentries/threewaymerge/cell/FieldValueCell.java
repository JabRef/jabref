package org.jabref.gui.mergeentries.threewaymerge.cell;

import java.util.List;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import org.jabref.gui.StateManager;
import org.jabref.gui.actions.ActionFactory;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.mergeentries.DiffMode;
import org.jabref.gui.mergeentries.multiwaymerge.DiffHighlighting;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffTextArea;
import org.jabref.gui.util.ControlHelper;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.URLUtil;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.entry.identifier.DOI;

import com.tobiasdiez.easybind.EasyBind;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import org.jspecify.annotations.Nullable;
import org.kordamp.ikonli.javafx.FontIcon;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;

/// A readonly, selectable field cell that contains the value of some field.
public class FieldValueCell extends ThreeWayMergeCell implements Toggle {
    public static final String DEFAULT_STYLE_CLASS = "merge-field-value";
    public static final String SELECTION_BOX_STYLE_CLASS = "selection-box";

    private static final PseudoClass SELECTED_PSEUDO_CLASS = PseudoClass.getPseudoClass("selected");

    private final @Nullable NativeDesktop nativeDesktop;
    private final @Nullable StateManager stateManager;
    private final @Nullable Runnable onLookupDoi;

    private final ActionFactory factory = new ActionFactory();

    private final DiffTextArea label = new DiffTextArea();
    private final HBox labelBox = new HBox(label);

    private final HBox selectionBox = new HBox();
    private final HBox actionsContainer = new HBox();
    private final FieldValueCellViewModel viewModel;
    private boolean customDiffActive;

    public FieldValueCell(String text, int rowIndex, NativeDesktop nativeDesktop, StateManager stateManager) {
        this(text, rowIndex, nativeDesktop, stateManager, null);
    }

    public FieldValueCell(String text, int rowIndex, @Nullable Runnable onLookupDoi) {
        this(text, rowIndex, null, null, onLookupDoi);
    }

    public FieldValueCell(String text, int rowIndex, @Nullable NativeDesktop nativeDesktop, @Nullable StateManager stateManager, @Nullable Runnable onLookupDoi) {
        super(text, rowIndex);

        this.nativeDesktop = nativeDesktop;
        this.stateManager = stateManager;
        this.onLookupDoi = onLookupDoi;
        this.viewModel = new FieldValueCellViewModel(text);

        EasyBind.listen(viewModel.selectedProperty(), (_, _, isSelected) -> {
            pseudoClassStateChanged(SELECTED_PSEUDO_CLASS, isSelected);
            ToggleGroup group = getToggleGroup();
            if (isSelected && group != null && group.getSelectedToggle() != FieldValueCell.this) {
                group.selectToggle(FieldValueCell.this);
            }
        });

        viewModel.fieldValueProperty().bind(textProperty());

        initialize();
    }

    private void initialize() {
        getStyleClass().add(DEFAULT_STYLE_CLASS);
        initializeLabel();
        initializeSelectionBox();
        initializeActions();
        setOnMouseClicked(_ -> {
            if (!isDisabled()) {
                setSelected(true);
            }
        });

        if (actionsContainer.getChildren().isEmpty()) {
            selectionBox.getChildren().add(labelBox);
        } else {
            selectionBox.getChildren().addAll(labelBox, actionsContainer);
        }
        getChildren().setAll(selectionBox);
    }

    private void initializeLabel() {
        label.setBackground(Background.fill(Color.TRANSPARENT));
        EasyBind.subscribe(textProperty(), newText -> {
            if (!customDiffActive) {
                label.setText(newText);
            }
        });
        label.setUseContentHeight(true);
        label.setWrapText(true);
        label.setCursor(Cursor.HAND);

        preventTextSelectionViaMouseEvents();

        HBox.setHgrow(label, Priority.ALWAYS);
    }

    private void initializeActions() {
        if (nativeDesktop != null) {
            actionsContainer.getChildren().add(createOpenLinkButton());
        }
        if (stateManager != null) {
            actionsContainer.getChildren().add(createCopyButton());
        }
        if (onLookupDoi != null) {
            actionsContainer.getChildren().add(createLookupDoiButton(onLookupDoi));
        }
        actionsContainer.setAlignment(Pos.TOP_CENTER);
        actionsContainer.setPrefWidth(28);
    }

    private void initializeSelectionBox() {
        selectionBox.getStyleClass().add(SELECTION_BOX_STYLE_CLASS);
        HBox.setHgrow(selectionBox, Priority.ALWAYS);

        HBox.setHgrow(labelBox, Priority.ALWAYS);
        labelBox.setPadding(new Insets(8));
        labelBox.setCursor(Cursor.HAND);
    }

    private Button createCopyButton() {
        FontIcon copyIcon = FontIcon.of(MaterialDesignC.CONTENT_COPY);
        copyIcon.getStyleClass().add("action-icon");

        Button copyButton = factory.createIconButton(() -> Localization.lang("Copy"), new CopyFieldValueCommand(getText(), stateManager));
        copyButton.setGraphic(copyIcon);
        copyButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        copyButton.setMaxHeight(Double.MAX_VALUE);
        copyButton.visibleProperty().bind(textProperty().isEmpty().not());

        return copyButton;
    }

    public Button createOpenLinkButton() {
        Node openLinkIcon = IconTheme.JabRefIcons.OPEN_LINK.getGraphicNode();
        openLinkIcon.getStyleClass().add("action-icon");

        Button openLinkButton = factory.createIconButton(() -> Localization.lang("Open Link"), new OpenExternalLinkAction(getText(), nativeDesktop));
        openLinkButton.setGraphic(openLinkIcon);
        openLinkButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        openLinkButton.setMaxHeight(Double.MAX_VALUE);

        openLinkButton.visibleProperty().bind(EasyBind.map(textProperty(), input -> StringUtil.isNotBlank(input) && (URLUtil.isURL(input) || DOI.isValid(input))));

        return openLinkButton;
    }

    private Button createLookupDoiButton(Runnable lookupAction) {
        Button doiButton = ControlHelper.iconButton(IconTheme.JabRefIcons.LOOKUP_IDENTIFIER);
        doiButton.getGraphic().getStyleClass().add("action-icon");
        doiButton.setMaxHeight(Double.MAX_VALUE);
        doiButton.setOnAction(_ -> {
            doiButton.setDisable(true);
            lookupAction.run();
        });
        return doiButton;
    }

    /// Configures vertical alignment for single-line vs. multi-line fields while keeping wrapping enabled.
    public void setSingleLine(boolean singleLine) {
        label.setWrapText(true);
        Pos alignment = singleLine ? Pos.CENTER_LEFT : Pos.TOP_LEFT;
        setAlignment(alignment);
        labelBox.setAlignment(alignment);
        actionsContainer.setAlignment(singleLine ? Pos.CENTER : Pos.TOP_CENTER);
    }

    /// Installs a wrapped tooltip displaying the full cell value.
    public void installValueTooltip() {
        String text = getText();
        if (text.isEmpty()) {
            return;
        }
        Tooltip tooltip = new Tooltip(text);
        tooltip.setWrapText(true);
        tooltip.prefWidthProperty().bind(widthProperty());
        tooltip.setTextAlignment(TextAlignment.LEFT);
        Tooltip.install(selectionBox, tooltip);
    }

    /// Highlights differences in this cell relative to `comparison` using the shared [DiffHighlighting] engine.
    public void showDiff(String comparison, DiffMode diffMode) {
        String fullText = getText();
        customDiffActive = true;
        if (fullText.isEmpty() || comparison.equals(fullText) || diffMode == DiffMode.PLAIN) {
            label.setText(fullText);
            return;
        }
        String separator = diffMode == DiffMode.WORD ? " " : "";
        List<DiffHighlighting.DiffSegment> segments = DiffHighlighting.computeDiffSegments(comparison, fullText, separator);
        label.clear();
        for (DiffHighlighting.DiffSegment segment : segments) {
            StyleAttributeMap style = switch (segment.kind()) {
                case UNCHANGED ->
                        StyleAttributeMap.EMPTY;
                case ADDED ->
                        DiffTextArea.ADDITION;
                case REMOVED ->
                        DiffTextArea.DELETION;
                case CHANGED ->
                        DiffTextArea.UPDATED;
            };
            label.appendText(segment.text(), style);
        }
    }

    private void preventTextSelectionViaMouseEvents() {
        label.addEventFilter(MouseEvent.ANY, e -> {
            if ((e.getEventType() == MouseEvent.MOUSE_DRAGGED) ||
                    (e.getEventType() == MouseEvent.DRAG_DETECTED) ||
                    (e.getEventType() == MouseEvent.MOUSE_ENTERED)) {
                e.consume();
            } else if (e.getEventType() == MouseEvent.MOUSE_PRESSED) {
                if (e.getClickCount() > 1) {
                    e.consume();
                }
            }
        });
    }

    @Override
    public ToggleGroup getToggleGroup() {
        return viewModel.getToggleGroup();
    }

    @Override
    public void setToggleGroup(ToggleGroup toggleGroup) {
        viewModel.setToggleGroup(toggleGroup);
    }

    @Override
    public ObjectProperty<ToggleGroup> toggleGroupProperty() {
        return viewModel.toggleGroupProperty();
    }

    @Override
    public boolean isSelected() {
        return viewModel.isSelected();
    }

    @Override
    public void setSelected(boolean selected) {
        viewModel.setSelected(selected);
    }

    @Override
    public BooleanProperty selectedProperty() {
        return viewModel.selectedProperty();
    }

    public DiffTextArea getDiffTextArea() {
        return label;
    }
}
