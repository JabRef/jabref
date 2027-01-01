package org.jabref.gui.preferences.ai;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.model.ai.llm.LlmProviderType;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@NullMarked
class EditLlmProviderViewModelTest {

    private AiModelService aiModelService;
    private ObservableList<LlmProviderItemViewModel> existingProviders;

    @BeforeEach
    void setUp() {
        aiModelService = mock(AiModelService.class);
        existingProviders = FXCollections.observableArrayList();
    }

    @Test
    void debugProviderDisablesUrlKeyAndTestConnection() {
        LlmProviderItemViewModel item = new LlmProviderItemViewModel();
        EditLlmProviderViewModel viewModel = new EditLlmProviderViewModel(
                item,
                existingProviders,
                aiModelService,
                new CurrentThreadTaskExecutor()
        );

        viewModel.labelProperty().set("Debug");
        viewModel.typeProperty().set(LlmProviderType.DEBUG);

        assertTrue(viewModel.disableApiBaseUrlProperty().get());
        assertTrue(viewModel.disableApiKeyProperty().get());
        assertTrue(viewModel.disableConnectionTestProperty().get());
        assertTrue(viewModel.validationStatus().isValid());
    }

    @Test
    void duplicateLabelIsRejected() {
        LlmProviderItemViewModel existing = new LlmProviderItemViewModel();
        existing.setLabel("Work OpenAI");
        existingProviders.add(existing);

        LlmProviderItemViewModel item = new LlmProviderItemViewModel();
        EditLlmProviderViewModel viewModel = new EditLlmProviderViewModel(
                item,
                existingProviders,
                aiModelService,
                new CurrentThreadTaskExecutor()
        );
        viewModel.labelProperty().set("work openai");
        viewModel.typeProperty().set(LlmProviderType.OPEN_AI);
        viewModel.apiKeyProperty().set("sk-test");

        assertFalse(viewModel.validationStatus().isValid());

        viewModel.labelProperty().set("Personal OpenAI");
        assertTrue(viewModel.validationStatus().isValid());
    }

    @Test
    void connectionCallsProviderTestAndSetsSuccessState() throws Exception {
        LlmProviderItemViewModel item = new LlmProviderItemViewModel();
        EditLlmProviderViewModel viewModel = new EditLlmProviderViewModel(
                item,
                existingProviders,
                aiModelService,
                new CurrentThreadTaskExecutor()
        );
        viewModel.labelProperty().set("Local");
        viewModel.typeProperty().set(LlmProviderType.OPEN_AI_COMPATIBLE);
        viewModel.apiBaseUrlProperty().set("http://localhost:11434/v1");

        viewModel.testConnection();

        verify(aiModelService).testProviderConnection(LlmProviderType.OPEN_AI_COMPATIBLE, "http://localhost:11434/v1", "");
        assertEquals(ConnectionTestState.SUCCESS, viewModel.connectionTestStateProperty().get());
    }

    @Test
    void apiBaseUrlAndApiKeyValidatorsReactToProviderTypeAndInputs() {
        LlmProviderItemViewModel item = new LlmProviderItemViewModel();
        EditLlmProviderViewModel viewModel = new EditLlmProviderViewModel(
                item,
                existingProviders,
                aiModelService,
                new CurrentThreadTaskExecutor()
        );
        viewModel.labelProperty().set("Provider");

        viewModel.typeProperty().set(LlmProviderType.OPEN_AI);
        viewModel.apiKeyProperty().set("");
        assertFalse(viewModel.apiKeyValidation().isValid());

        viewModel.apiKeyProperty().set("sk-123");
        assertTrue(viewModel.apiKeyValidation().isValid());

        viewModel.typeProperty().set(LlmProviderType.OPEN_AI_COMPATIBLE);
        viewModel.apiKeyProperty().set("");
        viewModel.apiBaseUrlProperty().set("");
        assertTrue(viewModel.apiKeyValidation().isValid());
        assertFalse(viewModel.apiBaseUrlValidation().isValid());

        viewModel.apiBaseUrlProperty().set("http://localhost:11434/v1");
        assertTrue(viewModel.apiBaseUrlValidation().isValid());
        assertTrue(viewModel.validationStatus().isValid());
    }
}
