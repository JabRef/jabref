package org.jabref.gui.ai.chat;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import org.jabref.gui.DialogService;
import org.jabref.gui.groups.GroupNodeViewModel;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.ai.chatting.InMemoryChatHistoryCache;
import org.jabref.logic.ai.embedding.AsyncEmbeddingModel;
import org.jabref.logic.ai.embedding.EmbeddingModelCache;
import org.jabref.logic.ai.ingestion.IngestionTaskAggregator;
import org.jabref.logic.ai.ingestion.repositories.IngestedDocumentsRepository;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.rag.logic.ResponseEngine;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.chatting.ChatMessage;
import org.jabref.model.ai.identifiers.FullBibEntry;
import org.jabref.model.ai.llm.LlmProviderType;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.GroupTreeNode;

import dev.langchain4j.store.embedding.EmbeddingStore;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class AiChatViewModelTest extends JavaFxTest {
    @Test
    void addingFileToSelectedEntryUpdatesChatState() {
        AiPreferences aiPreferences = spy(AiPreferences.getDefault());
        doReturn(new SimpleBooleanProperty(true)).when(aiPreferences).aiEnabledProperty();
        aiPreferences.setProviders(List.of(new LlmProvider("prov-1", "Debug", LlmProviderType.DEBUG, "")));

        EmbeddingModelCache embeddingModelCache = mock(EmbeddingModelCache.class);
        when(embeddingModelCache.getOrCreate(aiPreferences.getEmbeddingModel())).thenReturn(mock(AsyncEmbeddingModel.class));

        AiAgent agent = new AiAgent("agent-1", "Test Agent", "prov-1", "debug", "prompt", 0.7, 4096, 5, 0.5);
        AiService aiService = mock(AiService.class);
        when(aiService.getIngestionTaskAggregator()).thenReturn(mock(IngestionTaskAggregator.class));
        when(aiService.getIngestedDocumentsRepository()).thenReturn(mock(IngestedDocumentsRepository.class));
        when(aiService.getEmbeddingsStore()).thenReturn(mock(EmbeddingStore.class));
        when(aiService.getEmbeddingModelCache()).thenReturn(embeddingModelCache);
        when(aiService.getDefaultAgent()).thenReturn(Optional.of(agent));
        when(aiService.defaultAgentProperty()).thenReturn(new SimpleObjectProperty<>(agent));
        when(aiService.getAgents()).thenReturn(FXCollections.observableArrayList(agent));

        AiChatViewModel viewModel = new AiChatViewModel(
                aiPreferences,
                mock(FilePreferences.class),
                mock(DialogService.class),
                aiService,
                mock(TaskExecutor.class)
        );
        BibEntry entry = new BibEntry();
        var observableEntries = FXCollections.<FullBibEntry>observableArrayList(
                identifier -> identifier.entry().getObservables()
        );
        observableEntries.add(new FullBibEntry(new BibDatabaseContext(), entry));
        viewModel.entriesProperty().set(observableEntries);

        assertEquals(AiChatViewModel.State.NO_FILES, viewModel.stateProperty().get());

        entry.addFile(new LinkedFile("Paper", "paper.pdf", "pdf"));

        assertEquals(AiChatViewModel.State.IDLE, viewModel.stateProperty().get());
    }

    @Test
    void previousEntryLoadCannotReplaceTheSelectedChat() {
        AiPreferences preferences = spy(AiPreferences.getDefault());
        doReturn(new SimpleBooleanProperty(true)).when(preferences).aiEnabledProperty();
        InMemoryChatHistoryCache cache = mock(InMemoryChatHistoryCache.class);
        BibDatabaseContext context = new BibDatabaseContext();
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        CompletableFuture<ObservableList<ChatMessage>> firstLoad = new CompletableFuture<>();
        CompletableFuture<ObservableList<ChatMessage>> secondLoad = new CompletableFuture<>();
        when(cache.getForEntryAsync(context, first)).thenReturn(firstLoad);
        when(cache.getForEntryAsync(context, second)).thenReturn(secondLoad);
        AiEntryChatViewModel viewModel = new AiEntryChatViewModel(preferences, cache);
        ObservableList<ChatMessage> secondHistory = FXCollections.observableArrayList(ChatMessage.userMessage("second"));

        interact(() -> {
            viewModel.selectedEntryProperty().set(new FullBibEntry(context, first));
            ObservableList<FullBibEntry> firstTaskEntries = viewModel.entriesProperty().get();
            viewModel.selectedEntryProperty().set(new FullBibEntry(context, second));
            assertEquals(List.of(new FullBibEntry(context, first)), firstTaskEntries);
            assertFalse(viewModel.historyLoadedProperty().get());
            secondLoad.complete(secondHistory);
            firstLoad.complete(FXCollections.observableArrayList(ChatMessage.userMessage("first")));

            assertSame(secondHistory, viewModel.chatHistoryProperty().get());
            assertTrue(viewModel.historyLoadedProperty().get());
            viewModel.dispose();
        });
    }

    @Test
    void disposingEntryChatIgnoresItsPendingLoad() {
        AiPreferences preferences = spy(AiPreferences.getDefault());
        doReturn(new SimpleBooleanProperty(true)).when(preferences).aiEnabledProperty();
        InMemoryChatHistoryCache cache = mock(InMemoryChatHistoryCache.class);
        BibDatabaseContext context = new BibDatabaseContext();
        BibEntry entry = new BibEntry().withCitationKey("Disposed");
        CompletableFuture<ObservableList<ChatMessage>> loading = new CompletableFuture<>();
        when(cache.getForEntryAsync(context, entry)).thenReturn(loading);
        AiEntryChatViewModel viewModel = new AiEntryChatViewModel(preferences, cache);

        interact(() -> {
            viewModel.selectedEntryProperty().set(new FullBibEntry(context, entry));
            ObservableList<FullBibEntry> taskEntries = viewModel.entriesProperty().get();
            viewModel.dispose();
            loading.complete(FXCollections.observableArrayList(ChatMessage.userMessage("stale")));

            assertEquals(List.of(), viewModel.chatHistoryProperty().get());
            assertFalse(viewModel.historyLoadedProperty().get());
            assertEquals(List.of(new FullBibEntry(context, entry)), taskEntries);
        });
    }

    @Test
    void disablingAiIgnoresThePendingEntryChatLoad() {
        AiPreferences preferences = spy(AiPreferences.getDefault());
        SimpleBooleanProperty enabled = new SimpleBooleanProperty(true);
        doReturn(enabled).when(preferences).aiEnabledProperty();
        InMemoryChatHistoryCache cache = mock(InMemoryChatHistoryCache.class);
        BibDatabaseContext context = new BibDatabaseContext();
        BibEntry entry = new BibEntry().withCitationKey("Disabled");
        CompletableFuture<ObservableList<ChatMessage>> loading = new CompletableFuture<>();
        when(cache.getForEntryAsync(context, entry)).thenReturn(loading);
        AiEntryChatViewModel viewModel = new AiEntryChatViewModel(preferences, cache);

        interact(() -> {
            viewModel.selectedEntryProperty().set(new FullBibEntry(context, entry));
            enabled.set(false);
            loading.complete(FXCollections.observableArrayList(ChatMessage.userMessage("stale")));

            assertEquals(List.of(), viewModel.chatHistoryProperty().get());
            assertFalse(viewModel.historyLoadedProperty().get());
            viewModel.dispose();
        });
    }

    @Test
    void previousLibraryLoadCannotReplaceTheSelectedGroupChat() {
        AiPreferences preferences = spy(AiPreferences.getDefault());
        doReturn(new SimpleBooleanProperty(true)).when(preferences).aiEnabledProperty();
        InMemoryChatHistoryCache cache = mock(InMemoryChatHistoryCache.class);
        AiService service = mock(AiService.class);
        when(service.getChatHistoryCache()).thenReturn(cache);
        GroupTreeNode group = GroupTreeNode.fromGroup(new AllEntriesGroup("Shared name"));
        GroupNodeViewModel groupViewModel = mock(GroupNodeViewModel.class);
        when(groupViewModel.getGroupNode()).thenReturn(group);
        BibDatabaseContext firstContext = new BibDatabaseContext();
        firstContext.getMetaData().setAiLibraryId("first-library");
        BibEntry firstEntry = new BibEntry().withCitationKey("First");
        firstContext.getDatabase().insertEntry(firstEntry);
        BibDatabaseContext secondContext = new BibDatabaseContext();
        secondContext.getMetaData().setAiLibraryId("second-library");
        CompletableFuture<ObservableList<ChatMessage>> firstLoad = new CompletableFuture<>();
        CompletableFuture<ObservableList<ChatMessage>> secondLoad = new CompletableFuture<>();
        when(cache.getForGroupAsync(firstContext, group)).thenReturn(firstLoad);
        when(cache.getForGroupAsync(secondContext, group)).thenReturn(secondLoad);
        AiGroupChatViewModel viewModel = new AiGroupChatViewModel(preferences, service);
        ObservableList<ChatMessage> secondHistory = FXCollections.observableArrayList(ChatMessage.userMessage("second library"));

        interact(() -> {
            viewModel.databaseContextProperty().set(firstContext);
            viewModel.groupNodeProperty().set(groupViewModel);
            ObservableList<FullBibEntry> firstTaskEntries = viewModel.entriesProperty().get();
            viewModel.databaseContextProperty().set(secondContext);
            secondLoad.complete(secondHistory);
            firstLoad.complete(FXCollections.observableArrayList(ChatMessage.userMessage("first library")));

            assertSame(secondHistory, viewModel.chatHistoryProperty().get());
            assertTrue(viewModel.historyLoadedProperty().get());
            assertEquals(List.of(new FullBibEntry(firstContext, firstEntry)), firstTaskEntries);
        });
    }

    @Test
    void editingOrDeletingNonDefaultSelectedAgentUpdatesSelection() {
        AiPreferences aiPreferences = spy(AiPreferences.getDefault());
        doReturn(new SimpleBooleanProperty(true)).when(aiPreferences).aiEnabledProperty();
        aiPreferences.setProviders(List.of(new LlmProvider("prov-1", "Debug", LlmProviderType.DEBUG, "")));

        EmbeddingModelCache embeddingModelCache = mock(EmbeddingModelCache.class);
        when(embeddingModelCache.getOrCreate(aiPreferences.getEmbeddingModel())).thenReturn(mock(AsyncEmbeddingModel.class));

        AiAgent defaultAgent = new AiAgent("agent-1", "Default Agent", "prov-1", "debug", "prompt-1", 0.7, 4096, 5, 0.3);
        AiAgent secondaryAgent = new AiAgent("agent-2", "Secondary Agent", "prov-1", "debug", "prompt-2", 0.5, 4096, 5, 0.3);
        ObservableList<AiAgent> agentsList = FXCollections.observableArrayList(defaultAgent, secondaryAgent);

        AiService aiService = mock(AiService.class);
        when(aiService.getIngestionTaskAggregator()).thenReturn(mock(IngestionTaskAggregator.class));
        when(aiService.getIngestedDocumentsRepository()).thenReturn(mock(IngestedDocumentsRepository.class));
        when(aiService.getEmbeddingsStore()).thenReturn(mock(EmbeddingStore.class));
        when(aiService.getEmbeddingModelCache()).thenReturn(embeddingModelCache);
        when(aiService.getDefaultAgent()).thenReturn(Optional.of(defaultAgent));
        when(aiService.defaultAgentProperty()).thenReturn(new SimpleObjectProperty<>(defaultAgent));
        when(aiService.getAgents()).thenReturn(agentsList);
        when(aiService.getAgentById(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            return agentsList.stream().filter(agent -> agent.id().equals(id)).findFirst();
        });

        AiChatViewModel viewModel = new AiChatViewModel(
                aiPreferences,
                mock(FilePreferences.class),
                mock(DialogService.class),
                aiService,
                mock(TaskExecutor.class)
        );

        viewModel.selectedAgentProperty().set(secondaryAgent);
        assertEquals(secondaryAgent, viewModel.selectedAgentProperty().get());

        AiAgent updatedSecondaryAgent = new AiAgent("agent-2", "Updated Secondary", "prov-1", "debug", "updated-prompt", 0.2, 8192, 5, 0.3);
        agentsList.set(1, updatedSecondaryAgent);
        assertEquals(updatedSecondaryAgent, viewModel.selectedAgentProperty().get());

        agentsList.remove(1);
        assertEquals(defaultAgent, viewModel.selectedAgentProperty().get());
    }

    @Test
    void changingEmbeddingModelRebuildsResponseEngine() {
        AiPreferences aiPreferences = spy(AiPreferences.getDefault());
        doReturn(new SimpleBooleanProperty(true)).when(aiPreferences).aiEnabledProperty();
        aiPreferences.setProviders(List.of(new LlmProvider("prov-1", "Debug", LlmProviderType.DEBUG, "")));

        EmbeddingModelCache embeddingModelCache = mock(EmbeddingModelCache.class);
        when(embeddingModelCache.getOrCreate(anyString())).thenAnswer(_ -> mock(AsyncEmbeddingModel.class));

        AiAgent agent = new AiAgent("agent-1", "Test Agent", "prov-1", "debug", "prompt", 0.7, 4096, 5, 0.3);
        AiService aiService = mock(AiService.class);
        when(aiService.getIngestionTaskAggregator()).thenReturn(mock(IngestionTaskAggregator.class));
        when(aiService.getIngestedDocumentsRepository()).thenReturn(mock(IngestedDocumentsRepository.class));
        when(aiService.getEmbeddingsStore()).thenReturn(mock(EmbeddingStore.class));
        when(aiService.getEmbeddingModelCache()).thenReturn(embeddingModelCache);
        when(aiService.getDefaultAgent()).thenReturn(Optional.of(agent));
        when(aiService.defaultAgentProperty()).thenReturn(new SimpleObjectProperty<>(agent));
        when(aiService.getAgents()).thenReturn(FXCollections.observableArrayList(agent));

        AiChatViewModel viewModel = new AiChatViewModel(
                aiPreferences,
                mock(FilePreferences.class),
                mock(DialogService.class),
                aiService,
                mock(TaskExecutor.class)
        );

        ResponseEngine initialEngine = viewModel.responseEngineProperty().get();
        aiPreferences.setEmbeddingModel("other-embedding-model");

        assertNotSame(initialEngine, viewModel.responseEngineProperty().get());
    }
}
