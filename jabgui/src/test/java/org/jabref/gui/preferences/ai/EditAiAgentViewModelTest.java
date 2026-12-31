package org.jabref.gui.preferences.ai;

import java.util.List;
import java.util.Optional;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import org.jabref.logic.ai.chatting.PredefinedChatModelUtil;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.LocalizedNumbersUtils;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.llm.LlmProviderType;
import org.jabref.model.ai.llm.PredefinedChatModel;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
class EditAiAgentViewModelTest {

    private AiModelService aiModelService;
    private ObservableList<LlmProviderItemViewModel> providers;
    private ObservableList<AiAgentItemViewModel> existingAgents;

    @BeforeEach
    void setUp() {
        aiModelService = mock(AiModelService.class);
        providers = FXCollections.observableArrayList();
        existingAgents = FXCollections.observableArrayList();

        LlmProviderItemViewModel openAi = new LlmProviderItemViewModel();
        openAi.setLabel("OpenAI");
        openAi.setType(LlmProviderType.OPEN_AI);
        openAi.setApiKey("sk-123");
        providers.add(openAi);
    }

    // [utest->req~ai.expert-settings.chat-inference-global.temperature~1]
    @Test
    void emptyTemperatureStoresNullAndValidates() {
        AiAgentItemViewModel item = new AiAgentItemViewModel("default prompt");
        EditAiAgentViewModel viewModel = new EditAiAgentViewModel(
                item,
                providers,
                existingAgents,
                aiModelService,
                new CurrentThreadTaskExecutor(),
                "default prompt",
                TokenEstimatorKind.AVERAGE
        );
        viewModel.nameProperty().set("Researcher");
        viewModel.chatModelProperty().set("gpt-4o");
        viewModel.temperatureProperty().set("");

        assertTrue(viewModel.validationStatus().isValid());
        viewModel.storeSettings();
        assertEquals(Optional.empty(), item.getTemperature());
    }

    @Test
    void invalidRagMinScoreFailsValidation() {
        AiAgentItemViewModel item = new AiAgentItemViewModel("default prompt");
        EditAiAgentViewModel viewModel = new EditAiAgentViewModel(
                item,
                providers,
                existingAgents,
                aiModelService,
                new CurrentThreadTaskExecutor(),
                "default prompt",
                TokenEstimatorKind.AVERAGE
        );
        viewModel.nameProperty().set("Researcher");
        viewModel.chatModelProperty().set("gpt-4o");
        viewModel.ragMinScoreProperty().set("1.5");

        assertFalse(viewModel.validationStatus().isValid());
    }

    @Test
    void selectingDebugProviderSetsDebugModel() {
        LlmProviderItemViewModel debugProvider = new LlmProviderItemViewModel();
        debugProvider.setLabel("Debug");
        debugProvider.setType(LlmProviderType.DEBUG);
        providers.add(debugProvider);

        AiAgentItemViewModel item = new AiAgentItemViewModel("default prompt");
        EditAiAgentViewModel viewModel = new EditAiAgentViewModel(
                item,
                providers,
                existingAgents,
                aiModelService,
                new CurrentThreadTaskExecutor(),
                "default prompt",
                TokenEstimatorKind.AVERAGE
        );
        viewModel.selectedProviderProperty().set(debugProvider);

        assertTrue(viewModel.disableChatModelAndConnectionProperty().get());
        assertEquals(PredefinedChatModel.DEBUG.getName(), viewModel.chatModelProperty().get());
    }

    @Test
    void defaultTemperatureAndRagMinScoreFormatCleanly() {
        AiAgentItemViewModel item = new AiAgentItemViewModel("default prompt");
        EditAiAgentViewModel viewModel = new EditAiAgentViewModel(
                item,
                providers,
                existingAgents,
                aiModelService,
                new CurrentThreadTaskExecutor(),
                "default prompt",
                TokenEstimatorKind.AVERAGE
        );

        assertEquals(LocalizedNumbersUtils.doubleToString(0.7), viewModel.temperatureProperty().get());
        assertEquals(LocalizedNumbersUtils.doubleToString(0.3), viewModel.ragMinScoreProperty().get());
    }

    @Test
    void editingExistingAgentPreservesCustomContextWindowSizeUntilModelChanges() {
        when(aiModelService.getStaticModels(LlmProviderType.OPEN_AI)).thenReturn(List.of("gpt-4o", "gpt-4o-mini"));
        when(aiModelService.getAvailableModels(any(), anyString(), anyString())).thenReturn(List.of("gpt-4o", "gpt-4o-mini"));

        LlmProviderItemViewModel openAi = providers.getFirst();
        AiAgent existingAgent = new AiAgent(
                "agent-1",
                "Custom Context Agent",
                openAi.getId(),
                "gpt-4o",
                "default prompt",
                0.7,
                16384,
                5,
                0.3
        );
        AiAgentItemViewModel item = new AiAgentItemViewModel(existingAgent, openAi.getLabel());

        EditAiAgentViewModel viewModel = new EditAiAgentViewModel(
                item,
                providers,
                existingAgents,
                aiModelService,
                new CurrentThreadTaskExecutor(),
                "default prompt",
                TokenEstimatorKind.AVERAGE
        );

        assertEquals(16384, viewModel.contextWindowSizeProperty().get());

        viewModel.chatModelProperty().set("gpt-4o-mini");

        assertEquals(
                PredefinedChatModelUtil.getContextWindowSize(LlmProviderType.OPEN_AI, "gpt-4o-mini"),
                viewModel.contextWindowSizeProperty().get()
        );
    }
}
