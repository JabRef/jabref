package org.jabref.gui.preferences.preview;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javafx.beans.property.ListProperty;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import org.jabref.gui.DialogService;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.search.SearchTextField;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.gui.util.ViewModelListCellFactory;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.preview.BstPreviewLayout;
import org.jabref.logic.preview.PreviewLayout;
import org.jabref.logic.preview.TextBasedPreviewLayout;
import org.jabref.logic.util.StandardFileType;

import org.controlsfx.control.textfield.CustomTextField;
import org.jspecify.annotations.Nullable;

/// Picks the preview styles that the entry preview cycles through: the available styles on the
/// left, one tab per kind (CSL, customized, BST), and the selected ones in order on the right,
/// moved between the two by buttons, double click or drag and drop. Selecting a style in either
/// list shows it in the preview editor, through the view model.
///
/// A control of its own rather than settings of the form: the preferences tab places it in a
/// section as a whole.
final class PreviewStyleSelector extends HBox {

    /// One tab of the 'Available' panel: the list view showing the layouts of one type.
    private record AvailableList(Tab tab, ListView<PreviewLayout> listView, ListProperty<PreviewLayout> layouts) {
    }

    private final PreviewTabViewModel viewModel;
    private final DialogService dialogService;
    private final FilePreferences filePreferences;

    private final CustomTextField searchBox;
    private final ListView<PreviewLayout> cslListView = layoutListView();
    private final ListView<PreviewLayout> customizedListView = layoutListView();
    private final ListView<PreviewLayout> bstListView = layoutListView();
    private final ListView<PreviewLayout> chosenListView = layoutListView();
    private final TextField addCustomizedStyleNameField = new TextField();
    private final List<AvailableList> availableLists;
    private final TabPane availableTabPane;
    private final Button toRightButton = moveButton(IconTheme.JabRefIcons.LIST_MOVE_RIGHT, this::toRightButtonAction);
    private final Button toLeftButton = moveButton(IconTheme.JabRefIcons.LIST_MOVE_LEFT, this::toLeftButtonAction);
    private final Button sortUpButton = moveButton(IconTheme.JabRefIcons.LIST_MOVE_UP, this::sortUpButtonAction);
    private final Button sortDownButton = moveButton(IconTheme.JabRefIcons.LIST_MOVE_DOWN, this::sortDownButtonAction);

    private long lastKeyPressTime = System.currentTimeMillis();
    private String listSearchTerm = "";

    PreviewStyleSelector(PreviewTabViewModel viewModel,
                         DialogService dialogService,
                         FilePreferences filePreferences,
                         KeyBindingRepository keyBindingRepository) {
        super(4.0);
        this.viewModel = viewModel;
        this.dialogService = dialogService;
        this.filePreferences = filePreferences;

        // The search field JabRef's other filters use (e.g. the groups filter): clearable, cleared by the
        // "clear search" key binding.
        searchBox = SearchTextField.create(keyBindingRepository, IconTheme.JabRefIcons.FILTER);
        searchBox.setPromptText(Localization.lang("Filter"));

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
        VBox availableBox = new VBox(4.0, columnCaption(Localization.lang("Available")), searchBox, availableTabPane);
        HBox.setHgrow(availableBox, Priority.ALWAYS);

        VBox moveButtons = new VBox(4.0, toRightButton, toLeftButton);
        moveButtons.setAlignment(Pos.CENTER);

        // The chosen list starts level with the available lists, below their search box and tab row.
        Region chosenListOffset = new Region();
        chosenListOffset.minHeightProperty().bind(searchBox.heightProperty().add(4.0));
        VBox chosenBox = new VBox(4.0, columnCaption(Localization.lang("Selected")), chosenListOffset, chosenListView);
        HBox.setHgrow(chosenBox, Priority.ALWAYS);
        VBox.setVgrow(chosenListView, Priority.ALWAYS);

        VBox sortButtons = new VBox(4.0, sortUpButton, sortDownButton);
        sortButtons.setAlignment(Pos.CENTER);

        getChildren().addAll(availableBox, moveButtons, chosenBox, sortButtons);

        wire();
    }

    /// The list of the selected styles, which the view model validates: at least one style has to be chosen.
    ListView<PreviewLayout> chosenListView() {
        return chosenListView;
    }

    private void wire() {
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

        searchBox.textProperty().addListener((_, _, searchTerm) -> viewModel.setAvailableFilter(searchTerm));
    }

    private void wireAvailableListView(ListView<PreviewLayout> listView, ListProperty<PreviewLayout> listProperty) {
        wireListView(listView, listProperty, event -> dragDetectedInAvailable(listView, listProperty, event));
        listView.setOnMouseClicked(event -> {
            viewModel.availableSelectionModelProperty().setValue(listView.getSelectionModel());
            mouseClickedAvailable(event);
        });
    }

    /// Wires what all four list views share: drag and drop, jumping by typed keys, multiple selection, and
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
            listSearchTerm += keypressed.getCharacter().toLowerCase(Locale.ROOT);
        } else {
            listSearchTerm = keypressed.getCharacter().toLowerCase(Locale.ROOT);
        }

        lastKeyPressTime = System.currentTimeMillis();

        list.getItems().stream().filter(item -> item.getDisplayName().toLowerCase(Locale.ROOT).startsWith(listSearchTerm))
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

    private void toRightButtonAction() {
        viewModel.addToChosen();
        focusChosenOnLastRoutedLayout();
    }

    private void toLeftButtonAction() {
        viewModel.removeFromChosen();
        focusAvailableOnLastRoutedLayout();
    }

    private void sortUpButtonAction() {
        viewModel.selectedInChosenUp();
    }

    private void sortDownButtonAction() {
        viewModel.selectedInChosenDown();
    }

    private void addCustomizedStyleFromField() {
        viewModel.addCustomizedStyle();
        customizedListView.refresh();
    }

    private void selectBstFile() {
        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.BST)
                .withDefaultExtension(StandardFileType.BST)
                .withInitialDirectory(filePreferences.getWorkingDirectory())
                .build();

        dialogService.showFileOpenDialog(fileDialogConfiguration, getScene().getWindow()).ifPresent(viewModel::addBstStyle);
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

    private @Nullable ContextMenu createContextMenu(PreviewLayout layout) {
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

    private static VBox listWithActions(ListView<PreviewLayout> listView, HBox actionRow) {
        actionRow.setAlignment(Pos.CENTER_LEFT);
        VBox.setVgrow(listView, Priority.ALWAYS);
        return new VBox(5, listView, actionRow);
    }

    private static Button addButton(String tooltip, Runnable action) {
        Button button = new Button();
        button.setGraphic(IconTheme.JabRefIcons.ADD_NOBOX.getGraphicNode());
        button.getStyleClass().addAll("icon-button", "narrow");
        button.setTooltip(new Tooltip(tooltip));
        button.setOnAction(_ -> action.run());
        return button;
    }

    private static ListView<PreviewLayout> layoutListView() {
        ListView<PreviewLayout> listView = new ListView<>();
        listView.setMinHeight(150.0);
        listView.setPrefHeight(250.0);
        return listView;
    }

    private static Button moveButton(IconTheme.JabRefIcons icon, Runnable action) {
        Button button = new Button();
        button.setGraphic(icon.withSize(24).getGraphicNode());
        button.getStyleClass().add("icon-button");
        button.setPrefSize(40.0, 40.0);
        button.setOnAction(_ -> action.run());
        return button;
    }

    /// The caption above a column: plain bold text, as the section around the selector carries the heading.
    private static Label columnCaption(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("bold");
        return label;
    }

    private static Button rowActionButton(IconTheme.JabRefIcons icon, String tooltip) {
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
