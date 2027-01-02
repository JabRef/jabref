package org.jabref.gui.entryeditor.citationrelationtab;

import java.io.IOException;
import java.io.StringWriter;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitMenuButton;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;

import org.jabref.gui.DialogService;
import org.jabref.gui.DragAndDropDataFormats;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.bibtexhighlighter.BibTeXCodeArea;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.entryeditor.EntryEditorPreferences;
import org.jabref.gui.entryeditor.EntryEditorTab;
import org.jabref.gui.entryeditor.EntryEditorTabModel;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.maintable.MainTableTooltip;
import org.jabref.gui.mergeentries.threewaymerge.EntriesMergeResult;
import org.jabref.gui.mergeentries.threewaymerge.MergeEntriesDialog;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.ControlHelper;
import org.jabref.gui.util.NoSelectionModel;
import org.jabref.gui.util.URLs;
import org.jabref.gui.util.ViewModelListCellFactory;
import org.jabref.logic.bibtex.BibEntryWriter;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.bibtex.FieldWriter;
import org.jabref.logic.citation.SearchCitationsRelationsService;
import org.jabref.logic.database.DuplicateCheck;
import org.jabref.logic.exporter.BibWriter;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.importer.fetcher.citation.CitationFetcher;
import org.jabref.logic.importer.fetcher.citation.CitationFetcherType;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.os.OS;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.identifier.DOI;
import org.jabref.model.sciteTallies.TalliesResponse;
import org.jabref.model.undo.UndoableInsertEntries;
import org.jabref.model.undo.UndoableRemoveEntries;
import org.jabref.model.util.FileUpdateMonitor;

import com.tobiasdiez.easybind.EasyBind;
import io.github.kusoroadeolu.veneer.BibTeXSyntaxHighlighter;
import org.controlsfx.control.CheckListView;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// GUI for tab displaying an articles citation relations in two lists based on the currently selected BibEntry
public class CitationRelationsTab extends EntryEditorTab {

    private static final Logger LOGGER = LoggerFactory.getLogger(CitationRelationsTab.class);

    private final DialogService dialogService;
    private final GuiPreferences preferences;
    private final TaskExecutor taskExecutor;
    private final NativeDesktop nativeDesktop;
    private final SearchCitationsRelationsService searchCitationsRelationsService;
    private final CitationsRelationsTabViewModel citationsRelationsTabViewModel;
    private final DuplicateCheck duplicateCheck;
    private final BibEntryTypesManager entryTypesManager;
    private final BibTeXSyntaxHighlighter bibTeXSyntaxHighlighter;
    private final StateManager stateManager;

    private final ProgressIndicator progressIndicator;
    private final GridPane sciteResultsPane;
    private final EntryEditorPreferences entryEditorPreferences;
    private final MainTableTooltip previewTooltip;
    private ComboBox<CitationFetcherType> fetcherCombo;
    private final SplitMenuButton importButton;
    private final MenuItem otherActionMenuItem;
    private @Nullable CitationComponents currentCitingComponents;
    private @Nullable CitationComponents currentCitedByComponents;
    private Optional<DOI> lastSearchedDoi = Optional.empty();

    private boolean shouldClearSelectionOnDrop = false;

    public CitationRelationsTab(DialogService dialogService,
                                StateManager stateManager,
                                FileUpdateMonitor fileUpdateMonitor,
                                GuiPreferences preferences,
                                TaskExecutor taskExecutor,
                                BibEntryTypesManager bibEntryTypesManager,
                                SearchCitationsRelationsService searchCitationsRelationsService,
                                BibTeXSyntaxHighlighter bibTeXSyntaxHighlighter,
                                NativeDesktop nativeDesktop) {
        this.dialogService = dialogService;
        this.preferences = preferences;
        this.bibTeXSyntaxHighlighter = bibTeXSyntaxHighlighter;
        this.taskExecutor = taskExecutor;
        this.nativeDesktop = nativeDesktop;
        this.stateManager = stateManager;
        setText(EntryEditorTabModel.BuiltIn.CITATION_INFORMATION.displayName());
        setTooltip(new Tooltip(Localization.lang("Show articles related by citation")));
        setId("citation-relations-tab");

        this.entryTypesManager = bibEntryTypesManager;
        this.duplicateCheck = new DuplicateCheck(entryTypesManager);
        this.searchCitationsRelationsService = searchCitationsRelationsService;

        this.citationsRelationsTabViewModel = new CitationsRelationsTabViewModel(
                preferences,
                stateManager,
                dialogService,
                fileUpdateMonitor,
                taskExecutor,
                nativeDesktop
        );

        EasyBind.subscribe(citationsRelationsTabViewModel.lastImportedEntryProperty(), entry -> {
            if (entry != null) { // on load, the entry is null
                stateManager.activeTabProperty().get().ifPresent(tab -> tab.showAndEdit(entry));
            }
        });

        this.progressIndicator = new ProgressIndicator();
        this.sciteResultsPane = new GridPane();
        setSciteResultsPane();

        this.entryEditorPreferences = preferences.getEntryEditorPreferences();

        this.previewTooltip = new MainTableTooltip(dialogService, preferences, taskExecutor, nativeDesktop);
        // Close the preview automatically when the user clicks somewhere outside of it.
        this.previewTooltip.setAutoHide(true);

        this.otherActionMenuItem = new MenuItem();
        this.importButton = new SplitMenuButton(otherActionMenuItem);
        importButton.setDisable(true);
        // The main button runs the action that was used last, the menu offers the other one
        importButton.setOnAction(_ -> runImportAction(entryEditorPreferences.shouldReviewCitationsBeforeAdding()));
        otherActionMenuItem.setOnAction(_ -> {
            boolean reviewBeforeAdding = !entryEditorPreferences.shouldReviewCitationsBeforeAdding();
            entryEditorPreferences.setReviewCitationsBeforeAdding(reviewBeforeAdding);
            runImportAction(reviewBeforeAdding);
        });
        EasyBind.subscribe(entryEditorPreferences.reviewCitationsBeforeAddingProperty(), this::updateImportButton);
        importButton.getStyleClass().add("citation-import-button");
        // Before the menu is placed: make the button wide enough for the menu text,
        // so the button does not change its width (and position) after the menu opened.
        importButton.setOnShowing(_ -> {
            String buttonText = importButton.getText();
            importButton.setText(otherActionMenuItem.getText());
            importButton.applyCss();
            double neededWidth = importButton.prefWidth(-1);
            importButton.setText(buttonText);
            importButton.setMinWidth(neededWidth);
            if (importButton.getParent() != null) {
                importButton.getParent().layout();
            }
        });
        // After the menu opened: give the visible menu box the same width as the button
        importButton.setOnShown(_ -> {
            ContextMenu popup = otherActionMenuItem.getParentPopup();
            if (popup == null || !(popup.getSkin().getNode() instanceof Region menuContent)) {
                return;
            }
            if (!popup.getStyleClass().contains("citation-import-menu")) {
                popup.getStyleClass().add("citation-import-menu");
            }
            menuContent.setMinWidth(importButton.getWidth());
        });

        initFetcherCombo();
    }

    /// Shows the action that was used last on the main button and the other action in the dropdown menu.
    private void updateImportButton(boolean reviewBeforeAdding) {
        if (reviewBeforeAdding) {
            importButton.setText(Localization.lang("Review and add selected entry(s) one by one"));
            importButton.setGraphic(IconTheme.JabRefIcons.EDIT_ENTRY.getGraphicNode());
            otherActionMenuItem.setText(Localization.lang("Add selected entry(s) to library"));
            otherActionMenuItem.setGraphic(IconTheme.JabRefIcons.ADD_ENTRY.getGraphicNode());
        } else {
            importButton.setText(Localization.lang("Add selected entry(s) to library"));
            importButton.setGraphic(IconTheme.JabRefIcons.ADD_ENTRY.getGraphicNode());
            otherActionMenuItem.setText(Localization.lang("Review and add selected entry(s) one by one"));
            otherActionMenuItem.setGraphic(IconTheme.JabRefIcons.EDIT_ENTRY.getGraphicNode());
        }
    }

    private void runImportAction(boolean reviewBeforeAdding) {
        if (reviewBeforeAdding) {
            reviewCheckedEntries();
        } else {
            importCheckedEntries();
        }
    }

    private void setSciteResultsPane() {
        progressIndicator.setMaxSize(100, 100);
        sciteResultsPane.add(progressIndicator, 0, 0);

        ColumnConstraints column = new ColumnConstraints();
        column.setPercentWidth(100);
        column.setHalignment(HPos.CENTER);

        sciteResultsPane.getColumnConstraints().setAll(column);
        sciteResultsPane.setId("scite-pane");
        sciteResultsPane.getStyleClass().add("scite-pane");
        setContent(sciteResultsPane);

        EasyBind.subscribe(citationsRelationsTabViewModel.statusProperty(), status -> {
            sciteResultsPane.getChildren().clear();
            switch (status) {
                case IN_PROGRESS ->
                        onSciteLookUp();
                case FOUND ->
                        citationsRelationsTabViewModel.getCurrentResult().ifPresent(result -> sciteResultsPane.add(getTalliesPane(result), 0, 0));
                case ERROR ->
                        sciteResultsPane.add(getErrorPane(), 0, 0);
                case DOI_MISSING ->
                        onDoiMissing();
                case DOI_LOOK_UP ->
                        onDoiLookUp();
                case DOI_LOOK_UP_ERROR ->
                        onDoiLookUpError();
            }
        });
    }

    private void onDoiLookUpError() {
        onDoiMissing();
    }

    private void onSciteLookUp() {
        sciteResultsPane.getChildren().clear();

        VBox vBox = new VBox();
        vBox.getChildren().add(progressIndicator);
        vBox.getStyleClass().add("align-center");

        sciteResultsPane.add(vBox, 0, 0);

        GridPane.setHalignment(vBox, HPos.CENTER);
        GridPane.setValignment(vBox, VPos.CENTER);

        GridPane.setHgrow(vBox, Priority.ALWAYS);
        GridPane.setVgrow(vBox, Priority.ALWAYS);
    }

    private void onDoiLookUp() {
        sciteResultsPane.getChildren().clear();

        Label label = new Label(Localization.lang("Looking up DOI..."));

        VBox vBox = new VBox(4);
        vBox.getChildren().add(progressIndicator);
        vBox.getChildren().add(label);
        vBox.getStyleClass().add("align-center");

        sciteResultsPane.add(vBox, 0, 0);

        GridPane.setHalignment(vBox, HPos.CENTER);
        GridPane.setValignment(vBox, VPos.CENTER);

        GridPane.setHgrow(vBox, Priority.ALWAYS);
        GridPane.setVgrow(vBox, Priority.ALWAYS);
    }

    private void onDoiMissing() {
        resetEmptyPanels();
        sciteResultsPane.getChildren().clear();

        Label label = new Label(Localization.lang("The selected entry doesn't have a DOI linked to it."));
        Hyperlink link = new Hyperlink(Localization.lang("Look up a DOI and try again."));
        link.setOnAction(_ -> triggerDoiLookup());

        HBox hBox = new HBox(4);
        hBox.getChildren().add(label);
        hBox.getChildren().add(link);
        hBox.getStyleClass().add("align-center");

        sciteResultsPane.add(hBox, 0, 0);

        GridPane.setHalignment(hBox, HPos.CENTER);
        GridPane.setValignment(hBox, VPos.CENTER);

        GridPane.setHgrow(hBox, Priority.ALWAYS);
        GridPane.setVgrow(hBox, Priority.ALWAYS);
    }

    private void triggerDoiLookup() {
        BibEntry entry = getCurrentEntry();
        if (entry == null) {
            return;
        }

        if (currentCitingComponents != null && currentCitedByComponents != null) {
            showNodes(currentCitingComponents.progress(), currentCitedByComponents.progress());
            setLabelOn(currentCitingComponents.listView(), Localization.lang("Looking up DOI..."));
            setLabelOn(currentCitedByComponents.listView(), Localization.lang("Looking up DOI..."));
        }

        citationsRelationsTabViewModel.lookUpDoi(entry, () -> {
            if (getCurrentEntry() == entry) {
                refreshForDoiChange(entry, true);
            }
        });
    }

    private void refreshIfDoiChanged(BibEntry entry) {
        Optional<DOI> currentDoi = entry.getDOI();
        if (currentDoi.equals(lastSearchedDoi)) {
            return;
        }
        refreshForDoiChange(entry, false);
    }

    private void refreshForDoiChange(BibEntry entry, boolean bypassCache) {
        lastSearchedDoi = entry.getDOI();
        if (currentCitingComponents == null
                || currentCitedByComponents == null
                || currentCitingComponents.entry() != entry
                || currentCitedByComponents.entry() != entry) {
            bindToEntry(entry);
            return;
        }

        citationsRelationsTabViewModel.updateForEntry(entry);
        searchForRelations(currentCitingComponents, currentCitedByComponents, bypassCache);
        searchForRelations(currentCitedByComponents, currentCitingComponents, bypassCache);
    }

    private void resetEmptyPanels() {
        if (currentCitingComponents != null && currentCitedByComponents != null && currentCitingComponents.entry().getDOI().isEmpty()) {
            hideNodes(currentCitingComponents.progress(), currentCitedByComponents.progress());
            setUpEmptyPanel(currentCitingComponents, currentCitedByComponents);
            setUpEmptyPanel(currentCitedByComponents, currentCitingComponents);
        }
    }

    private VBox getErrorPane() {
        Label titleLabel = new Label(Localization.lang("Error"));
        titleLabel.getStyleClass().addAll("h3", "bold", "text-danger");
        Text errorMessageText = new Text(citationsRelationsTabViewModel.searchErrorProperty().get());
        VBox errorMessageBox = new VBox(4, titleLabel, errorMessageText);
        errorMessageBox.getStyleClass().add("padding-4");
        return errorMessageBox;
    }

    private BorderPane getTalliesPane(TalliesResponse tallModel) {
        HBox tallies = new HBox();
        tallies.setPadding(new Insets(0, 0, 10, 10));
        tallies.setAlignment(Pos.CENTER_LEFT);

        Text metrics = new Text(Localization.lang("Metrics:"));
        metrics.getStyleClass().add("bold");
        Text totalCitations = new Text(Localization.lang("Total Citations: %0", tallModel.total()));
        Text supporting = new Text(Localization.lang("Supporting: %0", tallModel.supporting()));
        Text contradicting = new Text(Localization.lang("Contradicting: %0", tallModel.contradicting()));
        Text mentioning = new Text(Localization.lang("Mentioning: %0", tallModel.mentioning()));
        Text unclassified = new Text(Localization.lang("Unclassified: %0", tallModel.unclassified()));
        Text citingPublications = new Text(Localization.lang("Citing Publications: %0", tallModel.citingPublications()));

        Text[] elements = {totalCitations, supporting, contradicting, mentioning, unclassified, citingPublications};

        tallies.getChildren().add(metrics);
        tallies.getChildren().add(new Text(" "));
        for (Text element : elements) {
            tallies.getChildren().add(element);
            Text separator = new Text(" | ");
            tallies.getChildren().add(separator);
        }

        String url = URLs.SCITE_REPORTS_URL_BASE + URLEncoder.encode(tallModel.doi(), StandardCharsets.UTF_8);
        Hyperlink link = new Hyperlink(Localization.lang("See full report"));
        link.setOnAction(event -> {
            if (event.getSource() instanceof Hyperlink) {
                try {
                    nativeDesktop.openBrowser(url);
                } catch (IOException ioex) {
                    // Can't throw a checked exception from here, so display a message to the user instead.
                    dialogService.showErrorDialogAndWait(
                            "An error occurred opening web browser",
                            "JabRef was unable to open a web browser for link:\n\n" + url + "\n\nError Message:\n\n" + ioex.getMessage(),
                            ioex
                    );
                }
            }
        });
        tallies.getChildren().add(link);

        Button providedByButtonMetrics = ControlHelper.iconButton(IconTheme.JabRefIcons.HELP);
        providedByButtonMetrics.setTooltip(new Tooltip(Localization.lang("Metrics provided by scite.ai")));
        providedByButtonMetrics.setOnAction(_ -> {
            try {
                nativeDesktop.openBrowser(URLs.SCITE_URL);
            } catch (IOException ioex) {
                // Can't throw a checked exception from here, so display a message to the user instead.
                dialogService.showErrorDialogAndWait(
                        "An error occurred opening web browser",
                        "JabRef was unable to open a web browser for link:\n\n" + URLs.SCITE_URL + "\n\nError Message:\n\n" + ioex.getMessage(),
                        ioex
                );
            }
        });
        tallies.getChildren().add(providedByButtonMetrics);

        Button providedByButtonRelations = ControlHelper.iconButton(IconTheme.JabRefIcons.HELP);
        providedByButtonRelations.setTooltip(new Tooltip(Localization.lang("Relations provided by Semantic Scholar")));
        providedByButtonRelations.setOnAction(_ -> {
            try {
                nativeDesktop.openBrowser(URLs.SEMANTIC_SCHOLAR_URL);
            } catch (IOException ioex) {
                // Can't throw a checked exception from here, so display a message to the user instead.
                dialogService.showErrorDialogAndWait(
                        "An error occurred opening web browser",
                        "JabRef was unable to open a web browser for link:\n\n" + URLs.SEMANTIC_SCHOLAR_URL + "\n\nError Message:\n\n" + ioex.getMessage(),
                        ioex
                );
            }
        });

        BorderPane bottomLine = new BorderPane();
        bottomLine.setLeft(tallies);
        bottomLine.setRight(providedByButtonRelations);

        return bottomLine;
    }

    /// Method to create main SplitPane holding all lists, buttons and labels for tab and starts search
    ///
    /// @param entry BibEntry which is currently selected in JabRef Database
    /// @return SplitPane to display
    private SplitPane getPaneAndStartSearch(BibEntry entry) {
        // Create Layout Containers
        VBox citingVBox = new VBox();
        VBox citedByVBox = new VBox();
        citingVBox.setFillWidth(true);
        citedByVBox.setFillWidth(true);
        citingVBox.setAlignment(Pos.TOP_CENTER);
        citedByVBox.setAlignment(Pos.TOP_CENTER);

        BorderPane citingHeader = new BorderPane();
        citingHeader.setPrefHeight(40);
        citingHeader.setPadding(new Insets(5, 10, 5, 10));

        BorderPane citedByHeader = new BorderPane();
        citedByHeader.setPrefHeight(40);
        citedByHeader.setPadding(new Insets(5, 10, 5, 10));

        // Create Headings
        // See ADR-0047
        String citationKey = entry.getCitationKey().orElse("this entry");

        Label citingLabel = new Label(Localization.lang("References cited in %0", citationKey));
        styleLabel(citingLabel, Localization.lang("Also called \"backward citations\""));
        citingLabel.setMinWidth(100);
        citingLabel.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        citingHeader.setLeft(citingLabel);
        BorderPane.setAlignment(citingLabel, Pos.CENTER_LEFT);

        Label citedByLabel = new Label(Localization.lang("References that cite %0", citationKey));
        styleLabel(citedByLabel, Localization.lang("Also called \"forward citations\""));
        citedByLabel.setMinWidth(100);
        citedByLabel.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        citedByHeader.setLeft(citedByLabel);
        BorderPane.setAlignment(citedByLabel, Pos.CENTER_LEFT);

        // Create ListViews
        CheckListView<CitationRelationItem> citingListView = new CheckListView<>();
        CheckListView<CitationRelationItem> citedByListView = new CheckListView<>();
        citingListView.getStyleClass().add("variable-cell-size");
        citedByListView.getStyleClass().add("variable-cell-size");
        // Allow the list views to expand/shrink with the window size
        citingListView.setMaxHeight(Double.MAX_VALUE);
        citingListView.setMinHeight(0);
        citedByListView.setMaxHeight(Double.MAX_VALUE);
        citedByListView.setMinHeight(0);

        // Create refresh Buttons for both sides
        Button refreshCitingButton = ControlHelper.iconButton(IconTheme.JabRefIcons.REFRESH);
        refreshCitingButton.setTooltip(new Tooltip(Localization.lang("Restart search")));
        Button refreshCitedByButton = ControlHelper.iconButton(IconTheme.JabRefIcons.REFRESH);
        refreshCitedByButton.setTooltip(new Tooltip(Localization.lang("Restart search")));

        // Add context menus to labels for opening API URLs
        citingLabel.setContextMenu(createCitationContextMenu(entry, CitationFetcher.SearchType.CITES));
        citedByLabel.setContextMenu(createCitationContextMenu(entry, CitationFetcher.SearchType.CITED_BY));

        // Create abort buttons for both sides
        Button abortCitingButton = ControlHelper.iconButton(IconTheme.JabRefIcons.CLOSE);
        abortCitingButton.getGraphic().resize(30, 30);
        abortCitingButton.setTooltip(new Tooltip(Localization.lang("Cancel search")));
        Button abortCitedButton = ControlHelper.iconButton(IconTheme.JabRefIcons.CLOSE);
        abortCitedButton.getGraphic().resize(30, 30);
        abortCitedButton.setTooltip(new Tooltip(Localization.lang("Cancel search")));

        ProgressIndicator citingProgress = new ProgressIndicator();
        citingProgress.setMaxSize(25, 25);
        ProgressIndicator citedByProgress = new ProgressIndicator();
        citedByProgress.setMaxSize(25, 25);

        // Create import and review buttons for both sides
        Button importCitingButton = ControlHelper.iconButton(IconTheme.JabRefIcons.ADD_ENTRY);
        importCitingButton.setTooltip(new Tooltip(Localization.lang("Add selected entry(s) to library")));
        Button reviewCitingButton = ControlHelper.iconButton(IconTheme.JabRefIcons.EDIT_ENTRY);
        reviewCitingButton.setTooltip(new Tooltip(Localization.lang("Review and add selected entry(s) one by one")));

        Button importCitedByButton = ControlHelper.iconButton(IconTheme.JabRefIcons.ADD_ENTRY);
        importCitedByButton.setTooltip(new Tooltip(Localization.lang("Add selected entry(s) to library")));
        Button reviewCitedByButton = ControlHelper.iconButton(IconTheme.JabRefIcons.EDIT_ENTRY);
        reviewCitedByButton.setTooltip(new Tooltip(Localization.lang("Review and add selected entry(s) one by one")));

        hideNodes(importCitingButton, reviewCitingButton, importCitedByButton, reviewCitedByButton);

        HBox citingActions = new HBox(8, citingProgress, abortCitingButton, refreshCitingButton);
        citingActions.setAlignment(Pos.CENTER_RIGHT);
        citingHeader.setRight(citingActions);

        HBox citedByActions = new HBox(8, citedByProgress, abortCitedButton, refreshCitedByButton);
        citedByActions.setAlignment(Pos.CENTER_RIGHT);
        citedByHeader.setRight(citedByActions);

        VBox.setVgrow(citingListView, Priority.ALWAYS);
        VBox.setVgrow(citedByListView, Priority.ALWAYS);
        citingVBox.getChildren().addAll(citingHeader, citingListView);
        citedByVBox.getChildren().addAll(citedByHeader, citedByListView);

        CitationComponents citingComponents = new CitationComponents(
                entry,
                citingListView,
                abortCitingButton,
                refreshCitingButton,
                CitationFetcher.SearchType.CITES,
                citingProgress);

        CitationComponents citedByComponents = new CitationComponents(
                entry,
                citedByListView,
                abortCitedButton,
                refreshCitedByButton,
                CitationFetcher.SearchType.CITED_BY,
                citedByProgress);

        this.currentCitingComponents = citingComponents;
        this.currentCitedByComponents = citedByComponents;
        updateImportButtonState();

        // click refresh button will trigger refresh from the remote
        refreshCitingButton.setOnMouseClicked(_ -> handleRefresh(citingComponents, citedByComponents));
        refreshCitedByButton.setOnMouseClicked(_ -> handleRefresh(citedByComponents, citingComponents));

        // Create SplitPane to hold all nodes above
        SplitPane container = new SplitPane(citingVBox, citedByVBox);
        styleFetchedListView(citedByListView, citedByComponents);
        styleFetchedListView(citingListView, citingComponents);

        // switch to the tab will not trigger refresh from the remote
        searchForRelations(citingComponents, citedByComponents, false);
        searchForRelations(citedByComponents, citingComponents, false);

        return container;
    }

    private void initFetcherCombo() {
        fetcherCombo = new ComboBox<>(
                FXCollections.observableList(List.of(CitationFetcherType.values()))
        );
        fetcherCombo.setTooltip(new Tooltip(Localization.lang("Select citation fetcher")));
        fetcherCombo.setPrefWidth(160);
        new ViewModelListCellFactory<CitationFetcherType>()
                .withText(CitationFetcherType::getName)
                .install(fetcherCombo);
        fetcherCombo.valueProperty().bindBidirectional(entryEditorPreferences.citationFetcherTypeProperty());

        fetcherCombo.getSelectionModel().selectedItemProperty().addListener((_, _, _) -> {
            if (currentCitingComponents != null && currentCitedByComponents != null && currentCitingComponents.entry().getDOI().isPresent()) {
                // switch the fetcher will not trigger refresh from the remote, therefore we trigger it explicitly.
                searchForRelations(currentCitingComponents, currentCitedByComponents, false);
                searchForRelations(currentCitedByComponents, currentCitingComponents, false);
            }
        });
    }

    private HBox getTopBar() {
        Label fetcherLabel = new Label(Localization.lang("Citation fetcher"));
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox topBar = new HBox(8, fetcherLabel, fetcherCombo, spacer, importButton);
        topBar.setAlignment(Pos.CENTER_LEFT);
        topBar.setPadding(new Insets(5, 10, 5, 10));
        return topBar;
    }

    /// Styles a given CheckListView to display BibEntries either with a hyperlink or an add button.
    /// Also adds the handling of mouse clicks.
    ///
    /// @param listView CheckListView to style
    private void styleFetchedListView(CheckListView<CitationRelationItem> listView, CitationComponents citationComponents) {
        PseudoClass entrySelected = PseudoClass.getPseudoClass("selected");
        new ViewModelListCellFactory<CitationRelationItem>()
                .withGraphic(entry -> {

                    HBox separator = new HBox();
                    HBox.setHgrow(separator, Priority.SOMETIMES);
                    Node entryNode = BibEntryView.getEntryNode(entry.entry());
                    HBox.setHgrow(entryNode, Priority.ALWAYS);
                    HBox hContainer = new HBox();
                    hContainer.prefWidthProperty().bind(listView.widthProperty().subtract(25));

                    List<Node> rowButtons = new ArrayList<>();

                    if (entry.isLocal()) {
                        hContainer.getStyleClass().add("duplicate-entry");
                        Button jumpTo = ControlHelper.iconButton(IconTheme.JabRefIcons.LINK);
                        jumpTo.setTooltip(new Tooltip(Localization.lang("Jump to entry in library")));
                        jumpTo.setOnMouseClicked(_ -> jumpToEntry(entry));
                        rowButtons.add(jumpTo);

                        Button compareButton = ControlHelper.iconButton(IconTheme.JabRefIcons.MERGE_ENTRIES);
                        compareButton.setTooltip(new Tooltip(Localization.lang("Compare with existing entry")));
                        compareButton.setOnMouseClicked(_ -> openPossibleDuplicateEntriesWindow(entry, listView));
                        rowButtons.add(compareButton);
                    } else {
                        ToggleButton addToggle = ControlHelper.iconToggleButton(IconTheme.JabRefIcons.ADD);
                        addToggle.setTooltip(new Tooltip(Localization.lang("Select entry")));
                        EasyBind.subscribe(addToggle.selectedProperty(), selected -> {
                            if (selected) {
                                addToggle.setGraphic(IconTheme.JabRefIcons.ADD_FILLED.withColor(IconTheme.SELECTED_COLOR).getGraphicNode());
                            } else {
                                addToggle.setGraphic(IconTheme.JabRefIcons.ADD.getGraphicNode());
                            }
                        });
                        addToggle.getStyleClass().addAll("addEntryButton");
                        addToggle.selectedProperty().bindBidirectional(listView.getItemBooleanProperty(entry));
                        rowButtons.add(addToggle);
                    }

                    if (entry.entry().getDOI().isPresent() || entry.entry().getField(StandardField.URL).isPresent()) {
                        Button openWeb = ControlHelper.iconButton(IconTheme.JabRefIcons.OPEN_LINK);
                        openWeb.setTooltip(new Tooltip(Localization.lang("Open URL or DOI")));
                        openWeb.setOnMouseClicked(_ -> {
                            String url = entry.entry().getDOI().flatMap(DOI::getExternalURI).map(URI::toString)
                                              .or(() -> entry.entry().getField(StandardField.URL)).orElse("");
                            if (StringUtil.isNullOrEmpty(url)) {
                                return;
                            }
                            try {
                                nativeDesktop.openBrowser(url);
                            } catch (IOException _) {
                                dialogService.notify(Localization.lang("Unable to open link."));
                            }
                        });
                        rowButtons.add(openWeb);
                    }

                    Button showPreview = ControlHelper.iconButton(IconTheme.JabRefIcons.TOGGLE_ENTRY_PREVIEW);
                    showPreview.setTooltip(new Tooltip(Localization.lang("Show preview")));
                    // [impl->req~entry-editor.citations.click-preview~1]
                    showPreview.setOnMouseClicked(event -> {
                        if (previewTooltip.isShowing()) {
                            previewTooltip.hide();
                            return;
                        }
                        stateManager.getActiveDatabase().ifPresent(databaseContext -> {
                            previewTooltip.createPreviewTooltip(databaseContext, entry.entry());
                            previewTooltip.show(showPreview, event.getScreenX(), event.getScreenY());
                        });
                    });
                    rowButtons.add(showPreview);

                    Button showEntrySource = ControlHelper.iconButton(IconTheme.JabRefIcons.SOURCE);
                    showEntrySource.setTooltip(new Tooltip(Localization.lang("%0 source", "BibTeX")));
                    showEntrySource.setOnMouseClicked(_ -> showEntrySourceDialog(entry.entry()));

                    rowButtons.add(showEntrySource);

                    // Arrange the buttons in a grid with two columns to save vertical space
                    GridPane buttonGrid = new GridPane();
                    buttonGrid.setHgap(4);
                    buttonGrid.setVgap(4);
                    for (int i = 0; i < rowButtons.size(); i++) {
                        buttonGrid.add(rowButtons.get(i), i % 2, i / 2);
                    }

                    hContainer.getChildren().addAll(entryNode, separator, buttonGrid);
                    hContainer.getStyleClass().add("padding-4-0");

                    return hContainer;
                })
                .withOnMouseClickedEvent((item, event) -> handleItemClick(item, event, listView, citationComponents))
                .setOnDragDetected((item, event) -> handleDragDetected(listView, item, event))
                .setOnDragDone((_, event) -> handleDragDone(listView, event))
                .withPseudoClass(entrySelected, listView::getItemBooleanProperty)
                .install(listView);

        listView.setSelectionModel(new NoSelectionModel<>());
    }

    private void handleItemClick(CitationRelationItem item,
                                 MouseEvent event,
                                 CheckListView<CitationRelationItem> listView,
                                 CitationComponents citationComponents) {
        if (event.getClickCount() == 2 && event.getButton() == MouseButton.PRIMARY) {
            event.consume();
            listView.getCheckModel().check(item);

            if (item.isLocal()) {
                // Jump if item is already in the library
                jumpToEntry(item);
            } else {
                // Entry not in library -> import it
                importEntries(List.of(item), citationComponents.searchType(), getCurrentEntry());
            }
            return;
        }
        if (!item.isLocal()) {
            // standard behavior with one click
            listView.getCheckModel().toggleCheckState(item);
        }
    }

    private void handleDragDetected(CheckListView<CitationRelationItem> listView, CitationRelationItem item, MouseEvent event) {
        shouldClearSelectionOnDrop = false;
        List<BibEntry> entriesToDrag = new ArrayList<>();
        ObservableList<CitationRelationItem> checkedItems = listView.getCheckModel().getCheckedItems();

        if (checkedItems.contains(item)) {
            shouldClearSelectionOnDrop = true;
            entriesToDrag.addAll(checkedItems.stream().map(CitationRelationItem::entry).toList());
        } else {
            entriesToDrag.add(item.entry());
        }

        if (!entriesToDrag.isEmpty()) {
            Dragboard dragboard = listView.startDragAndDrop(TransferMode.COPY);
            ClipboardContent content = new ClipboardContent();
            content.put(DragAndDropDataFormats.ENTRIES, "");
            dragboard.setContent(content);
            stateManager.getLocalDragboard().putBibEntries(entriesToDrag);
        }

        event.consume();
    }

    private void handleDragDone(CheckListView<CitationRelationItem> listView, DragEvent event) {
        if (event.getTransferMode() != null && shouldClearSelectionOnDrop) {
            listView.getCheckModel().clearChecks();
        }
        event.consume();
    }

    private void jumpToEntry(CitationRelationItem entry) {
        citationsRelationsTabViewModel.cancelCitationSearches();
        stateManager.activeTabProperty().get().ifPresent(tab -> tab.showAndEdit(entry.localEntry()));
    }

    /// @implNote This code is similar to [org.jabref.gui.collab.entrychange.PreviewWithSourceTab].
    private String getSourceString(BibEntry entry, BibDatabaseMode type, FieldPreferences fieldPreferences, BibEntryTypesManager entryTypesManager) throws IOException {
        StringWriter writer = new StringWriter();
        BibWriter bibWriter = new BibWriter(writer, OS.NEWLINE);
        FieldWriter fieldWriter = new FieldWriter(fieldPreferences);
        new BibEntryWriter(fieldWriter, entryTypesManager).write(entry, bibWriter, type);
        return writer.toString();
    }

    // [impl->req~entry-editor.citations.source-highlighting~1]
    private void showEntrySourceDialog(BibEntry entry) {
        BibTeXCodeArea codeArea = new BibTeXCodeArea(stateManager, bibTeXSyntaxHighlighter);
        try {
            BibDatabaseMode mode = stateManager.getActiveDatabase().map(BibDatabaseContext::getMode)
                                               .orElse(BibDatabaseMode.BIBLATEX);
            codeArea.appendText(getSourceString(entry, mode, preferences.getFieldPreferences(), this.entryTypesManager));
        } catch (IOException e) {
            LOGGER.warn("Incorrect entry, could not load source:", e);
            return;
        }

        codeArea.setPadding(new Insets(0, 10, 0, 10));
        codeArea.moveDocumentStart();

        DialogPane dialogPane = new DialogPane();
        dialogPane.setPrefSize(800, 400);
        dialogPane.setContent(codeArea);
        String title = Localization.lang("BibTeX source");

        dialogService.showCustomDialogAndWait(title, dialogPane, ButtonType.OK);
    }

    /// Method to style heading labels
    ///
    /// @param label       label to style
    /// @param tooltipText tooltip text
    private void styleLabel(Label label, String tooltipText) {
        label.getStyleClass().add("padding-4");
        label.setAlignment(Pos.CENTER);
        label.setTooltip(new Tooltip(tooltipText));
        label.setMaxWidth(Double.MAX_VALUE);
    }

    /// Creates a context menu for citation relation labels with an option to open the API URL in browser
    ///
    /// @param entry      the BibEntry to get the API URL for
    /// @param searchType the type of search (CITES for references, CITED_BY for citations)
    /// @return a ContextMenu with the "Open API URL in browser" option
    private ContextMenu createCitationContextMenu(BibEntry entry, CitationFetcher.SearchType searchType) {
        ContextMenu contextMenu = new ContextMenu();

        MenuItem openApiUrl = new MenuItem(Localization.lang("Open API URL in browser"));

        /// Create a binding that checks if URI is available
        BooleanBinding uriAvailable = Bindings.createBooleanBinding(
                () -> {
                    Optional<URI> uri = searchType == CitationFetcher.SearchType.CITES
                                        ? searchCitationsRelationsService.getReferencesApiUri(entry)
                                        : searchCitationsRelationsService.getCitationsApiUri(entry);
                    return uri.isPresent();
                },
                fetcherCombo.valueProperty() /// revaluate when fetcher changes
        );

        /// Disable the menu item when URI is not available
        openApiUrl.disableProperty().bind(uriAvailable.not());

        /// Set action to open browser (only executes when enabled)
        openApiUrl.setOnAction(_ -> {
            Optional<URI> uri = searchType == CitationFetcher.SearchType.CITES
                                ? searchCitationsRelationsService.getReferencesApiUri(entry)
                                : searchCitationsRelationsService.getCitationsApiUri(entry);

            /// URI should always be present because menu item is disabled otherwise
            /// check for safety
            uri.ifPresent(apiUri -> {
                try {
                    nativeDesktop.openBrowser(apiUri);
                } catch (IOException e) {
                    LOGGER.warn("Could not open API URL in browser: {}", apiUri, e);
                    dialogService.notify(Localization.lang("Unable to open link."));
                }
            });
        });

        contextMenu.getItems().add(openApiUrl);
        return contextMenu;
    }

    @Override
    protected void bindToEntry(BibEntry entry) {
        lastSearchedDoi = entry.getDOI();

        citationsRelationsTabViewModel.updateForEntry(entry);

        SplitPane splitPane = getPaneAndStartSearch(entry);
        splitPane.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        splitPane.setMinHeight(0);

        BorderPane root = new BorderPane();
        root.setTop(getTopBar());
        root.setCenter(splitPane);
        root.setBottom(sciteResultsPane);
        root.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        ScrollPane scrollPane = new ScrollPane(root);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(true);
        setContent(scrollPane);
    }

    @Override
    protected void handleFocus() {
        Optional.ofNullable(getCurrentEntry()).ifPresent(this::refreshIfDoiChanged);
    }

    private void searchForRelations(CitationComponents citationComponents,
                                    CitationComponents otherCitationComponents,
                                    boolean bypassCache) {
        if (citationComponents.entry().getDOI().isEmpty()) {
            setUpEmptyPanel(citationComponents, otherCitationComponents);
            return;
        }
        executeSearch(citationComponents, bypassCache);
    }

    private void setUpEmptyPanel(CitationComponents citationComponents,
                                 CitationComponents otherCitationComponents) {
        hideNodes(citationComponents.abortButton(), citationComponents.progress());
        showNodes(citationComponents.refreshButton());

        HBox hBox = new HBox(4);
        Label label = new Label(Localization.lang("The selected entry doesn't have a DOI linked to it."));
        Hyperlink link = new Hyperlink(Localization.lang("Look up a DOI and try again."));

        link.setOnAction(_ -> triggerDoiLookup());

        hBox.getChildren().add(label);
        hBox.getChildren().add(link);
        hBox.getStyleClass().add("align-center");
        hBox.setFillHeight(true);

        citationComponents.listView().getItems().clear();
        citationComponents.listView().setPlaceholder(hBox);
    }

    private static void setLabelOn(CheckListView<CitationRelationItem> listView, String message) {
        Label lookingUpDoiLabel = new Label(message);
        listView.getItems().clear();
        listView.setPlaceholder(lookingUpDoiLabel);
    }

    private static void setLoadingPlaceholder(CheckListView<CitationRelationItem> listView) {
        setLabelOn(listView, Localization.lang("Loading..."));
    }

    /// Snapshots the active library on the JavaFX Application Thread, so the background matching task never
    /// iterates the live entry list, which the user can modify while the search runs.
    ///
    /// TODO: This could be a wrong database, because the user might have switched to another library.
    ///       Snapshotting when the search is triggered instead of when its result arrives narrows the window,
    ///       but does not close it - this is still the *active* library, not the entry's own one.
    ///       If we were on fixing this, we would need to a) associate a BibEntry with a database or
    ///       b) pass the database at "bindToEntry".
    private LibrarySnapshot snapshotActiveLibrary() {
        Optional<BibDatabaseContext> databaseContext = stateManager.getActiveDatabase();
        List<BibEntry> libraryEntries = databaseContext.map(context -> List.copyOf(context.getDatabase().getEntries()))
                                                       .orElseGet(List::of);
        BibDatabaseMode databaseMode = databaseContext.map(BibDatabaseContext::getMode)
                                                      .orElse(BibDatabaseMode.BIBLATEX);
        return new LibrarySnapshot(libraryEntries, databaseMode);
    }

    private void executeSearch(CitationComponents citationComponents, boolean bypassCache) {
        LibrarySnapshot librarySnapshot = snapshotActiveLibrary();
        ObservableList<CitationRelationItem> observableList = FXCollections.observableArrayList();
        citationComponents.listView().setItems(observableList);
        setLoadingPlaceholder(citationComponents.listView());

        BackgroundTask<List<CitationRelationItem>> task = this.createCitationSearchTask(
                new BibEntry(citationComponents.entry()),
                citationComponents.searchType(),
                bypassCache,
                librarySnapshot.entries(),
                librarySnapshot.mode());
        citationsRelationsTabViewModel.trackCitationSearch(citationComponents.searchType(), task);

        showNodes(citationComponents.abortButton(), citationComponents.progress());
        hideNodes(citationComponents.refreshButton());

        citationComponents.abortButton().setOnAction(_ -> {
            hideNodes(citationComponents.abortButton(), citationComponents.progress());
            showNodes(citationComponents.refreshButton());
            task.cancel(false);
            citationsRelationsTabViewModel.clearTrackedCitationSearch(citationComponents.searchType(), task);
            dialogService.notify(Localization.lang("Search aborted."));
        });

        task.onSuccess(citationRelationItems -> {
                if (!citationsRelationsTabViewModel.isTrackedCitationSearch(citationComponents.searchType(), task)) {
                    return;
                }
                onSearchForRelationsSucceed(
                        citationComponents,
                        citationRelationItems,
                        observableList
                );
                citationsRelationsTabViewModel.clearTrackedCitationSearch(citationComponents.searchType(), task);
            })
            .onFailure(exception -> {
                if (!citationsRelationsTabViewModel.isTrackedCitationSearch(citationComponents.searchType(), task)) {
                    return;
                }
                LOGGER.error("Error while fetching {} papers", citationComponents.searchType() == CitationFetcher.SearchType.CITES ? "cited" : "citing", exception);
                hideNodes(citationComponents.abortButton(), citationComponents.progress());
                boolean isCites = citationComponents.searchType() == CitationFetcher.SearchType.CITES;
                // The tab has room for details; the notification stays short and free of exception internals.
                String labelText = isCites
                                   ? Localization.lang("Error while fetching cited entries: %0", exception.getLocalizedMessage())
                                   : Localization.lang("Error while fetching citing entries: %0", exception.getLocalizedMessage());
                Label placeholder = new Label(labelText);
                placeholder.setWrapText(true);
                citationComponents.listView().setPlaceholder(placeholder);
                citationComponents.refreshButton().setVisible(true);
                dialogService.notify(isCites
                                     ? Localization.lang("Error while fetching cited entries.")
                                     : Localization.lang("Error while fetching citing entries."));
                citationsRelationsTabViewModel.clearTrackedCitationSearch(citationComponents.searchType(), task);
            })
            .executeWith(taskExecutor);
    }

    private BackgroundTask<List<CitationRelationItem>> createCitationSearchTask(
            BibEntry entry, CitationFetcher.SearchType searchType, boolean bypassCache,
            List<BibEntry> libraryEntries, BibDatabaseMode databaseMode
    ) {
        return switch (searchType) {
            case CitationFetcher.SearchType.CITES ->
                    createSearchTask(
                            isCancelled -> this.searchCitationsRelationsService.searchCites(entry, bypassCache, isCancelled),
                            libraryEntries, databaseMode);
            case CitationFetcher.SearchType.CITED_BY ->
                    createSearchTask(
                            isCancelled -> this.searchCitationsRelationsService.searchCitedBy(entry, bypassCache, isCancelled),
                            libraryEntries, databaseMode);
        };
    }

    /// Wraps fetching and duplicate matching into a task whose cancellation checks are bound to *that very task*.
    /// They must not read the mutable per-direction task references instead: those references are reassigned - or
    /// set to `null` - on the JavaFX Application Thread as soon as another entry is selected, so a check evaluated
    /// after the fetch returned would either hit `null` or observe an unrelated, newer task.
    private BackgroundTask<List<CitationRelationItem>> createSearchTask(CitationFetch fetch,
                                                                        List<BibEntry> libraryEntries,
                                                                        BibDatabaseMode databaseMode) {
        AtomicReference<BackgroundTask<List<CitationRelationItem>>> selfReference = new AtomicReference<>();
        BooleanSupplier isCancelled = () -> {
            BackgroundTask<List<CitationRelationItem>> self = selfReference.get();
            return (self != null) && self.isCancelled();
        };
        BackgroundTask<List<CitationRelationItem>> task = BackgroundTask.wrap(
                () -> matchAgainstLibrary(fetch.fetch(isCancelled), libraryEntries, databaseMode, isCancelled));
        selfReference.set(task);
        return task;
    }

    private List<CitationRelationItem> matchAgainstLibrary(List<BibEntry> fetchedList,
                                                           List<BibEntry> libraryEntries,
                                                           BibDatabaseMode databaseMode,
                                                           BooleanSupplier isCancelled) {
        List<CitationRelationItem> citationRelationItems = new ArrayList<>(fetchedList.size());
        for (BibEntry fetchedEntry : fetchedList) {
            if (isCancelled.getAsBoolean()) {
                return List.of();
            }
            citationRelationItems.add(
                    duplicateCheck.containsDuplicate(libraryEntries, fetchedEntry, databaseMode)
                                  .map(localEntry -> new CitationRelationItem(fetchedEntry, localEntry, true))
                                  .orElseGet(() -> new CitationRelationItem(fetchedEntry, false)));
        }
        return citationRelationItems;
    }

    private void onSearchForRelationsSucceed(CitationComponents citationComponents,
                                             List<CitationRelationItem> citationRelationItems,
                                             ObservableList<CitationRelationItem> observableList) {
        hideNodes(citationComponents.abortButton(), citationComponents.progress());

        observableList.setAll(citationRelationItems);

        if (observableList.isEmpty()) {
            Label placeholder = new Label(Localization.lang("No articles found"));
            citationComponents.listView().setPlaceholder(placeholder);
        } else {
            citationComponents.listView().refresh();
        }
        updateImportButtonState();
        showNodes(citationComponents.refreshButton());
    }

    /// Enables the shared import button when at least one entry is checked in either list.
    /// Re-bound after each search, because setting new items gives a list a new check model.
    private void updateImportButtonState() {
        importButton.disableProperty().unbind();
        if (currentCitingComponents == null || currentCitedByComponents == null) {
            importButton.setDisable(true);
            return;
        }
        importButton.disableProperty().bind(
                Bindings.isEmpty(currentCitingComponents.listView().getCheckModel().getCheckedItems())
                        .and(Bindings.isEmpty(currentCitedByComponents.listView().getCheckModel().getCheckedItems())));
    }

    private List<CitationComponents> getCurrentComponents() {
        if (currentCitingComponents == null || currentCitedByComponents == null) {
            return List.of();
        }
        return List.of(currentCitingComponents, currentCitedByComponents);
    }

    /// Imports the checked entries of both lists, each with its own citation direction.
    private void importCheckedEntries() {
        for (CitationComponents components : getCurrentComponents()) {
            List<CitationRelationItem> checked = List.copyOf(components.listView().getCheckModel().getCheckedItems());
            if (!checked.isEmpty()) {
                importEntries(checked, components.searchType(), components.entry());
            }
        }
    }

    /// Reviews the checked entries of both lists, each with its own citation direction.
    private void reviewCheckedEntries() {
        for (CitationComponents components : getCurrentComponents()) {
            List<CitationRelationItem> checked = List.copyOf(components.listView().getCheckModel().getCheckedItems());
            if (!checked.isEmpty()) {
                reviewAndImportEntries(checked, components.searchType(), components.entry());
            }
        }
    }

    private void hideNodes(Node... nodes) {
        Arrays.stream(nodes).forEach(node -> node.setVisible(false));
    }

    private void showNodes(Node... nodes) {
        Arrays.stream(nodes).forEach(node -> node.setVisible(true));
    }

    /// Function to import selected entries to the database. Also writes the entries to import to the CITING/CITED field
    ///
    /// @param entriesToImport entries to import
    private void importEntries(List<CitationRelationItem> entriesToImport, CitationFetcher.SearchType searchType, BibEntry existingEntry) {
        citationsRelationsTabViewModel.cancelCitationSearches();
        citationsRelationsTabViewModel.importEntries(entriesToImport, searchType, existingEntry);
        dialogService.notify(Localization.lang("%0 entry(s) imported", entriesToImport.size()));
    }

    /// @param entriesToReview checked entries to walk through
    /// @param searchType      whether the entries cite the inspected entry or are cited by it
    /// @param existingEntry   entry the citation relations tab is showing
    private void reviewAndImportEntries(List<CitationRelationItem> entriesToReview,
                                        CitationFetcher.SearchType searchType,
                                        BibEntry existingEntry) {
        // [impl->feat~entry-editor.citations.review-before-import~1]
        Optional<BibDatabaseContext> activeDatabase = stateManager.getActiveDatabase();
        if (activeDatabase.isEmpty()) {
            dialogService.notify(Localization.lang("No library open"));
            return;
        }
        BibDatabaseContext databaseContext = activeDatabase.get();

        CitationEntryReview review = new CitationEntryReview(entriesToReview);
        while (!review.isFinished()) {
            CitationEntryReviewDialog reviewDialog = new CitationEntryReviewDialog(
                    review.getCurrentEntry(),
                    review.getCurrentNumber(),
                    review.getTotal(),
                    databaseContext,
                    entryTypesManager,
                    preferences,
                    stateManager,
                    dialogService,
                    taskExecutor,
                    nativeDesktop);

            // Closing the window without choosing a button discards the review like "End review without imports" does.
            review.applyDecision(dialogService.showCustomDialogAndWait(reviewDialog)
                                              .orElse(CitationEntryReviewDialog.Decision.CANCEL));
        }

        List<CitationRelationItem> acceptedItems = review.getAcceptedItems();
        if (acceptedItems.isEmpty()) {
            dialogService.notify(Localization.lang("No entries added"));
            return;
        }
        citationsRelationsTabViewModel.cancelCitationSearches();
        citationsRelationsTabViewModel.importReviewedEntries(acceptedItems, searchType, existingEntry);
    }

    /// Function to open possible duplicate entries window to compare duplicate entries
    ///
    /// @param citationRelationItem duplicate in the citation relations tab
    /// @param listView             CheckListView to display citations
    private void openPossibleDuplicateEntriesWindow(CitationRelationItem citationRelationItem, CheckListView<CitationRelationItem> listView) {
        BibEntry libraryEntry = citationRelationItem.localEntry();
        BibEntry citationEntry = citationRelationItem.entry();
        String leftHeader = Localization.lang("Library Entry");
        String rightHeader = Localization.lang("Citation Entry");

        MergeEntriesDialog dialog = new MergeEntriesDialog(libraryEntry, citationEntry, leftHeader, rightHeader, preferences, stateManager, nativeDesktop);
        dialog.setTitle(Localization.lang("Possible duplicate entries"));

        Optional<EntriesMergeResult> entriesMergeResult = dialogService.showCustomDialogAndWait(dialog);
        entriesMergeResult.ifPresentOrElse(mergeResult -> {

            BibEntry mergedEntry = mergeResult.mergedEntry();
            // update local entry of selected citation relation item
            listView.getItems().set(listView.getItems().indexOf(citationRelationItem), new CitationRelationItem(citationRelationItem.entry(), mergedEntry, true));

            // Merge method is similar to MergeTwoEntriesAction#execute
            Optional<LibraryTab> libraryTab = stateManager.activeTabProperty().get();
            if (libraryTab.isEmpty()) {
                dialogService.notify(Localization.lang("No library present"));
                return;
            }

            BibDatabase database = libraryTab.get().getDatabase();
            libraryTab.get().getUndoManager().addEdit(StandardActions.MERGE_ENTRIES.getText(), edit -> {
                edit.applyEdit(new UndoableRemoveEntries(database, mergeResult.originalLeftEntry()));
                libraryTab.get().getMainTable().setCitationMergeMode(true);
                edit.applyEdit(new UndoableInsertEntries(database, mergedEntry));
            });

            dialogService.notify(Localization.lang("Merged entries"));
        }, () -> dialogService.notify(Localization.lang("Canceled merging entries")));
    }

    private void handleRefresh(CitationComponents citationComponents, CitationComponents otherCitationComponents) {
        BibEntry entry = citationComponents.entry();
        boolean isCites = citationComponents.searchType() == CitationFetcher.SearchType.CITES;

        boolean hasError = citationComponents.listView().getPlaceholder() instanceof Label label
                && label.getText().startsWith(Localization.lang("Error"));

        if (hasError) {
            searchForRelations(citationComponents, otherCitationComponents, true);
            return;
        }

        boolean isUpdatable = isCites
                              ? searchCitationsRelationsService.isReferencesUpdatable(entry)
                              : searchCitationsRelationsService.isCitationsUpdatable(entry);

        if (!isUpdatable) {
            boolean confirmed = dialogService.showConfirmationDialogAndWait(
                    Localization.lang("Refetch citations"),
                    Localization.lang("The citations were fetched recently. Are you sure you want to refetch?")
            );
            if (!confirmed) {
                return;
            }
        }

        searchForRelations(citationComponents, otherCitationComponents, true);
    }

    /// Immutable snapshot of the active library, taken on the JavaFX Application Thread and consumed by the
    /// background duplicate matching in [#matchAgainstLibrary].
    private record LibrarySnapshot(List<BibEntry> entries, BibDatabaseMode mode) {
    }

    /// One of the two citation searches of [SearchCitationsRelationsService], parameterized over the cancellation
    /// check so that [#createSearchTask] can supply the one belonging to the task it is currently building.
    @FunctionalInterface
    private interface CitationFetch {
        List<BibEntry> fetch(BooleanSupplier isCancelled) throws FetcherException;
    }
}
