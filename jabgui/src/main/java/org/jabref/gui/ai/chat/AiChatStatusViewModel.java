package org.jabref.gui.ai.chat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import javafx.beans.Observable;
import javafx.beans.property.ListProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.stage.Window;

import org.jabref.gui.AbstractViewModel;
import org.jabref.gui.DialogService;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.ai.AiAgent;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.ai.chatting.exporters.AiChatJsonExporter;
import org.jabref.logic.ai.chatting.exporters.AiChatMarkdownExporter;
import org.jabref.logic.ai.embedding.AsyncEmbeddingModel;
import org.jabref.logic.ai.embedding.EmbeddingModelCache;
import org.jabref.logic.ai.embedding.EmbeddingModelFactory;
import org.jabref.logic.ai.ingestion.tasks.generateembeddings.GenerateEmbeddingsTask;
import org.jabref.logic.ai.preferences.AiDefaultExpertSettings;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.rag.logic.ResponseEngine;
import org.jabref.logic.ai.rag.util.ResponseEngineFactory;
import org.jabref.logic.ai.util.TrackedBackgroundTask;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.Directories;
import org.jabref.logic.util.ObservablesHelper;
import org.jabref.logic.util.StandardFileType;
import org.jabref.model.ai.AiMetadata;
import org.jabref.model.ai.chatting.ChatMessage;
import org.jabref.model.ai.identifiers.FullBibEntry;
import org.jabref.model.ai.pipeline.ResponseEngineKind;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.LinkedFile;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AiChatStatusViewModel extends AbstractViewModel {
    private static final Logger LOGGER = LoggerFactory.getLogger(AiChatStatusViewModel.class);

    public enum FileStatus {
        PENDING(Localization.lang("Pending")),
        PROCESSING(Localization.lang("Processing")),
        ERROR_WHILE_PROCESSING(Localization.lang("Error")),
        INGESTED(Localization.lang("Ingested")),
        CANCELLED(Localization.lang("Cancelled"));

        private final String displayName;

        FileStatus(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private final ListProperty<GenerateEmbeddingsTask> generateEmbeddingsTasks = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final Map<GenerateEmbeddingsTask, ChangeListener<? super TrackedBackgroundTask.Status>> taskListeners = new HashMap<>();
    private final ListProperty<FullBibEntry> entries = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final ObservableList<IngestionStatusRow> ingestionStatuses = FXCollections.observableArrayList(row ->
            new Observable[] {row.statusProperty(), row.errorProperty()}
    );

    private final ListProperty<ResponseEngineKind> responseEngineKinds = new SimpleListProperty<>(FXCollections.observableArrayList(ResponseEngineKind.values()));
    private final ObjectProperty<ResponseEngineKind> selectedResponseEngineKind = new SimpleObjectProperty<>();

    private final ObjectProperty<ResponseEngine> responseEngine = new SimpleObjectProperty<>();
    private final ObjectProperty<@Nullable AiAgent> selectedAgent = new SimpleObjectProperty<>();
    private final ObjectProperty<AsyncEmbeddingModel> embeddingModel = new SimpleObjectProperty<>();

    private final ListProperty<ChatMessage> chatHistory = new SimpleListProperty<>(FXCollections.observableArrayList());

    private final AiPreferences aiPreferences;
    private final FilePreferences filePreferences;
    private final FieldPreferences fieldPreferences;
    private final BibEntryTypesManager entryTypesManager;
    private final DialogService dialogService;
    private final AiService aiService;
    private final EmbeddingModelCache embeddingModelCache;
    private final EmbeddingStore<TextSegment> embeddingStore;

    public AiChatStatusViewModel(
            AiPreferences aiPreferences,
            FilePreferences filePreferences,
            FieldPreferences fieldPreferences,
            BibEntryTypesManager entryTypesManager,
            DialogService dialogService,
            AiService aiService
    ) {
        this.aiPreferences = aiPreferences;
        this.filePreferences = filePreferences;
        this.fieldPreferences = fieldPreferences;
        this.entryTypesManager = entryTypesManager;
        this.dialogService = dialogService;
        this.aiService = aiService;
        this.embeddingModelCache = aiService.getEmbeddingModelCache();
        this.embeddingStore = aiService.getEmbeddingsStore();

        setupValues();
        setupBindings();
        setupListeners();
    }

    private void setupValues() {
        selectedResponseEngineKind.set(aiPreferences.getResponseEngineKind());
    }

    private void setupBindings() {
        this.embeddingModel.bind(ObservablesHelper.createObjectBinding(
                () -> EmbeddingModelFactory.create(aiPreferences, embeddingModelCache),
                aiPreferences.getEmbeddingsProperties()
        ));

        this.responseEngine.bind(ObservablesHelper.createObjectBinding(
                () -> {
                    AiAgent agent = selectedAgent.get();
                    double minScore = agent != null ? agent.ragMinScore() : AiDefaultExpertSettings.RAG_MIN_SCORE;
                    int maxResults = agent != null ? agent.ragMaxResultsCount() : AiDefaultExpertSettings.RAG_MAX_RESULTS_COUNT;
                    return ResponseEngineFactory.create(
                            selectedResponseEngineKind.get(),
                            filePreferences,
                            embeddingModel.get(),
                            embeddingStore,
                            minScore,
                            maxResults
                    );
                },
                Stream.concat(
                        aiPreferences.getResponseEngineProperties().stream(),
                        Stream.of(selectedResponseEngineKind, selectedAgent)
                ).toList()
        ));
    }

    private void setupListeners() {
        BindingsHelper.listenToListContentChanges(generateEmbeddingsTasks, this::wireTask, this::unwireTask);
    }

    private void wireTask(GenerateEmbeddingsTask task) {
        if (taskListeners.containsKey(task)) {
            return;
        }

        UiTaskExecutor.runInJavaFXThread(() -> getOrCreateRow(task.getLinkedFile()));

        ChangeListener<Object> statusListener = (_, _, _) -> processTask(task);
        taskListeners.put(task, statusListener);
        task.statusProperty().addListener(statusListener);

        processTask(task);
    }

    private void unwireTask(GenerateEmbeddingsTask task) {
        ChangeListener<? super TrackedBackgroundTask.Status> listener = taskListeners.remove(task);
        if (listener != null) {
            task.statusProperty().removeListener(listener);
        }

        UiTaskExecutor.runInJavaFXThread(() ->
                ingestionStatuses.removeIf(row -> row.getLinkedFile().equals(task.getLinkedFile()))
        );
    }

    private IngestionStatusRow getOrCreateRow(LinkedFile file) {
        return ingestionStatuses.stream()
                                .filter(row -> row.getLinkedFile().equals(file))
                                .findFirst()
                                .orElseGet(() -> {
                                    IngestionStatusRow newRow = new IngestionStatusRow(file);
                                    ingestionStatuses.add(newRow);
                                    return newRow;
                                });
    }

    private void processTask(GenerateEmbeddingsTask task) {
        UiTaskExecutor.runInJavaFXThread(() -> {
            IngestionStatusRow row = getOrCreateRow(task.getLinkedFile());

            switch (task.getStatus()) {
                case SUCCESS -> {
                    row.errorProperty().set(null);
                    row.statusProperty().set(FileStatus.INGESTED);
                }
                case ERROR -> {
                    row.errorProperty().set(task.getException());
                    row.statusProperty().set(FileStatus.ERROR_WHILE_PROCESSING);
                }
                case PENDING ->
                        row.statusProperty().set(FileStatus.PENDING);
                case PROCESSING ->
                        row.statusProperty().set(FileStatus.PROCESSING);
                case CANCELLED ->
                        row.statusProperty().set(FileStatus.CANCELLED);
            }
        });
    }

    public void exportMarkdown(Window owner) {
        List<ChatMessage> messages = chatHistory.get();

        if (messages == null || messages.isEmpty()) {
            dialogService.notify(Localization.lang("No chat history available to export"));
            return;
        }

        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.MARKDOWN)
                .withDefaultExtension(StandardFileType.MARKDOWN)
                .withInitialDirectory(Directories.getUserDirectory())
                .build();

        dialogService.showFileSaveDialog(fileDialogConfiguration, owner)
                     .ifPresent(path -> {
                         try {
                             AiChatMarkdownExporter exporter = new AiChatMarkdownExporter(entryTypesManager, fieldPreferences, aiPreferences.getMarkdownChatExportTemplate());
                             String content = exporter.export(buildMetadata(), getBibEntriesFromFullEntries(), getDatabaseModeOrDefault(), messages);
                             Files.writeString(path, content, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                             dialogService.notify(Localization.lang("Export operation finished successfully."));
                         } catch (IOException e) {
                             LOGGER.error("Problem occurred while writing the export file", e);
                             dialogService.showErrorDialogAndWait(Localization.lang("Problem occurred while writing the export file"), e);
                         }
                     });
    }

    public void exportJson(Window owner) {
        List<ChatMessage> messages = chatHistory.get();

        if (messages == null || messages.isEmpty()) {
            dialogService.notify(Localization.lang("No chat history available to export"));
            return;
        }

        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.JSON)
                .withDefaultExtension(StandardFileType.JSON)
                .withInitialDirectory(Directories.getUserDirectory())
                .build();

        dialogService.showFileSaveDialog(fileDialogConfiguration, owner)
                     .ifPresent(path -> {
                         try {
                             AiChatJsonExporter exporter = new AiChatJsonExporter(entryTypesManager, fieldPreferences);
                             String content = exporter.export(buildMetadata(), getBibEntriesFromFullEntries(), getDatabaseModeOrDefault(), messages);
                             Files.writeString(path, content, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                             dialogService.notify(Localization.lang("Export operation finished successfully."));
                         } catch (IOException e) {
                             LOGGER.error("Problem occurred while writing the export file", e);
                             dialogService.showErrorDialogAndWait(Localization.lang("Problem occurred while writing the export file"), e);
                         }
                     });
    }

    public void setResponseEngine(ResponseEngine responseEngine) {
        selectedResponseEngineKind.set(responseEngine.getKind());
    }

    public void clearChatHistory() {
        // [guard->feat~ai.chat.clear-history~1]
        boolean confirmed = dialogService.showConfirmationDialogAndWait(
                Localization.lang("Clear chat history"),
                Localization.lang("Are you sure you want to clear the chat history?")
        );

        if (confirmed) {
            chatHistory.clear();
        }
    }

    private AiMetadata buildMetadata() {
        AiAgent agent = selectedAgent.get();
        if (agent == null) {
            return new AiMetadata(null, "", Instant.now());
        }

        return new AiMetadata(agent.providerType(), agent.chatModel().getName(), Instant.now());
    }

    private List<BibEntry> getBibEntriesFromFullEntries() {
        return entries.stream()
                      .map(FullBibEntry::entry)
                      .toList();
    }

    private BibDatabaseMode getDatabaseModeOrDefault() {
        return entries.isEmpty()
               ? BibDatabaseMode.BIBTEX
               : entries.getFirst().databaseContext().getMode();
    }

    public ObservableList<IngestionStatusRow> getIngestionStatuses() {
        return ingestionStatuses;
    }

    public ListProperty<GenerateEmbeddingsTask> generateEmbeddingsTasksProperty() {
        return generateEmbeddingsTasks;
    }

    public ListProperty<FullBibEntry> entriesProperty() {
        return entries;
    }

    public ObjectProperty<ResponseEngine> responseEngineProperty() {
        return responseEngine;
    }

    public ListProperty<ResponseEngineKind> responseEngineKindsProperty() {
        return responseEngineKinds;
    }

    public ObjectProperty<ResponseEngineKind> selectedResponseEngineKindProperty() {
        return selectedResponseEngineKind;
    }

    public ObservableList<AiAgent> getAvailableAgents() {
        return aiService.getAgents();
    }

    public ObjectProperty<@Nullable AiAgent> selectedAgentProperty() {
        return selectedAgent;
    }

    public ListProperty<ChatMessage> chatHistoryProperty() {
        return chatHistory;
    }

    public static class IngestionStatusRow {
        private final LinkedFile linkedFile;
        private final ReadOnlyStringWrapper name;
        private final ObjectProperty<FileStatus> status;
        private final ObjectProperty<Exception> error;

        public IngestionStatusRow(LinkedFile linkedFile) {
            this.linkedFile = linkedFile;
            this.name = new ReadOnlyStringWrapper(linkedFile.getLink());
            this.status = new SimpleObjectProperty<>(FileStatus.PENDING);
            this.error = new SimpleObjectProperty<>();
        }

        public ReadOnlyStringWrapper nameProperty() {
            return name;
        }

        public ObjectProperty<FileStatus> statusProperty() {
            return status;
        }

        public FileStatus getStatus() {
            return status.get();
        }

        public ObjectProperty<Exception> errorProperty() {
            return error;
        }

        public Exception getError() {
            return error.get();
        }

        public LinkedFile getLinkedFile() {
            return linkedFile;
        }
    }
}
