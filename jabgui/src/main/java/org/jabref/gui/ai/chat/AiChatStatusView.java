package org.jabref.gui.ai.chat;

import java.nio.file.Path;

import javafx.beans.property.ListProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import org.jabref.gui.DialogService;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.ValueTableCellFactory;
import org.jabref.logic.ai.ingestion.tasks.generateembeddings.GenerateEmbeddingsTask;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.chatting.ChatMessage;
import org.jabref.model.ai.identifiers.FullBibEntry;
import org.jabref.model.entry.BibEntryTypesManager;

import com.airhacks.afterburner.views.ViewLoader;
import jakarta.inject.Inject;
import org.jspecify.annotations.Nullable;

/// Displays status and metadata for an AI chat session, including entries in the chat context,
/// ingestion status of linked files, and actions to export or clear the chat history.
// [impl->feat~ai.chat.ingestion-status~1]
public class AiChatStatusView extends VBox {
    @FXML private TableView<FullBibEntry> entriesTable;
    @FXML private TableColumn<FullBibEntry, String> libraryColumn;
    @FXML private TableColumn<FullBibEntry, String> citationKeyColumn;

    @FXML private TableView<AiChatStatusViewModel.IngestionStatusRow> ingestionTable;
    @FXML private TableColumn<AiChatStatusViewModel.IngestionStatusRow, String> fileColumn;
    @FXML private TableColumn<AiChatStatusViewModel.IngestionStatusRow, AiChatStatusViewModel.FileStatus> statusColumn;
    @FXML private TableColumn<AiChatStatusViewModel.IngestionStatusRow, AiChatStatusViewModel.IngestionStatusRow> actionColumn;

    @Inject private GuiPreferences preferences;
    @Inject private DialogService dialogService;
    @Inject private BibEntryTypesManager entryTypesManager;

    private AiChatStatusViewModel viewModel;

    public AiChatStatusView() {
        ViewLoader.view(this)
                  .root(this)
                  .load();
    }

    @FXML
    private void initialize() {
        viewModel = new AiChatStatusViewModel(
                preferences.getAiPreferences(),
                preferences.getFieldPreferences(),
                entryTypesManager,
                dialogService
        );

        setupEntriesTable();
        setupIngestionTable();
    }

    private void setupEntriesTable() {
        entriesTable.itemsProperty().bind(viewModel.entriesProperty());

        citationKeyColumn.setCellValueFactory(cellData ->
                new ReadOnlyStringWrapper(
                        cellData.getValue().entry().getCitationKey().orElse("")
                )
        );
        new ValueTableCellFactory<FullBibEntry, String>()
                .withText(text -> text)
                .install(citationKeyColumn);

        libraryColumn.setCellValueFactory(cellData ->
                new ReadOnlyStringWrapper(
                        cellData.getValue().databaseContext()
                                .getDatabasePath()
                                .map(Path::toString)
                                .orElse("")
                )
        );
        new ValueTableCellFactory<FullBibEntry, String>()
                .withText(text -> text)
                .install(libraryColumn);
    }

    private void setupIngestionTable() {
        ingestionTable.setItems(viewModel.getIngestionStatuses());

        fileColumn.setCellValueFactory(cellData -> cellData.getValue().nameProperty());
        new ValueTableCellFactory<AiChatStatusViewModel.IngestionStatusRow, String>()
                .withText(text -> text)
                .install(fileColumn);

        statusColumn.setCellValueFactory(cellData -> cellData.getValue().statusProperty());
        new ValueTableCellFactory<AiChatStatusViewModel.IngestionStatusRow, AiChatStatusViewModel.FileStatus>()
                .withText(AiChatStatusViewModel.FileStatus::getDisplayName)
                .install(statusColumn);

        actionColumn.setCellValueFactory(cellData -> new ReadOnlyObjectWrapper<>(cellData.getValue()));
        new ValueTableCellFactory<AiChatStatusViewModel.IngestionStatusRow, AiChatStatusViewModel.IngestionStatusRow>()
                .withGraphic(row -> {
                    if (row.getStatus() == AiChatStatusViewModel.FileStatus.ERROR_WHILE_PROCESSING) {
                        return constructErrorButton(row);
                    }
                    return null;
                })
                .install(actionColumn);
    }

    private Button constructErrorButton(AiChatStatusViewModel.IngestionStatusRow row) {
        Button errorButton = new Button(Localization.lang("Show Error"));
        errorButton.setOnAction(_ ->
                dialogService.showErrorDialogAndWait(
                        Localization.lang("Ingestion Error"),
                        row.getError()
                )
        );
        return errorButton;
    }

    @FXML
    private void exportJson() {
        viewModel.exportJson(getScene().getWindow());
    }

    @FXML
    private void exportMarkdown() {
        viewModel.exportMarkdown(getScene().getWindow());
    }

    // [impl->feat~ai.chat.clear-history~1]
    @FXML
    private void clearChatHistory() {
        viewModel.clearChatHistory();
    }

    public ObjectProperty<@Nullable AiAgent> selectedAgentProperty() {
        return viewModel.selectedAgentProperty();
    }

    public ListProperty<ChatMessage> chatHistoryProperty() {
        return viewModel.chatHistoryProperty();
    }

    public ListProperty<FullBibEntry> entriesProperty() {
        return viewModel.entriesProperty();
    }

    public ListProperty<GenerateEmbeddingsTask> generateEmbeddingsTasksProperty() {
        return viewModel.generateEmbeddingsTasksProperty();
    }
}
