package org.jabref.gui.preferences.preview;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.AnchorPane;
import javafx.scene.layout.HBox;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.ActionFactory;
import org.jabref.gui.actions.SimpleCommand;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preview.PreviewViewer;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.TestEntry;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;

import com.tobiasdiez.easybind.EasyBind;
import jfx.incubator.scene.control.richtext.CodeArea;
import jfx.incubator.scene.control.richtext.LineEnding;
import jfx.incubator.scene.control.richtext.TextPos;

public class PreviewTab extends AbstractPreferenceTabView<PreviewTabViewModel> {

    private Label readOnlyLabel;
    private Button resetDefaultButton;
    private Tab previewTab;
    private CodeArea editArea;
    private boolean updatingEditArea;

    private final ContextMenu contextMenu = new ContextMenu();

    public PreviewTab(GuiPreferences preferences,
                      DialogService dialogService,
                      TaskExecutor taskExecutor,
                      NativeDesktop nativeDesktop,
                      StateManager stateManager,
                      JournalAbbreviationRepository abbreviationRepository,
                      BibEntryTypesManager entryTypesManager) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.viewModel = new PreviewTabViewModel(
                dialogService,
                preferences.getPreviewPreferences(),
                preferences.getLayoutFormatterPreferences(),
                taskExecutor,
                stateManager,
                abbreviationRepository,
                entryTypesManager);

        PreviewStyleSelector styleSelector = new PreviewStyleSelector(viewModel, dialogService, preferences.getFilePreferences(), preferences.getKeyBindingRepository());
        Node editorRegion = buildEditorRegion();

        setContent(form()
                .section(Localization.lang("General"), general -> general
                        .checkbox(Localization.lang("Show preview as a tab in entry editor"), viewModel.showAsExtraTabProperty())
                        .checkbox(Localization.lang("Show preview in entry table tooltip"), viewModel.showPreviewInEntryTableTooltip())
                        // Applies to every entry table tooltip, also the plain one shown while the preview is off.
                        .field(Localization.lang("Entry table tooltip duration in seconds (0 keeps it open)"), buildTooltipDurationSpinner())
                        .checkbox(Localization.lang("Download cover images"), viewModel.shouldDownloadCoversProperty()))
                .section(Localization.lang("Preview styles"), styles -> styles
                        .custom(styleSelector, selector -> selector
                                .validate(viewModel.chosenListValidationStatus(), styleSelector.chosenListView())))
                .section(Localization.lang("Preview"), preview -> preview
                        .custom(editorRegion))
                .build());

        wireEditor();
    }

    private Spinner<Integer> buildTooltipDurationSpinner() {
        Spinner<Integer> spinner = new Spinner<>(0, 300, viewModel.tooltipDurationProperty().get());
        spinner.getValueFactory().valueProperty().bindBidirectional(viewModel.tooltipDurationProperty().asObject());
        spinner.setMaxWidth(100);
        return spinner;
    }

    @Override
    public String getTabName() {
        return Localization.lang("Entry preview");
    }

    @Override
    public String getTitle() {
        return Localization.lang("Current Preview");
    }

    private Node buildEditorRegion() {
        previewTab = new Tab(Localization.lang("Preview"));
        previewTab.setClosable(false);

        editArea = new CodeArea();
        editArea.getModel().setLineEnding(LineEnding.LF);
        editArea.setLineNumbersEnabled(true);
        editArea.setSyntaxDecorator(new PreviewLayoutSyntaxDecorator());
        editArea.getStyleClass().add("padding-0");
        Tab editTab = new Tab(Localization.lang("Edit"), editArea);
        editTab.setClosable(false);

        TabPane tabPane = new TabPane(previewTab, editTab);
        tabPane.getStyleClass().add("preview-editor");
        tabPane.setPrefHeight(250.0);
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        AnchorPane.setTopAnchor(tabPane, 0.0);
        AnchorPane.setLeftAnchor(tabPane, 0.0);
        AnchorPane.setBottomAnchor(tabPane, 0.0);
        AnchorPane.setRightAnchor(tabPane, 0.0);

        readOnlyLabel = new Label(Localization.lang("Read only"));
        resetDefaultButton = new Button();
        resetDefaultButton.setGraphic(IconTheme.JabRefIcons.REFRESH.getGraphicNode());
        resetDefaultButton.getStyleClass().addAll(StyleClasses.NARROW_ICON_BUTTON);
        resetDefaultButton.setPrefSize(20.0, 20.0);
        resetDefaultButton.setTooltip(new Tooltip(Localization.lang("Reset to default")));
        resetDefaultButton.setOnAction(_ -> resetDefaultButtonAction());
        HBox topRight = new HBox(10, readOnlyLabel,
                resetDefaultButton);

        topRight.setAlignment(Pos.CENTER_RIGHT);
        AnchorPane.setTopAnchor(topRight, 2.0);
        AnchorPane.setRightAnchor(topRight, 5.0);

        return new AnchorPane(tabPane, topRight);
    }

    private class EditAction extends SimpleCommand {

        private final StandardActions command;

        public EditAction(StandardActions command) {
            this.command = command;
        }

        @Override
        public void execute() {
            if (editArea != null) {
                switch (command) {
                    case COPY ->
                            editArea.copy();
                    case CUT ->
                            editArea.cut();
                    case PASTE ->
                            editArea.paste();
                    case SELECT_ALL ->
                            editArea.selectAll();
                }
                editArea.requestFocus();
            }
        }
    }

    private void wireEditor() {
        ActionFactory factory = new ActionFactory();
        contextMenu.getItems().addAll(
                factory.createMenuItem(StandardActions.CUT, new EditAction(StandardActions.CUT)),
                factory.createMenuItem(StandardActions.COPY, new EditAction(StandardActions.COPY)),
                factory.createMenuItem(StandardActions.PASTE, new EditAction(StandardActions.PASTE)),
                factory.createMenuItem(StandardActions.SELECT_ALL, new EditAction(StandardActions.SELECT_ALL))
        );
        contextMenu.getItems().forEach(item -> item.setGraphic(null));
        contextMenu.getStyleClass().add("context-menu");

        PreviewViewer previewViewer = new PreviewViewer(dialogService, preferences, taskExecutor, nativeDesktop);
        previewViewer.setDatabaseContext(new BibDatabaseContext());
        previewViewer.setEntry(TestEntry.getTestEntry());
        EasyBind.subscribe(viewModel.selectedLayoutProperty(), previewViewer::setLayout);
        previewViewer.visibleProperty().bind(viewModel.selectedLayoutProperty().isNotNull());

        previewTab.setContent(previewViewer);

        editArea.setContextMenu(contextMenu);
        editArea.visibleProperty().bind(viewModel.selectedLayoutProperty().isNotNull());
        EasyBind.subscribe(viewModel.sourceTextProperty(), this::updateEditArea);
        editArea.getModel().addListener(change -> {
            if (change.isEdit() && !updatingEditArea) {
                viewModel.sourceTextProperty().setValue(editArea.getText());
                viewModel.refreshPreview();
            }
        });

        editArea.focusedProperty().addListener((_, _, newValue) -> {
            if (!newValue) {
                viewModel.refreshPreview();
            }
        });

        readOnlyLabel.visibleProperty().bind(viewModel.selectedIsEditableProperty().not());
        resetDefaultButton.disableProperty().bind(viewModel.selectedIsEditableProperty().not());
        contextMenu.getItems().getFirst().disableProperty().bind(viewModel.selectedIsEditableProperty().not());
        contextMenu.getItems().get(2).disableProperty().bind(viewModel.selectedIsEditableProperty().not());
        editArea.editableProperty().bind(viewModel.selectedIsEditableProperty());
    }

    private void updateEditArea(String text) {
        if (text.equals(editArea.getText())) {
            return;
        }
        updatingEditArea = true;
        try {
            editArea.setText(text);
            editArea.select(TextPos.ZERO);
        } finally {
            updatingEditArea = false;
        }
    }

    private void resetDefaultButtonAction() {
        viewModel.resetDefaultLayout();
    }
}
