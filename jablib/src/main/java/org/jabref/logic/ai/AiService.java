package org.jabref.logic.ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.chatting.InMemoryChatHistoryCache;
import org.jabref.logic.ai.chatting.migrations.ChatHistoryMigrationV1;
import org.jabref.logic.ai.chatting.repositories.ChatHistoryRepository;
import org.jabref.logic.ai.chatting.repositories.MVStoreChatHistoryRepository;
import org.jabref.logic.ai.chatting.util.ChatModelFactory;
import org.jabref.logic.ai.embedding.AsyncEmbeddingModel;
import org.jabref.logic.ai.embedding.EmbeddingModelCache;
import org.jabref.logic.ai.embedding.EmbeddingModelFactory;
import org.jabref.logic.ai.embedding.EmbeddingModelMetadataService;
import org.jabref.logic.ai.embedding.MVStoreEmbeddingStore;
import org.jabref.logic.ai.ingestion.IngestionTaskAggregator;
import org.jabref.logic.ai.ingestion.listeners.GenerateEmbeddingsAiDatabaseListener;
import org.jabref.logic.ai.ingestion.logic.EmbeddingsCleaner;
import org.jabref.logic.ai.ingestion.logic.documentsplitting.DocumentSplitter;
import org.jabref.logic.ai.ingestion.repositories.IngestedDocumentsRepository;
import org.jabref.logic.ai.ingestion.repositories.MVStoreIngestedDocumentsRepository;
import org.jabref.logic.ai.ingestion.util.DocumentSplitterFactory;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.preferences.StoredAiAgent;
import org.jabref.logic.ai.preferences.StoredLlmProvider;
import org.jabref.logic.ai.summarization.InMemorySummaryCache;
import org.jabref.logic.ai.summarization.SummarizationTaskAggregator;
import org.jabref.logic.ai.summarization.listeners.GenerateSummaryAiDatabaseListener;
import org.jabref.logic.ai.summarization.logic.summarizationalgorithms.Summarizator;
import org.jabref.logic.ai.summarization.migration.SummariesMigrationV1;
import org.jabref.logic.ai.summarization.repositories.MVStoreSummariesRepository;
import org.jabref.logic.ai.summarization.repositories.SummariesRepository;
import org.jabref.logic.ai.summarization.util.SummarizatorFactory;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.Directories;
import org.jabref.logic.util.NotificationService;
import org.jabref.logic.util.ObservablesHelper;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// The main class for the AI functionality.
/// Holds all the AI components: LLM agents, embedding model, chat history, summaries, and caches.
public class AiService implements AutoCloseable {
    public static final String VERSION = "2";

    private static final Logger LOGGER = LoggerFactory.getLogger(AiService.class);

    private static final String CHAT_HISTORY_FILE_NAME = "chat-histories.mv";
    private static final String EMBEDDINGS_FILE_NAME = "embeddings.mv";
    private static final String FULLY_INGESTED_FILE_NAME = "fully-ingested.mv";
    private static final String SUMMARIES_FILE_NAME = "summaries.mv";

    private final AiPreferences aiPreferences;
    private final TaskExecutor taskExecutor;
    private final NotificationService notificationService;

    private final Set<BibDatabaseContext> openLibraries = Collections.newSetFromMap(new ConcurrentHashMap<>());

    // Chatting / agent components
    private final MVStoreChatHistoryRepository mvStoreChatHistoryRepository;
    private final InMemoryChatHistoryCache inMemoryChatHistoryCache;
    private final ObservableList<AiAgent> agents = FXCollections.observableArrayList();
    private final ObjectProperty<@Nullable AiAgent> defaultAgent = new SimpleObjectProperty<>();
    private final AiModelService modelService;

    // Ingestion components
    private final EmbeddingModelCache embeddingModelCache;
    private final MVStoreEmbeddingStore mvStoreEmbeddingStore;
    private final MVStoreIngestedDocumentsRepository mvStoreIngestedDocumentsRepository;
    private final IngestionTaskAggregator ingestionTaskAggregator;
    private final EmbeddingsCleaner embeddingsCleaner;
    private final GenerateEmbeddingsAiDatabaseListener generateEmbeddingsAiDatabaseListener;
    private final ObjectProperty<DocumentSplitter> currentDocumentSplitter = new SimpleObjectProperty<>();
    private final ObjectProperty<AsyncEmbeddingModel> currentEmbeddingModel = new SimpleObjectProperty<>();

    // Summarization components
    private final MVStoreSummariesRepository mvStoreSummariesRepository;
    private final InMemorySummaryCache inMemorySummaryCache;
    private final SummarizationTaskAggregator summarizationTaskAggregator;
    private final GenerateSummaryAiDatabaseListener generateSummaryAiDatabaseListener;
    private final ObjectProperty<Summarizator> currentSummarizator = new SimpleObjectProperty<>();

    private final EmbeddingModelMetadataService embeddingModelMetadataService;

    public AiService(
            AiPreferences aiPreferences,
            FilePreferences filePreferences,
            NotificationService notificationService,
            TaskExecutor taskExecutor
    ) {
        this.aiPreferences = aiPreferences;
        this.taskExecutor = taskExecutor;
        this.notificationService = notificationService;
        this.embeddingModelMetadataService = new EmbeddingModelMetadataService(aiPreferences);

        // Chatting / agent components
        this.mvStoreChatHistoryRepository = new MVStoreChatHistoryRepository(
                Directories.getAiFilesDirectory().resolve(CHAT_HISTORY_FILE_NAME),
                notificationService
        );
        this.inMemoryChatHistoryCache = new InMemoryChatHistoryCache(mvStoreChatHistoryRepository);
        this.modelService = new AiModelService();
        rebuildAgents();
        ObservablesHelper.onChange(aiPreferences.getAgentsProperties(), this::rebuildAgents);

        // Ingestion components
        this.embeddingModelCache = new EmbeddingModelCache(aiPreferences, notificationService, taskExecutor, embeddingModelMetadataService);
        this.mvStoreEmbeddingStore = new MVStoreEmbeddingStore(
                Directories.getAiFilesDirectory().resolve(EMBEDDINGS_FILE_NAME),
                notificationService
        );
        this.mvStoreIngestedDocumentsRepository = new MVStoreIngestedDocumentsRepository(
                notificationService,
                Directories.getAiFilesDirectory().resolve(FULLY_INGESTED_FILE_NAME)
        );
        this.ingestionTaskAggregator = new IngestionTaskAggregator(taskExecutor);
        this.embeddingsCleaner = new EmbeddingsCleaner(
                aiPreferences,
                mvStoreEmbeddingStore,
                mvStoreIngestedDocumentsRepository
        );
        this.generateEmbeddingsAiDatabaseListener = new GenerateEmbeddingsAiDatabaseListener(
                aiPreferences,
                filePreferences,
                mvStoreIngestedDocumentsRepository,
                mvStoreEmbeddingStore,
                embeddingModelCache,
                ingestionTaskAggregator
        );
        this.currentEmbeddingModel.bind(ObservablesHelper.createObjectBinding(
                () -> EmbeddingModelFactory.create(aiPreferences, this.embeddingModelCache),
                aiPreferences.getEmbeddingsProperties()
        ));

        this.currentDocumentSplitter.bind(ObservablesHelper.createObjectBinding(
                () -> DocumentSplitterFactory.create(aiPreferences),
                aiPreferences.getDocumentSplitterProperties()
        ));

        // Summarization components
        this.mvStoreSummariesRepository = new MVStoreSummariesRepository(
                notificationService,
                Directories.getAiFilesDirectory().resolve(SUMMARIES_FILE_NAME)
        );
        this.inMemorySummaryCache = new InMemorySummaryCache(mvStoreSummariesRepository);
        this.summarizationTaskAggregator = new SummarizationTaskAggregator(taskExecutor, inMemorySummaryCache);
        this.generateSummaryAiDatabaseListener = new GenerateSummaryAiDatabaseListener(
                aiPreferences,
                filePreferences,
                summarizationTaskAggregator,
                this.defaultAgent
        );
        this.currentSummarizator.bind(ObservablesHelper.createObjectBinding(
                () -> SummarizatorFactory.create(aiPreferences),
                aiPreferences.getSummarizatorProperties()
        ));

        this.aiPreferences.aiEnabledProperty().addListener((_, _, enabled) -> {
            if (enabled) {
                openLibraries.forEach(this::initializeAiForLibrary);
            }
        });
    }

    private void rebuildAgents() {
        List<AiAgent> built = new ArrayList<>();
        for (StoredAiAgent storedAgent : aiPreferences.getAgents()) {
            StoredLlmProvider provider = aiPreferences.getProvider(storedAgent.providerId()).orElse(null);
            if (provider == null) {
                continue;
            }
            ChatModel chatModel = ChatModelFactory.create(
                    provider,
                    storedAgent,
                    aiPreferences.getApiKeyForProvider(provider.id()),
                    aiPreferences.getTokenEstimatorKind()
            );
            built.add(new AiAgent(
                    storedAgent.id(),
                    storedAgent.name(),
                    provider.label(),
                    provider.type(),
                    chatModel,
                    storedAgent.systemPrompt(),
                    storedAgent.temperature(),
                    storedAgent.contextWindowSize(),
                    storedAgent.ragMaxResultsCount(),
                    storedAgent.ragMinScore()
            ));
        }

        agents.setAll(built);

        String defaultId = aiPreferences.getDefaultAgentId();
        AiAgent resolvedDefault = built.stream()
                                       .filter(agent -> agent.id().equals(defaultId))
                                       .findFirst()
                                       .orElse(built.isEmpty() ? null : built.getLast());
        defaultAgent.set(resolvedDefault);
    }

    public void setupDatabase(BibDatabaseContext context, boolean isDummyContext) {
        generateEmbeddingsAiDatabaseListener.setupDatabase(context);
        generateSummaryAiDatabaseListener.setupDatabase(context);

        if (!isDummyContext) {
            openLibraries.add(context);
            if (aiPreferences.getAiEnabled()) {
                initializeAiForLibrary(context);
            }
        }
    }

    private void initializeAiForLibrary(BibDatabaseContext context) {
        ensureAiLibraryIdPresent(context);
        BackgroundTask.wrap(() -> migrateDatabase(context))
                      .executeWith(taskExecutor);
    }

    private void ensureAiLibraryIdPresent(BibDatabaseContext bibDatabaseContext) {
        if (bibDatabaseContext.getMetaData().getAiLibraryId().isEmpty()) {
            bibDatabaseContext.getMetaData().setEventPropagation(false);

            // Adding a `finally` block just in case an error occurs when calling `setLibraryId`.
            try {
                bibDatabaseContext.getMetaData().setAiLibraryId(UUID.randomUUID().toString());
            } finally {
                bibDatabaseContext.getMetaData().setEventPropagation(true);
            }
        }
    }

    private void migrateDatabase(BibDatabaseContext context) {
        synchronized (mvStoreChatHistoryRepository) {
            ChatHistoryMigrationV1.migrate(
                    context,
                    mvStoreChatHistoryRepository,
                    notificationService
            );
        }

        SummariesMigrationV1.migrate(
                context,
                mvStoreSummariesRepository,
                notificationService
        );
    }

    public ChatHistoryRepository getChatHistoryRepository() {
        return mvStoreChatHistoryRepository;
    }

    public InMemoryChatHistoryCache getChatHistoryCache() {
        return inMemoryChatHistoryCache;
    }

    /// Releases chat cache retention and open-library tracking for a closed library.
    public void releaseLibrary(BibDatabaseContext context) {
        openLibraries.remove(context);
        inMemoryChatHistoryCache.releaseLibrary(context);
    }

    public ObservableList<AiAgent> getAgents() {
        return agents;
    }

    public ReadOnlyObjectProperty<@Nullable AiAgent> defaultAgentProperty() {
        return defaultAgent;
    }

    public @Nullable AiAgent getDefaultAgent() {
        return defaultAgent.get();
    }

    public @Nullable ChatModel getDefaultChatModel() {
        AiAgent agent = defaultAgent.get();
        return agent == null ? null : agent.chatModel();
    }

    public @Nullable AiAgent getAgentById(String agentId) {
        return agents.stream()
                     .filter(agent -> agent.id().equals(agentId))
                     .findFirst()
                     .orElse(null);
    }

    public AiModelService getModelService() {
        return modelService;
    }

    public EmbeddingModelCache getEmbeddingModelCache() {
        return embeddingModelCache;
    }

    public EmbeddingStore<TextSegment> getEmbeddingsStore() {
        return mvStoreEmbeddingStore;
    }

    public IngestedDocumentsRepository getIngestedDocumentsRepository() {
        return mvStoreIngestedDocumentsRepository;
    }

    public IngestionTaskAggregator getIngestionTaskAggregator() {
        return ingestionTaskAggregator;
    }

    public EmbeddingsCleaner getEmbeddingsCleaner() {
        return embeddingsCleaner;
    }

    public DocumentSplitter getCurrentDocumentSplitter() {
        return currentDocumentSplitter.get();
    }

    public AsyncEmbeddingModel getCurrentEmbeddingModel() {
        return currentEmbeddingModel.get();
    }

    public EmbeddingModelMetadataService getEmbeddingModelMetadataService() {
        return embeddingModelMetadataService;
    }

    public SummariesRepository getSummariesRepository() {
        return mvStoreSummariesRepository;
    }

    public InMemorySummaryCache getSummaryCache() {
        return inMemorySummaryCache;
    }

    public SummarizationTaskAggregator getSummarizationTaskAggregator() {
        return summarizationTaskAggregator;
    }

    public Summarizator getCurrentSummarizator() {
        return currentSummarizator.get();
    }

    @Override
    public void close() {
        // Each step is isolated so that one failure cannot skip the flush of the others
        closeQuietly(generateSummaryAiDatabaseListener);
        closeQuietly(generateEmbeddingsAiDatabaseListener);

        // Flush caches to repositories (chat history handles smart transfers)
        closeQuietly(inMemoryChatHistoryCache::close);
        closeQuietly(inMemorySummaryCache::close);

        closeQuietly(embeddingModelCache);

        closeQuietly(mvStoreSummariesRepository);
        closeQuietly(mvStoreChatHistoryRepository);
        closeQuietly(mvStoreEmbeddingStore);
        closeQuietly(mvStoreIngestedDocumentsRepository);
    }

    private static void closeQuietly(AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Exception e) {
            LOGGER.error("Error while closing {}", closeable, e);
        }
    }
}
