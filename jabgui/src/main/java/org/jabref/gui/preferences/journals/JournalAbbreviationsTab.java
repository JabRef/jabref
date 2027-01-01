package org.jabref.gui.preferences.journals;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.collections.transformation.FilteredList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.gui.util.ValueTableCellFactory;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;

import com.tobiasdiez.easybind.EasyBind;
import org.controlsfx.control.textfield.CustomTextField;

/// Tab for managing journal abbreviation lists.
public class JournalAbbreviationsTab extends AbstractPreferenceTabView<JournalAbbreviationsTabViewModel> {

    private final TableView<AbbreviationViewModel> journalAbbreviationsTable = new TableView<>();
    private final TableColumn<AbbreviationViewModel, String> journalTableNameColumn = new TableColumn<>(Localization.lang("Full journal name"));
    private final CustomTextField searchBox = new CustomTextField();

    private final FilteredList<AbbreviationViewModel> filteredAbbreviations;

    private Timeline invalidateSearch;

    public JournalAbbreviationsTab(GuiPreferences preferences,
                                   DialogService dialogService,
                                   TaskExecutor taskExecutor,
                                   NativeDesktop nativeDesktop,
                                   JournalAbbreviationRepository abbreviationRepository) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        viewModel = new JournalAbbreviationsTabViewModel(
                preferences.getAbbreviationPreferences(),
                dialogService,
                taskExecutor,
                abbreviationRepository);
        filteredAbbreviations = new FilteredList<>(viewModel.abbreviationsProperty());

        buildView();
        setAnimations();
    }

    @Override
    public String getTabName() {
        return Localization.lang("Journal abbreviations");
    }

    private void buildView() {
        setContent(form()
                .section(Localization.lang("Journal lists"), lists -> lists
                        .table(buildJournalFilesTable())
                        .buttonRow(buildListButtons()))
                .section(Localization.lang("Abbreviations"), abbreviations -> abbreviations
                        .custom(buildFilter())
                        .table(buildAbbreviationsTable())
                        .buttonRow(buildAddAbbreviationButton()))
                .checkbox(Localization.lang("Use the field FJournal to store the full journal name for (un)abbreviations in the entry"), viewModel.useFJournalProperty())
                .build());
    }

    private TableView<AbbreviationsFileViewModel> buildJournalFilesTable() {
        TableView<AbbreviationsFileViewModel> journalFilesTable = new TableView<>();
        journalFilesTable.setEditable(true);
        journalFilesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        journalFilesTable.setPrefHeight(150.0);
        journalFilesTable.setMinHeight(100.0);
        journalFilesTable.setMaxHeight(200.0);
        journalFilesTable.setPlaceholder(new Label(Localization.lang("No abbreviation files loaded")));
        journalFilesTable.itemsProperty().bind(viewModel.journalFilesProperty());

        TableColumn<AbbreviationsFileViewModel, Boolean> enabledColumn = new TableColumn<>(Localization.lang("Enabled"));
        enabledColumn.setCellValueFactory(cellData -> cellData.getValue().enabledProperty());
        enabledColumn.setCellFactory(CheckBoxTableCell.forTableColumn(enabledColumn));
        enabledColumn.setMinWidth(90.0);
        enabledColumn.setMaxWidth(90.0);
        enabledColumn.setSortable(false);
        enabledColumn.setReorderable(false);

        TableColumn<AbbreviationsFileViewModel, String> listColumn = new TableColumn<>(Localization.lang("Journal lists"));
        listColumn.setCellValueFactory(cellData -> BindingsHelper.constantOf(cellData.getValue().getDisplayName()));
        new ValueTableCellFactory<AbbreviationsFileViewModel, String>()
                .withText(name -> name)
                .withTooltip((file, _) -> file.toString())
                .install(listColumn);
        listColumn.setEditable(false);
        listColumn.setSortable(false);
        listColumn.setReorderable(false);
        journalFilesTable.getColumns().add(enabledColumn);
        journalFilesTable.getColumns().add(listColumn);

        BindingsHelper.bindBidirectional(viewModel.currentFileProperty(), journalFilesTable.getSelectionModel().selectedItemProperty(),
                journalFilesTable.getSelectionModel()::select);
        return journalFilesTable;
    }

    private Button[] buildListButtons() {
        Button addList = toolButton(IconTheme.JabRefIcons.ADD_ABBREVIATION_LIST, Localization.lang("Add new list"), () -> viewModel.addNewFile(this.getContent().getScene().getWindow()));
        Button openList = toolButton(IconTheme.JabRefIcons.OPEN_ABBREVIATION_LIST, Localization.lang("Open existing list"), () -> viewModel.openFile(this.getContent().getScene().getWindow()));
        Button removeList = toolButton(IconTheme.JabRefIcons.REMOVE_ABBREVIATION_LIST, Localization.lang("Remove list"), viewModel::removeCurrentFile);
        removeList.disableProperty().bind(viewModel.isFileRemovableProperty().not());
        return new Button[] {addList, openList, removeList};
    }

    private Button toolButton(IconTheme.JabRefIcons icon, String tooltip, Runnable action) {
        Button button = new Button();
        button.getStyleClass().addAll(StyleClasses.NARROW_ICON_BUTTON);
        button.setGraphic(icon.getGraphicNode());
        Tooltip tip = new Tooltip(tooltip);
        tip.setAutoHide(true);
        button.setTooltip(tip);
        button.setOnAction(_ -> action.run());
        return button;
    }

    private Node buildFilter() {
        searchBox.setPromptText(Localization.lang("Filter"));
        searchBox.setLeft(IconTheme.JabRefIcons.SEARCH.getGraphicNode());
        searchBox.textProperty().addListener((_, _, searchTerm) ->
                filteredAbbreviations.setPredicate(abbreviation -> searchTerm.isEmpty() || abbreviation.containsCaseIndependent(searchTerm)));
        return searchBox;
    }

    private TableView<AbbreviationViewModel> buildAbbreviationsTable() {
        setUpTable();
        setBindings();
        return journalAbbreviationsTable;
    }

    private void setUpTable() {
        journalAbbreviationsTable.setEditable(true);
        journalAbbreviationsTable.getStyleClass().add("abbreviations-table");
        journalAbbreviationsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);

        journalTableNameColumn.setPrefWidth(400.0);
        journalTableNameColumn.setCellValueFactory(cellData -> cellData.getValue().nameProperty());
        journalTableNameColumn.setCellFactory(TextFieldTableCell.forTableColumn());

        TableColumn<AbbreviationViewModel, String> abbreviationColumn = new TableColumn<>(Localization.lang("Abbreviation name"));
        abbreviationColumn.setPrefWidth(200.0);
        abbreviationColumn.setCellValueFactory(cellData -> cellData.getValue().abbreviationProperty());
        abbreviationColumn.setCellFactory(TextFieldTableCell.forTableColumn());

        TableColumn<AbbreviationViewModel, String> shortestUniqueAbbreviationColumn = new TableColumn<>(Localization.lang("Shortest unique abbreviation"));
        shortestUniqueAbbreviationColumn.setPrefWidth(200.0);
        shortestUniqueAbbreviationColumn.setCellValueFactory(cellData -> cellData.getValue().shortestUniqueAbbreviationProperty());
        shortestUniqueAbbreviationColumn.setCellFactory(TextFieldTableCell.forTableColumn());

        TableColumn<AbbreviationViewModel, String> actionsColumn = new TableColumn<>();
        actionsColumn.setMinWidth(30.0);
        actionsColumn.setMaxWidth(30.0);
        actionsColumn.setPrefWidth(30.0);
        actionsColumn.setResizable(false);
        actionsColumn.setReorderable(false);
        actionsColumn.setCellValueFactory(cellData -> cellData.getValue().nameProperty());
        new ValueTableCellFactory<AbbreviationViewModel, String>()
                .withGraphic(_ -> IconTheme.JabRefIcons.DELETE_ENTRY.getGraphicNode())
                .withTooltip(name -> Localization.lang("Remove journal '%0'", name))
                .withDisableExpression(_ -> viewModel.isEditableAndRemovableProperty().not())
                .withVisibleExpression(_ -> viewModel.isEditableAndRemovableProperty())
                .withOnMouseClickedEvent(_ -> _ ->
                        viewModel.removeAbbreviation(journalAbbreviationsTable.getFocusModel().getFocusedItem()))
                .install(actionsColumn);

        journalAbbreviationsTable.getColumns().add(journalTableNameColumn);
        journalAbbreviationsTable.getColumns().add(abbreviationColumn);
        journalAbbreviationsTable.getColumns().add(shortestUniqueAbbreviationColumn);
        journalAbbreviationsTable.getColumns().add(actionsColumn);

        journalTableNameColumn.editableProperty().bind(viewModel.isAbbreviationEditableAndRemovable());
        abbreviationColumn.editableProperty().bind(viewModel.isAbbreviationEditableAndRemovable());
        shortestUniqueAbbreviationColumn.editableProperty().bind(viewModel.isAbbreviationEditableAndRemovable());

        Label loadingLabel = new Label(Localization.lang("Loading built in lists"));
        loadingLabel.setMaxHeight(30.0);
        loadingLabel.visibleProperty().bind(viewModel.isLoadingProperty());
        ProgressIndicator progressIndicator = new ProgressIndicator();
        progressIndicator.setMaxHeight(30.0);
        progressIndicator.setOpacity(0.4);
        progressIndicator.visibleProperty().bind(viewModel.isLoadingProperty());
        journalAbbreviationsTable.setPlaceholder(new StackPane(loadingLabel, progressIndicator));
    }

    private void setBindings() {
        journalAbbreviationsTable.setItems(filteredAbbreviations);

        EasyBind.subscribe(journalAbbreviationsTable.getSelectionModel().selectedItemProperty(), newValue ->
                viewModel.currentAbbreviationProperty().set(newValue));
        EasyBind.subscribe(viewModel.currentAbbreviationProperty(), newValue ->
                journalAbbreviationsTable.getSelectionModel().select(newValue));
    }

    private Button buildAddAbbreviationButton() {
        Button addAbbreviationButton = new Button(Localization.lang("Add abbreviation"));
        addAbbreviationButton.setGraphic(IconTheme.JabRefIcons.ADD_NOBOX.getGraphicNode());
        addAbbreviationButton.disableProperty().bind(viewModel.isEditableAndRemovableProperty().not());
        addAbbreviationButton.setOnAction(_ -> addAbbreviation());
        return addAbbreviationButton;
    }

    private void setAnimations() {
        invalidateSearch = new Timeline(
                new KeyFrame(Duration.seconds(0), _ -> searchBox.getStyleClass().add("flashing-danger")),
                new KeyFrame(Duration.seconds(0.25), new KeyValue(searchBox.textProperty(), "", Interpolator.DISCRETE)),
                new KeyFrame(Duration.seconds(0.25), _ -> addAbbreviationActions()),
                new KeyFrame(Duration.seconds(0.5), _ -> searchBox.getStyleClass().remove("flashing-danger"))
        );
    }

    private void addAbbreviation() {
        if (!searchBox.getText().isEmpty()) {
            invalidateSearch.play();
        } else {
            addAbbreviationActions();
        }
    }

    private void addAbbreviationActions() {
        viewModel.addAbbreviation();
        selectNewAbbreviation();
        editAbbreviation();
    }

    private void editAbbreviation() {
        journalAbbreviationsTable.edit(
                journalAbbreviationsTable.getSelectionModel().getSelectedIndex(),
                journalTableNameColumn);
    }

    private void selectNewAbbreviation() {
        int lastRow = viewModel.abbreviationsCountProperty().get() - 1;
        journalAbbreviationsTable.scrollTo(lastRow);
        journalAbbreviationsTable.getSelectionModel().select(lastRow);
        journalAbbreviationsTable.getFocusModel().focus(lastRow, journalTableNameColumn);
    }
}
