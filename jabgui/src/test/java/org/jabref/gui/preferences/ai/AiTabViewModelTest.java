package org.jabref.gui.preferences.ai;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicInteger;

import org.jabref.gui.DialogService;
import org.jabref.logic.ai.embedding.EmbeddingModelMetadata;
import org.jabref.logic.ai.embedding.EmbeddingModelMetadataService;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.llm.LlmProviderType;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
class AiTabViewModelTest {

    private CliPreferences preferences;
    private AiPreferences aiPreferences;
    private AiPreferences workingAiPreferences;
    private AiModelService aiModelService;
    private EmbeddingModelMetadataService embeddingModelMetadataService;
    private DialogService dialogService;
    private AiTabViewModel viewModel;

    @BeforeEach
    void setUp() {
        embeddingModelMetadataService = mock(EmbeddingModelMetadataService.class);
        aiModelService = mock(AiModelService.class);
        dialogService = mock(DialogService.class);
        preferences = mock(CliPreferences.class);

        when(embeddingModelMetadataService.getMetadata("test-model")).thenReturn(
                Optional.of(new EmbeddingModelMetadata("test-model", OptionalLong.of(1024), OptionalInt.of(256)))
        );

        aiPreferences = AiPreferences.getDefault();
        workingAiPreferences = AiPreferences.getDefault();
        when(preferences.getAiPreferences()).thenReturn(aiPreferences);

        viewModel = new AiTabViewModel(
                preferences,
                workingAiPreferences,
                aiModelService,
                new CurrentThreadTaskExecutor(),
                embeddingModelMetadataService,
                dialogService
        );
    }

    @Test
    void setValuesPopulatesProvidersAgentsAndDefaultFlag() {
        LlmProvider provider = new LlmProvider("prov-1", "Work OpenAI", LlmProviderType.OPEN_AI, LlmProviderType.OPEN_AI.getApiUrl());
        AiAgent agent1 = new AiAgent("ag-1", "Default Agent", "prov-1", "gpt-4o", "prompt1", 0.5, 8192, 5, 0.5);
        AiAgent agent2 = new AiAgent("ag-2", "Second Agent", "prov-1", "gpt-4o-mini", "prompt2", null, 4096, 3, 0.4);
        workingAiPreferences.setAiEnabled(true);
        workingAiPreferences.setProviders(List.of(provider));
        workingAiPreferences.setAgents(List.of(agent1, agent2));
        workingAiPreferences.setDefaultAgentId("ag-2");
        workingAiPreferences.setApiKeys(Map.of("prov-1", "secret-1"));

        viewModel.setValues();

        assertTrue(viewModel.enableAi().get());
        assertEquals(1, viewModel.providersProperty().size());
        assertEquals("secret-1", viewModel.providersProperty().getFirst().getApiKey());
        assertEquals(2, viewModel.agentsProperty().size());
        assertEquals(viewModel.agentsProperty().get(1), viewModel.defaultAgentProperty().get());
        assertEquals("Work OpenAI", viewModel.agentsProperty().getFirst().getProviderLabel());
    }

    @Test
    void storeSettingsPersistsProvidersAgentsAndDefaultId() {
        viewModel.setValues();
        viewModel.enableAi().set(true);
        LlmProviderItemViewModel provider = new LlmProviderItemViewModel(
                new LlmProvider("prov-1", "Anthropic", LlmProviderType.ANTHROPIC, LlmProviderType.ANTHROPIC.getApiUrl()),
                "ant-key"
        );
        AiAgentItemViewModel agent = new AiAgentItemViewModel(
                new AiAgent("ag-1", "Claude", "prov-1", "claude-sonnet-4-6", "sys", 0.3, 10000, 4, 0.6),
                "Anthropic"
        );
        viewModel.providersProperty().add(provider);
        viewModel.agentsProperty().add(agent);
        viewModel.defaultAgentProperty().set(agent);

        viewModel.storeSettings();

        assertTrue(aiPreferences.getAiEnabled());
        assertEquals(List.of(provider.toLlmProvider()), aiPreferences.getProviders());
        assertEquals(List.of(agent.toAiAgent()), aiPreferences.getAgents());
        assertEquals("ag-1", aiPreferences.getDefaultAgentId());
        assertEquals("ant-key", aiPreferences.getApiKeyForProvider("prov-1"));
    }

    @Test
    void prepareCredentialSaveCollectsProviderAndEmbeddingApiKeys() {
        viewModel.setValues();
        LlmProviderItemViewModel provider = new LlmProviderItemViewModel(
                new LlmProvider("prov-1", "OpenAI", LlmProviderType.OPEN_AI, LlmProviderType.OPEN_AI.getApiUrl()),
                "key-1"
        );
        viewModel.providersProperty().add(provider);
        viewModel.embeddingApiKeyProperty().set("emb-key");
        when(preferences.prepareAiApiKeysSave(any())).thenReturn(mock(CliPreferences.CredentialSave.class));

        viewModel.prepareCredentialSave();

        verify(preferences).prepareAiApiKeysSave(Map.of(
                "prov-1", "key-1",
                AiPreferences.EMBEDDING_API_KEY_ID, "emb-key"
        ));
    }

    @Test
    void removeDefaultAgentPromotesLastRemainingAgent() {
        viewModel.setValues();
        AiAgentItemViewModel first = new AiAgentItemViewModel("p1");
        first.setName("First");
        AiAgentItemViewModel second = new AiAgentItemViewModel("p2");
        second.setName("Second");
        AiAgentItemViewModel third = new AiAgentItemViewModel("p3");
        third.setName("Third");
        viewModel.agentsProperty().addAll(first, second, third);
        viewModel.defaultAgentProperty().set(first);

        viewModel.removeAgent(first);

        assertEquals(2, viewModel.agentsProperty().size());
        assertEquals(third, viewModel.defaultAgentProperty().get());

        viewModel.removeAgent(third);
        assertEquals(second, viewModel.defaultAgentProperty().get());

        viewModel.removeAgent(second);
        assertNull(viewModel.defaultAgentProperty().get());
    }

    @Test
    void validateSettingsChecksEmbeddingAndRagLimitsWhenAiEnabled() {
        viewModel.setValues();
        viewModel.enableAi().set(false);
        viewModel.documentSplitterChunkSizeProperty().set(0);
        assertTrue(viewModel.validateSettings());

        viewModel.enableAi().set(true);
        assertFalse(viewModel.validateSettings());

        viewModel.documentSplitterChunkSizeProperty().set(256);
        viewModel.documentSplitterOverlapSizeProperty().set(0);
        assertTrue(viewModel.validateSettings());
    }

    @Test
    void setValuesAndStoreSettingsDeferApiKeyLookupWhenCredentialsAreUntouched() {
        AtomicInteger keyLoads = new AtomicInteger();
        LlmProvider provider = new LlmProvider("prov-1", "Work OpenAI", LlmProviderType.OPEN_AI, LlmProviderType.OPEN_AI.getApiUrl());
        workingAiPreferences.setProviders(List.of(provider));
        workingAiPreferences.resetApiKeysLoader(() -> {
            keyLoads.incrementAndGet();
            return Map.of("prov-1", "secret-1");
        });

        viewModel.setValues();
        assertEquals(0, keyLoads.get());
        assertEquals(Optional.empty(), viewModel.prepareCredentialSave());

        viewModel.enableAi().set(true);
        viewModel.storeSettings();
        assertEquals(0, keyLoads.get());

        assertEquals("secret-1", aiPreferences.getApiKeyForProvider("prov-1"));
        assertEquals(1, keyLoads.get());
    }
}
