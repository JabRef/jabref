package org.jabref.gui.preferences.preview;

import java.util.ArrayList;
import java.util.List;

import javafx.beans.property.ListProperty;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.AnchorPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import org.jabref.gui.StateManager;
import org.jabref.gui.actions.ActionFactory;
import org.jabref.gui.actions.SimpleCommand;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preview.PreviewViewer;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.gui.util.ViewModelListCellFactory;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.preview.BstPreviewLayout;
import org.jabref.logic.preview.PreviewLayout;
import org.jabref.logic.preview.TextBasedPreviewLayout;
import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.TestEntry;
import org.jabref.model.database.BibDatabaseContext;

import com.airhacks.afterburner.injection.Injector;
import com.tobiasdiez.easybind.EasyBind;
import jfx.incubator.scene.control.richtext.CodeArea;
import jfx.incubator.scene.control.richtext.LineEnding;
import jfx.incubator.scene.control.richtext.TextPos;
import org.controlsfx.control.textfield.CustomTextField;

public class PreviewTab extends AbstractPreferenceTabView<PreviewTabViewModel> {

    /// One tab of the 'Available' panel: the list view showing the layouts of one type.
    private record AvailableList(Tab tab, ListView<PreviewLayout> listView, ListProperty<PreviewLayout> layouts) {
    }

    // Controls of the custom available/chosen region, built in code and wired in wireControls().
    private ListView<PreviewLayout> cslListView;
    private ListView<PreviewLayout> customizedListView;
    private ListView<PreviewLayout> bstListView;
    private ListView<PreviewLayout> chosenListView;
    private TabPane availableTabPane;
    private List<AvailableList> availableLists;
    private Button toRightButton;
    private Button toLeftButton;
    private Button sortUpButton;
    private Button sortDownButton;
    private Label readOnlyLabel;
    private Button resetDefaultButton;
    private Tab previewTab;
    private CodeArea editArea;
    private boolean updatingEditArea;
    private CustomTextField searchBox;
    private TextField addCustomizedStyleNameField;

    private final StateManager stateManager;
    private final JournalAbbreviationRepository abbreviationRepository;

    private final ContextMenu contextMenu = new ContextMenu();
    private long lastKeyPressTime;
    private String listSearchTerm;

    public PreviewTab() {
        this.stateManager = Injector.instantiateModelOrService(StateManager.class);
        this.abbreviationRepository = Injector.instantiateModelOrService(JournalAbbreviationRepository.class);
        this.viewModel = new PreviewTabViewModel(
                dialogService,
                preferences.getPreviewPreferences(),
                preferences.getLayoutFormatterPreferences(),
                taskExecutor,
                stateManager,
                abbreviationRepository);
        this.lastKeyPressTime = System.currentTimeMillis();

        Node dualListRegion = buildDualListRegion();
        Node editorRegion = buildEditorRegion();

        setContent(form()
                .checkbox(Localization.lang("Show preview as a tab in entry editor"), viewModel.showAsExtraTabProperty())
                .checkbox(Localization.lang("Show preview in entry table tooltip"), viewModel.showPreviewInEntryTableTooltip())
                .stackedField(Localization.lang("Entry table tooltip duration in seconds (0 keeps it open)"), buildTooltipDurationSpinner())
                .checkbox(Localization.lang("Download cover images"), viewModel.shouldDownloadCoversProperty())
                .custom(dualListRegion, lists -> lists
                        .validate(viewModel.chosenListValidationStatus(), chosenListView))
                .custom(editorRegion)
                .build());

        wireControls();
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

    // region custom region construction (the `.custom(Node)` hatch)

    private Node buildDualListRegion() {
        searchBox = new CustomTextField();
        searchBox.setPromptText(Localization.lang("Filter"));

        cslListView = layoutListView();
        customizedListView = layoutListView();
        bstListView = layoutListView();

        addCustomizedStyleNameField = new TextField();
        addCustomizedStyleNameField.setPromptText(Localization.lang("Type new preview style name..."));
        addCustomizedStyleNameField.setOnAction(_ -> addCustomizedStyleFromField());
        Button addCustomizedStyleButton = addButton(Localization.lang("Add a new preview style"), this::addCustomizedStyleFromField);
        HBox addCustomizedStyleRow = new HBox(5, addCustomizedStyleNameField, addCustomizedStyleButton);
        HBox.setHgrow(addCustomizedStyleNameField, Priority.ALWAYS);

        Region addBstStyleSpacer = new Region();
        HBox.setHgrow(addBstStyleSpacer, Priority.ALWAYS);
        HBox addBstStyleRow = new HBox(5, addBstStyleSpacer, addButton(Localization.lang("Add BST file"), this::selectBstFile));

        // [impl->feat~entry-preview.tabs~1]
        availableLists = List.of(
                new AvailableList(new Tab(Localization.lang("CSL"), cslListView), cslListView, viewModel.cslListProperty()),
                new AvailableList(new Tab(Localization.lang("Customized"), listWithActions(customizedListView, addCustomizedStyleRow)), customizedListView, viewModel.customizedListProperty()),
                new AvailableList(new Tab(Localization.lang("BST"), listWithActions(bstListView, addBstStyleRow)), bstListView, viewModel.bstListProperty()));
        availableTabPane = new TabPane(availableLists.stream().map(AvailableList::tab).toArray(Tab[]::new));
        availableTabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        VBox.setVgrow(availableTabPane, Priority.ALWAYS);
        VBox availableBox = new VBox(4.0, sectionLabel(Localization.lang("Available")), searchBox, availableTabPane);
        HBox.setHgrow(availableBox, Priority.ALWAYS);

        toRightButton = moveButton(IconTheme.JabRefIcons.LIST_MOVE_RIGHT, this::toRightButtonAction);
        toLeftButton = moveButton(IconTheme.JabRefIcons.LIST_MOVE_LEFT, this::toLeftButtonAction);
        VBox moveButtons = new VBox(4.0, sectionLabel(""), spacer(24.0), toRightButton, toLeftButton);
        moveButtons.setAlignment(Pos.CENTER);

        chosenListView = layoutListView();
        VBox chosenBox = new VBox(4.0, sectionLabel(Localization.lang("Selected")), spacer(24.0), chosenListView);
        HBox.setHgrow(chosenBox, Priority.ALWAYS);
        VBox.setVgrow(chosenListView, Priority.ALWAYS);

        sortUpButton = moveButton(IconTheme.JabRefIcons.LIST_MOVE_UP, this::sortUpButtonAction);
        sortDownButton = moveButton(IconTheme.JabRefIcons.LIST_MOVE_DOWN, this::sortDownButtonAction);
        VBox sortButtons = new VBox(4.0, sectionLabel(""), spacer(24.0), sortUpButton, sortDownButton);
        sortButtons.setAlignment(Pos.CENTER);

        return new HBox(4.0, availableBox, moveButtons, chosenBox, sortButtons);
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

    private VBox listWithActions(ListView<PreviewLayout> listView, HBox actionRow) {
        actionRow.setAlignment(Pos.CENTER_LEFT);
        VBox.setVgrow(listView, Priority.ALWAYS);
        return new VBox(5, listView, actionRow);
    }

    private Button addButton(String tooltip, Runnable action) {
        Button button = new Button();
        button.setGraphic(IconTheme.JabRefIcons.ADD_NOBOX.getGraphicNode());
        button.getStyleClass().addAll("icon-button", "narrow");
        button.setTooltip(new Tooltip(tooltip));
        button.setOnAction(_ -> action.run());
        return button;
    }

    private ListView<PreviewLayout> layoutListView() {
        ListView<PreviewLayout> listView = new ListView<>();
        listView.setMinHeight(150.0);
        listView.setPrefHeight(250.0);
        return listView;
    }

    private Button moveButton(IconTheme.JabRefIcons icon, Runnable action) {
        Button button = new Button();
        button.setGraphic(icon.withSize(24).getGraphicNode());
        button.getStyleClass().add("icon-button");
        button.setPrefSize(40.0, 40.0);
        button.setOnAction(_ -> action.run());
        return button;
    }

    private Label sectionLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().addAll(StyleClasses.SECTION_HEADER);
        return label;
    }

    private Region spacer(double height) {
        Region region = new Region();
        region.setPrefHeight(height);
        return region;
    }

    // endregion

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

    private void selectBstFile() {
        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.BST)
                .withDefaultExtension(StandardFileType.BST)
                .withInitialDirectory(preferences.getFilePreferences().getWorkingDirectory())
                .build();

        dialogService.showFileOpenDialog(fileDialogConfiguration, this.getContent().getScene().getWindow()).ifPresent(bstFile -> viewModel.addBstStyle(bstFile));
    }

    private void wireControls() {
        searchBox.setPromptText(Localization.lang("Search..."));
        searchBox.setLeft(IconTheme.JabRefIcons.SEARCH.getGraphicNode());

        ActionFactory factory = new ActionFactory();
        contextMenu.getItems().addAll(
                factory.createMenuItem(StandardActions.CUT, new EditAction(StandardActions.CUT)),
                factory.createMenuItem(StandardActions.COPY, new EditAction(StandardActions.COPY)),
                factory.createMenuItem(StandardActions.PASTE, new EditAction(StandardActions.PASTE)),
                factory.createMenuItem(StandardActions.SELECT_ALL, new EditAction(StandardActions.SELECT_ALL))
        );
        contextMenu.getItems().forEach(item -> item.setGraphic(null));
        contextMenu.getStyleClass().add("context-menu");

        cslListView.setItems(viewModel.getFilteredCslLayouts());
        customizedListView.setItems(viewModel.getFilteredCustomizedLayouts());
        bstListView.setItems(viewModel.getFilteredBstLayouts());

        viewModel.availableSelectionModelProperty().setValue(cslListView.getSelectionModel());
        availableTabPane.getSelectionModel()
                        .selectedItemProperty()
                        .addListener((_, _, newTab) -> availableLists.stream()
                                                                     .filter(available -> available.tab() == newTab)
                                                                     .findFirst()
                                                                     .ifPresent(available -> {
                                                                         ListView<PreviewLayout> activeListView = available.listView();
                                                                         viewModel.availableSelectionModelProperty().setValue(activeListView.getSelectionModel());
                                                                         showSelectedLayoutOf(activeListView);
                                                                         focusRightButtonBinding();
                                                                     }));
        new ViewModelListCellFactory<PreviewLayout>()
                .withText(PreviewLayout::getDisplayName)
                .install(cslListView);
        customizedListView.setCellFactory(this::createUserStyleCell);
        bstListView.setCellFactory(this::createUserStyleCell);

        availableLists.forEach(available -> wireAvailableListView(available.listView(), available.layouts()));

        chosenListView.itemsProperty().bindBidirectional(viewModel.chosenListProperty());
        viewModel.chosenSelectionModelProperty().setValue(chosenListView.getSelectionModel());
        new ViewModelListCellFactory<PreviewLayout>()
                .withText(PreviewLayout::getDisplayName)
                .setOnDragDropped(this::dragDroppedInChosenCell)
                .withContextMenu(this::createContextMenu)
                .install(chosenListView);
        wireListView(chosenListView, viewModel.chosenListProperty(), this::dragDetectedInChosen);
        chosenListView.setOnMouseClicked(this::mouseClickedChosen);

        // [impl->feat~entry-preview.create-custom-style~1]
        viewModel.newCustomizedStyleNameProperty().bindBidirectional(addCustomizedStyleNameField.textProperty());
        toRightButton.disableProperty().bind(viewModel.availableSelectionModelProperty().getValue().selectedItemProperty().isNull());
        toLeftButton.disableProperty().bind(viewModel.chosenSelectionModelProperty().getValue().selectedItemProperty().isNull());
        sortUpButton.disableProperty().bind(viewModel.chosenSelectionModelProperty().getValue().selectedItemProperty().isNull());
        sortDownButton.disableProperty().bind(viewModel.chosenSelectionModelProperty().getValue().selectedItemProperty().isNull());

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

        searchBox.textProperty().addListener((_, _, searchTerm) -> viewModel.setAvailableFilter(searchTerm));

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

    private void wireAvailableListView(ListView<PreviewLayout> listView, ListProperty<PreviewLayout> listProperty) {
        wireListView(listView, listProperty, event -> dragDetectedInAvailable(listView, listProperty, event));
        listView.setOnMouseClicked(event -> {
            viewModel.availableSelectionModelProperty().setValue(listView.getSelectionModel());
            mouseClickedAvailable(event);
        });
    }

    /// Wires what all three list views share: drag and drop, jumping by typed keys, multiple selection, and
    /// showing the selected layout in the editor.
    private void wireListView(ListView<PreviewLayout> listView, ListProperty<PreviewLayout> listProperty, EventHandler<MouseEvent> onDragDetected) {
        listView.setOnDragOver(event -> viewModel.dragOver(listProperty, event));
        listView.setOnDragDetected(onDragDetected);
        listView.setOnDragDropped(event -> dragDropped(listProperty, event));
        listView.setOnKeyTyped(event -> jumpToSearchKey(listView, event));
        listView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        listView.getSelectionModel().selectedItemProperty().addListener((_, _, newValue) -> viewModel.setPreviewLayout(newValue));
        // Each list keeps its own selection and the editor only follows selection changes. Re-entering a list whose
        // item is still selected changes nothing, so the editor would stay bound to the layout picked in another list.
        listView.focusedProperty().addListener((_, _, focused) -> {
            if (focused) {
                showSelectedLayoutOf(listView);
            }
        });
    }

    /// This is called, if a user starts typing some characters into the keyboard with focus on one ListView. The
    /// ListView will scroll to the next cell with the name of the PreviewLayout fitting those characters.
    ///
    /// @param list       The ListView currently focused
    /// @param keypressed The pressed character
    private void jumpToSearchKey(ListView<PreviewLayout> list, KeyEvent keypressed) {
        if (keypressed.getCharacter() == null) {
            return;
        }

        if ((System.currentTimeMillis() - lastKeyPressTime) < 1000) {
            listSearchTerm += keypressed.getCharacter().toLowerCase();
        } else {
            listSearchTerm = keypressed.getCharacter().toLowerCase();
        }

        lastKeyPressTime = System.currentTimeMillis();

        list.getItems().stream().filter(item -> item.getDisplayName().toLowerCase().startsWith(listSearchTerm))
            .findFirst().ifPresent(list::scrollTo);
    }

    private void dragDetectedInAvailable(ListView<PreviewLayout> sourceListView, ListProperty<PreviewLayout> sourceListProperty, MouseEvent event) {
        List<PreviewLayout> selectedLayouts = new ArrayList<>(viewModel.availableSelectionModelProperty().getValue().getSelectedItems());
        if (!selectedLayouts.isEmpty()) {
            Dragboard dragboard = sourceListView.startDragAndDrop(TransferMode.MOVE);
            viewModel.dragDetected(sourceListProperty, viewModel.availableSelectionModelProperty(), selectedLayouts, dragboard);
        }
        event.consume();
    }

    private void dragDetectedInChosen(MouseEvent event) {
        List<PreviewLayout> selectedLayouts = new ArrayList<>(viewModel.chosenSelectionModelProperty().getValue().getSelectedItems());
        if (!selectedLayouts.isEmpty()) {
            Dragboard dragboard = chosenListView.startDragAndDrop(TransferMode.MOVE);
            viewModel.dragDetected(viewModel.chosenListProperty(), viewModel.chosenSelectionModelProperty(), selectedLayouts, dragboard);
        }
        event.consume();
    }

    private void dragDropped(ListProperty<PreviewLayout> targetList, DragEvent event) {
        boolean success = viewModel.dragDropped(targetList, event.getDragboard());
        event.setDropCompleted(success);
        if (success) {
            if (targetList == viewModel.chosenListProperty()) {
                focusChosenOnLastRoutedLayout();
            } else {
                focusAvailableOnLastRoutedLayout();
            }
        }
        event.consume();
    }

    private void dragDroppedInChosenCell(PreviewLayout targetLayout, DragEvent event) {
        boolean success = viewModel.dragDroppedInChosenCell(targetLayout, event.getDragboard());
        event.setDropCompleted(success);
        if (success && !chosenListView.getSelectionModel().isEmpty()) {
            chosenListView.scrollTo(chosenListView.getSelectionModel().getSelectedIndex());
            chosenListView.requestFocus();
        }
        event.consume();
    }

    public void toRightButtonAction() {
        viewModel.addToChosen();
        focusChosenOnLastRoutedLayout();
    }

    public void toLeftButtonAction() {
        viewModel.removeFromChosen();
        focusAvailableOnLastRoutedLayout();
    }

    public void sortUpButtonAction() {
        viewModel.selectedInChosenUp();
    }

    public void sortDownButtonAction() {
        viewModel.selectedInChosenDown();
    }

    public void resetDefaultButtonAction() {
        viewModel.resetDefaultLayout();
    }

    private void addCustomizedStyleFromField() {
        viewModel.addCustomizedStyle();
        customizedListView.refresh();
    }

    private void mouseClickedAvailable(MouseEvent event) {
        if (event.getClickCount() == 2) {
            viewModel.addToChosen();
            focusChosenOnLastRoutedLayout();
            event.consume();
        }
    }

    private void mouseClickedChosen(MouseEvent event) {
        if (event.getClickCount() == 2) {
            viewModel.removeFromChosen();
            focusAvailableOnLastRoutedLayout();
            event.consume();
        }
    }

    private ContextMenu createContextMenu(PreviewLayout layout) {
        if (layout instanceof BstPreviewLayout) {
            ContextMenu menu = new ContextMenu();
            MenuItem deleteItem = new MenuItem(Localization.lang("Remove"));
            deleteItem.setOnAction(_ -> viewModel.removeStyle(layout));
            menu.getItems().add(deleteItem);
            return menu;
        }
        return null;
    }

    private void showSelectedLayoutOf(ListView<PreviewLayout> listView) {
        PreviewLayout selected = listView.getSelectionModel().getSelectedItem();
        if (selected != null && selected != viewModel.selectedLayoutProperty().getValue()) {
            viewModel.setPreviewLayout(selected);
        }
    }

    private void focusRightButtonBinding() {
        toRightButton.disableProperty().unbind();
        toRightButton.disableProperty().bind(viewModel.availableSelectionModelProperty()
                                                      .getValue()
                                                      .selectedItemProperty()
                                                      .isNull());
    }

    private void focusAvailableOnLastRoutedLayout() {
        PreviewLayout lastLayout = viewModel.lastRoutedLayoutProperty().getValue();
        if (lastLayout != null) {
            ListProperty<PreviewLayout> destination = viewModel.destinationFor(lastLayout);
            availableLists.stream()
                          .filter(available -> available.layouts() == destination)
                          .findFirst()
                          .ifPresent(available -> {
                              availableTabPane.getSelectionModel().select(available.tab());

                              viewModel.availableSelectionModelProperty().getValue().clearSelection();
                              viewModel.availableSelectionModelProperty().getValue().select(lastLayout);

                              available.listView().scrollTo(lastLayout);
                              available.listView().requestFocus();
                          });
        }
    }

    private void focusChosenOnLastRoutedLayout() {
        PreviewLayout lastLayout = viewModel.lastRoutedLayoutProperty().getValue();
        if (lastLayout != null) {
            viewModel.chosenSelectionModelProperty().getValue().clearSelection();
            viewModel.chosenSelectionModelProperty().getValue().select(lastLayout);
            chosenListView.scrollTo(lastLayout);
            chosenListView.requestFocus();
        }
    }

    /// Row for user-added styles (customized and BST): shows rename and delete buttons on hover.
    private ListCell<PreviewLayout> createUserStyleCell(ListView<PreviewLayout> listView) {
        return new ListCell<>() {
            private final Label nameLabel = new Label();
            private final TextField editField = new TextField();
            private final Button editButton = rowActionButton(IconTheme.JabRefIcons.EDIT, Localization.lang("Rename"));

            private final Button deleteButton = rowActionButton(IconTheme.JabRefIcons.DELETE_ENTRY, Localization.lang("Remove"));
            private final HBox actions = new HBox(2, editButton, deleteButton);
            private final HBox content;
            private boolean renaming = false;

            {
                Region spacer = new Region();
                HBox.setHgrow(spacer, Priority.ALWAYS);
                content = new HBox(5, nameLabel, spacer, actions);
                content.setAlignment(Pos.CENTER_LEFT);

                actions.visibleProperty().bind(hoverProperty().and(emptyProperty().not()));
                actions.managedProperty().bind(actions.visibleProperty());

                editButton.setOnAction(_ -> startRename());
                deleteButton.setOnAction(_ -> {
                    if (getItem() != null) {
                        viewModel.removeStyle(getItem());
                    }
                });

                editField.setOnAction(_ -> commitRename());
                editField.setOnKeyPressed(event -> {
                    if (event.getCode() == KeyCode.ESCAPE) {
                        cancelRename();
                    }
                });
                editField.focusedProperty().addListener((_, _, focused) -> {
                    if (!focused && renaming) {
                        commitRename();
                    }
                });
            }

            private void startRename() {
                if (getItem() == null) {
                    return;
                }
                renaming = true;
                editField.setText(getItem().getDisplayName());
                content.getChildren().set(0, editField);
                editField.requestFocus();
                editField.selectAll();
            }

            private void cancelRename() {
                renaming = false;
                content.getChildren().set(0, nameLabel);
            }

            private void commitRename() {
                if (!renaming) {
                    return;
                }
                PreviewLayout item = getItem();
                String newName = editField.getText();
                cancelRename();
                if (item != null) {
                    viewModel.renameStyle(newName, item);
                    listView.refresh();
                }
            }

            @Override
            protected void updateItem(PreviewLayout layout, boolean empty) {
                super.updateItem(layout, empty);
                // A recycled cell may be reassigned to a different row mid-rename; don't let a stale edit commit.
                if (renaming) {
                    cancelRename();
                }
                if (empty || layout == null) {
                    setGraphic(null);
                    return;
                }
                nameLabel.setText(layout.getDisplayName());
                // Only text-based styles have an editable name; BST styles are named after their file
                boolean renamable = layout instanceof TextBasedPreviewLayout;
                editButton.setVisible(renamable);
                editButton.setManaged(renamable);
                setGraphic(content);
            }
        };
    }

    private Button rowActionButton(IconTheme.JabRefIcons icon, String tooltip) {
        Button button = new Button();
        button.setGraphic(icon.getGraphicNode());
        button.getStyleClass().addAll("icon-button", "narrow");
        button.setTooltip(new Tooltip(tooltip));
        button.setPrefWidth(15);
        button.setPrefHeight(15);
        button.setMinSize(15, 15);
        return button;
    }
}
