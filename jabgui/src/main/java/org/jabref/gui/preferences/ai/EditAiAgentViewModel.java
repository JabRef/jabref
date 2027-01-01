package org.jabref.gui.preferences.ai;

import java.util.List;
import java.util.Objects;

import javafx.beans.binding.BooleanExpression;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ListProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import org.jabref.gui.util.BindingsHelper;
import org.jabref.logic.ai.chatting.PredefinedChatModelUtil;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.ai.models.FetchAiModelsBackgroundTask;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.LocalizedNumbersUtils;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.ai.llm.LlmProviderType;
import org.jabref.model.ai.llm.PredefinedChatModel;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import de.saxsys.mvvmfx.utils.validation.CompositeValidator;
import de.saxsys.mvvmfx.utils.validation.FunctionBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ValidationMessage;
import de.saxsys.mvvmfx.utils.validation.ValidationStatus;
import de.saxsys.mvvmfx.utils.validation.Validator;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@NullMarked
public class EditAiAgentViewModel {
    private static final Logger LOGGER = LoggerFactory.getLogger(EditAiAgentViewModel.class);

    private final AiAgentItemViewModel item;
    private final ObservableList<LlmProviderItemViewModel> providers;
    private final AiModelService aiModelService;
    private final TaskExecutor taskExecutor;
    private final String defaultSystemPrompt;
    private final TokenEstimatorKind tokenEstimatorKind;

    private final StringProperty name = new SimpleStringProperty("");
    private final ObjectProperty<@Nullable LlmProviderItemViewModel> selectedProvider = new SimpleObjectProperty<>();
    private final ListProperty<String> availableChatModels = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final StringProperty chatModel = new SimpleStringProperty("");
    private final StringProperty systemPrompt = new SimpleStringProperty("");
    private final StringProperty temperature = new SimpleStringProperty("");
    private final IntegerProperty contextWindowSize = new SimpleIntegerProperty();
    private final IntegerProperty ragMaxResultsCount = new SimpleIntegerProperty();
    private final StringProperty ragMinScore = new SimpleStringProperty("");

    private final BooleanExpression disableChatModelAndConnection;
    private final BooleanExpression disableConnectionTest;

    private final ObjectProperty<ConnectionTestState> connectionTestState = new SimpleObjectProperty<>(ConnectionTestState.IDLE);
    private final StringProperty connectionTestDetails = new SimpleStringProperty("");

    private String lastCommittedChatModel;
    private boolean updatingAvailableModels;

    private final Validator nameValidator;
    private final Validator providerValidator;
    private final Validator chatModelValidator;
    private final Validator temperatureTypeValidator;
    private final Validator temperatureRangeValidator;
    private final Validator contextWindowSizeValidator;
    private final Validator ragMaxResultsCountValidator;
    private final Validator ragMinScoreTypeValidator;
    private final Validator ragMinScoreRangeValidator;
    private final CompositeValidator compositeValidator = new CompositeValidator();

    public EditAiAgentViewModel(
            AiAgentItemViewModel item,
            ObservableList<LlmProviderItemViewModel> providers,
            ObservableList<AiAgentItemViewModel> existingAgents,
            AiModelService aiModelService,
            TaskExecutor taskExecutor,
            String defaultSystemPrompt,
            TokenEstimatorKind tokenEstimatorKind
    ) {
        this.item = item;
        this.providers = providers;
        this.aiModelService = aiModelService;
        this.taskExecutor = taskExecutor;
        this.defaultSystemPrompt = defaultSystemPrompt;
        this.tokenEstimatorKind = tokenEstimatorKind;

        this.name.set(item.getName());
        this.lastCommittedChatModel = item.getChatModel();
        this.chatModel.set(item.getChatModel());
        this.systemPrompt.set(item.getSystemPrompt());
        this.temperature.set(item.getTemperature().map(LocalizedNumbersUtils::doubleToString).orElse(""));
        this.contextWindowSize.set(item.getContextWindowSize());
        this.ragMaxResultsCount.set(item.getRagMaxResultsCount());
        this.ragMinScore.set(LocalizedNumbersUtils.doubleToString(item.getRagMinScore()));

        providers.stream()
                 .filter(provider -> provider.getId().equals(item.getProviderId()))
                 .findFirst()
                 .ifPresentOrElse(
                         this.selectedProvider::set,
                         () -> {
                             if (!providers.isEmpty()) {
                                 this.selectedProvider.set(providers.getFirst());
                             }
                         }
                 );

        BooleanExpression hasInteractiveModelSelection = BooleanExpression.booleanExpression(
                selectedProvider.map(provider -> provider.getType() != LlmProviderType.DEBUG).orElse(false)
        );
        BooleanExpression providerSupportsConnectionTest = BooleanExpression.booleanExpression(
                selectedProvider.map(provider -> provider.getType().supportsConnectionTest()).orElse(false)
        );
        BooleanExpression chatModelBlank = BooleanExpression.booleanExpression(
                chatModel.map(StringUtil::isBlank).orElse(true)
        );

        this.disableChatModelAndConnection = hasInteractiveModelSelection.not();
        this.disableConnectionTest = providerSupportsConnectionTest.not()
                                                                   .or(chatModelBlank)
                                                                   .or(connectionTestState.isEqualTo(ConnectionTestState.TESTING));

        this.selectedProvider.addListener((_, _, newProvider) -> onProviderChanged(newProvider));
        this.chatModel.addListener((_, _, newModel) -> {
            if (updatingAvailableModels) {
                return;
            }
            String normalized = newModel == null ? "" : newModel;
            if (normalized.equals(lastCommittedChatModel)) {
                return;
            }
            lastCommittedChatModel = normalized;
            LlmProviderItemViewModel provider = selectedProvider.get();
            if (provider != null && !StringUtil.isBlank(normalized)) {
                contextWindowSize.set(PredefinedChatModelUtil.getContextWindowSize(provider.getType(), normalized));
            }
        });

        BindingsHelper.listen(() -> {
            connectionTestState.set(ConnectionTestState.IDLE);
            connectionTestDetails.set("");
        }, selectedProvider, chatModel, temperature, contextWindowSize);

        onProviderChanged(selectedProvider.get());

        this.nameValidator = new FunctionBasedValidator<>(
                name,
                value -> !StringUtil.isBlank(value) && existingAgents.stream()
                                                                     .filter(other -> other != item)
                                                                     .noneMatch(other -> other.getName().trim().equalsIgnoreCase(value.trim())),
                ValidationMessage.error(Localization.lang("A unique agent name has to be provided"))
        );

        this.providerValidator = new FunctionBasedValidator<>(
                selectedProvider,
                Objects::nonNull,
                ValidationMessage.error(Localization.lang("An LLM provider has to be selected"))
        );

        this.chatModelValidator = new FunctionBasedValidator<>(
                chatModel,
                value -> !StringUtil.isBlank(value),
                ValidationMessage.error(Localization.lang("Chat model has to be provided"))
        );

        this.temperatureTypeValidator = new FunctionBasedValidator<>(
                temperature,
                temp -> StringUtil.isBlank(temp) || LocalizedNumbersUtils.stringToDouble(temp).isPresent(),
                ValidationMessage.error(Localization.lang("Temperature must be a number"))
        );

        this.temperatureRangeValidator = new FunctionBasedValidator<>(
                temperature,
                temp -> StringUtil.isBlank(temp) || LocalizedNumbersUtils.stringToDouble(temp).map(t -> t >= 0 && t <= 2).orElse(false),
                ValidationMessage.error(Localization.lang("Temperature must be between 0 and 2"))
        );

        this.contextWindowSizeValidator = new FunctionBasedValidator<>(
                contextWindowSize,
                size -> size.intValue() > 0,
                ValidationMessage.error(Localization.lang("Context window size must be greater than 0"))
        );

        this.ragMaxResultsCountValidator = new FunctionBasedValidator<>(
                ragMaxResultsCount,
                count -> count.intValue() > 0,
                ValidationMessage.error(Localization.lang("RAG maximum results count must be greater than 0"))
        );

        this.ragMinScoreTypeValidator = new FunctionBasedValidator<>(
                ragMinScore,
                score -> !StringUtil.isBlank(score) && LocalizedNumbersUtils.stringToDouble(score).isPresent(),
                ValidationMessage.error(Localization.lang("RAG minimum score must be a number"))
        );

        this.ragMinScoreRangeValidator = new FunctionBasedValidator<>(
                ragMinScore,
                score -> LocalizedNumbersUtils.stringToDouble(score).map(s -> s >= 0 && s <= 1).orElse(false),
                ValidationMessage.error(Localization.lang("RAG minimum score must be between 0 and 1"))
        );

        compositeValidator.addValidators(
                nameValidator,
                providerValidator,
                chatModelValidator,
                temperatureTypeValidator,
                temperatureRangeValidator,
                contextWindowSizeValidator,
                ragMaxResultsCountValidator,
                ragMinScoreTypeValidator,
                ragMinScoreRangeValidator
        );
    }

    private void onProviderChanged(@Nullable LlmProviderItemViewModel provider) {
        if (provider == null) {
            availableChatModels.clear();
            return;
        }

        String previousModel = chatModel.get();
        if (provider.getType() == LlmProviderType.DEBUG) {
            availableChatModels.setAll(List.of(PredefinedChatModel.DEBUG.getName()));
            chatModel.set(PredefinedChatModel.DEBUG.getName());
            return;
        }

        List<String> staticModels = aiModelService.getStaticModels(provider.getType());
        updatingAvailableModels = true;
        try {
            availableChatModels.setAll(staticModels);
            chatModel.set(previousModel);
        } finally {
            updatingAvailableModels = false;
        }

        new FetchAiModelsBackgroundTask(aiModelService, provider.getType(), provider.getApiBaseUrl(), provider.getApiKey())
                .onSuccess(models -> {
                    if (selectedProvider.get() == provider) {
                        String current = chatModel.get();
                        updatingAvailableModels = true;
                        try {
                            availableChatModels.setAll(models);
                            chatModel.set(current);
                        } finally {
                            updatingAvailableModels = false;
                        }
                    }
                })
                .onFailure(e -> LOGGER.debug("Failed to fetch models for provider {}", provider.getLabel(), e))
                .executeWith(taskExecutor);
    }

    public void testConnection() {
        LlmProviderItemViewModel provider = selectedProvider.get();
        if (provider == null || !provider.getType().supportsConnectionTest()) {
            return;
        }

        String modelName = chatModel.get();
        @Nullable Double tempValue = StringUtil.isBlank(temperature.get())
                                     ? null
                                     : LocalizedNumbersUtils.stringToDouble(temperature.get()).orElse(null);
        int contextWindow = contextWindowSize.get();

        BackgroundTask.wrap(() -> aiModelService.testConnection(
                              provider.getType(),
                              modelName,
                              provider.getApiKey(),
                              tempValue,
                              provider.getApiBaseUrl(),
                              contextWindow,
                              tokenEstimatorKind
                      ))
                      .onRunning(() -> {
                          connectionTestState.set(ConnectionTestState.TESTING);
                          connectionTestDetails.set("");
                      })
                      .onSuccess(_ -> connectionTestState.set(ConnectionTestState.SUCCESS))
                      .onFailure(exception -> {
                          LOGGER.debug("AI agent connection test failed", exception);
                          connectionTestDetails.set(AiModelService.isModelNotFound(exception)
                                                    ? Localization.lang("The model %0 was not found on the server. If you use Ollama, download it with: %1", modelName, "ollama pull " + modelName)
                                                    : Objects.toString(exception.getMessage(), exception.getClass().getSimpleName()));
                          connectionTestState.set(ConnectionTestState.FAILED);
                      })
                      .executeWith(taskExecutor);
    }

    public void resetSystemPrompt() {
        systemPrompt.set(defaultSystemPrompt);
    }

    public void storeSettings() {
        LlmProviderItemViewModel provider = selectedProvider.get();
        item.setName(name.get().trim());
        if (provider != null) {
            item.setProviderId(provider.getId());
            item.setProviderLabel(provider.getLabel());
        }
        item.setChatModel(chatModel.get().trim());
        item.setSystemPrompt(systemPrompt.get());
        item.setTemperature(StringUtil.isBlank(temperature.get())
                            ? null
                            : LocalizedNumbersUtils.stringToDouble(temperature.get()).orElse(null));
        item.setContextWindowSize(contextWindowSize.get());
        item.setRagMaxResultsCount(ragMaxResultsCount.get());
        item.setRagMinScore(LocalizedNumbersUtils.stringToDouble(ragMinScore.get()).orElse(item.getRagMinScore()));
    }

    public StringProperty nameProperty() {
        return name;
    }

    public ObservableList<LlmProviderItemViewModel> providersProperty() {
        return providers;
    }

    public ObjectProperty<@Nullable LlmProviderItemViewModel> selectedProviderProperty() {
        return selectedProvider;
    }

    public ListProperty<String> availableChatModelsProperty() {
        return availableChatModels;
    }

    public StringProperty chatModelProperty() {
        return chatModel;
    }

    public StringProperty systemPromptProperty() {
        return systemPrompt;
    }

    public StringProperty temperatureProperty() {
        return temperature;
    }

    public IntegerProperty contextWindowSizeProperty() {
        return contextWindowSize;
    }

    public IntegerProperty ragMaxResultsCountProperty() {
        return ragMaxResultsCount;
    }

    public StringProperty ragMinScoreProperty() {
        return ragMinScore;
    }

    public BooleanExpression disableChatModelAndConnectionProperty() {
        return disableChatModelAndConnection;
    }

    public BooleanExpression disableConnectionTestProperty() {
        return disableConnectionTest;
    }

    public ReadOnlyObjectProperty<ConnectionTestState> connectionTestStateProperty() {
        return connectionTestState;
    }

    public ReadOnlyStringProperty connectionTestDetailsProperty() {
        return connectionTestDetails;
    }

    public ValidationStatus nameValidation() {
        return nameValidator.getValidationStatus();
    }

    public ValidationStatus providerValidation() {
        return providerValidator.getValidationStatus();
    }

    public ValidationStatus chatModelValidation() {
        return chatModelValidator.getValidationStatus();
    }

    public ValidationStatus temperatureTypeValidation() {
        return temperatureTypeValidator.getValidationStatus();
    }

    public ValidationStatus temperatureRangeValidation() {
        return temperatureRangeValidator.getValidationStatus();
    }

    public ValidationStatus contextWindowSizeValidation() {
        return contextWindowSizeValidator.getValidationStatus();
    }

    public ValidationStatus ragMaxResultsCountValidation() {
        return ragMaxResultsCountValidator.getValidationStatus();
    }

    public ValidationStatus ragMinScoreTypeValidation() {
        return ragMinScoreTypeValidator.getValidationStatus();
    }

    public ValidationStatus ragMinScoreRangeValidation() {
        return ragMinScoreRangeValidator.getValidationStatus();
    }

    public ValidationStatus validationStatus() {
        return compositeValidator.getValidationStatus();
    }
}
