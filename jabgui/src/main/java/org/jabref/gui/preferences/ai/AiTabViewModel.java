package org.jabref.gui.preferences.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.stream.Stream;

import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ListProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyListProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.scene.control.SpinnerValueFactory;

import org.jabref.gui.preferences.PreferenceTabViewModel;
import org.jabref.logic.ai.chatting.PredefinedChatModelUtil;
import org.jabref.logic.ai.embedding.EmbeddingModelMetadata;
import org.jabref.logic.ai.embedding.EmbeddingModelMetadataService;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.ai.models.FetchAiModelsBackgroundTask;
import org.jabref.logic.ai.preferences.AiDefaultExpertSettings;
import org.jabref.logic.ai.preferences.AiDefaultTemplates;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.LocalizedNumbersUtils;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.ai.AiDefaultEnums;
import org.jabref.model.ai.llm.AiProvider;
import org.jabref.model.ai.llm.PredefinedChatModel;
import org.jabref.model.ai.pipeline.ResponseEngineKind;
import org.jabref.model.ai.summarization.SummarizatorKind;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import de.saxsys.mvvmfx.utils.validation.FunctionBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ObservableRuleBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ValidationMessage;
import de.saxsys.mvvmfx.utils.validation.ValidationStatus;
import de.saxsys.mvvmfx.utils.validation.Validator;
import org.apache.commons.io.FileUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AiTabViewModel implements PreferenceTabViewModel {
    public enum ConnectionTestState { IDLE, TESTING, SUCCESS, FAILED }

    public static final int DEFAULT_MAX_CHUNK_SIZE = 512;

    protected static SpinnerValueFactory<Integer> followUpQuestionsCountValueFactory = new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 5, 3);

    private static final Logger LOGGER = LoggerFactory.getLogger(AiTabViewModel.class);

    private final Locale oldLocale;

    private final BooleanProperty enableAi = new SimpleBooleanProperty();
    private final BooleanProperty autoGenerateEmbeddings = new SimpleBooleanProperty();
    private final BooleanProperty disableAutoGenerateEmbeddings = new SimpleBooleanProperty();
    private final BooleanProperty autoGenerateSummaries = new SimpleBooleanProperty();
    private final BooleanProperty disableAutoGenerateSummaries = new SimpleBooleanProperty();

    private final ListProperty<AiProvider> aiProvidersList =
            new SimpleListProperty<>(FXCollections.observableArrayList(
                    Arrays.stream(AiProvider.values())
                          .filter(provider -> provider != AiProvider.DEBUG)
                          .toList()));
    private final ObjectProperty<AiProvider> selectedAiProvider = new SimpleObjectProperty<>();

    private final ListProperty<String> chatModelsList =
            new SimpleListProperty<>(FXCollections.observableArrayList());

    private final StringProperty currentChatModel = new SimpleStringProperty();

    private final StringProperty openAiChatModel = new SimpleStringProperty();
    private final StringProperty mistralAiChatModel = new SimpleStringProperty();
    private final StringProperty geminiChatModel = new SimpleStringProperty();
    private final StringProperty anthropicChatModel = new SimpleStringProperty();
    private final StringProperty huggingFaceChatModel = new SimpleStringProperty();

    private final StringProperty currentApiKey = new SimpleStringProperty();

    private final StringProperty openAiApiKey = new SimpleStringProperty();
    private final StringProperty mistralAiApiKey = new SimpleStringProperty();
    private final StringProperty geminiAiApiKey = new SimpleStringProperty();
    private final StringProperty anthropicApiKey = new SimpleStringProperty();
    private final StringProperty huggingFaceApiKey = new SimpleStringProperty();

    private final BooleanProperty customizeExpertSettings = new SimpleBooleanProperty();
    private final BooleanProperty enableAiDebugProvider = new SimpleBooleanProperty();

    private final ListProperty<String> embeddingModelsList =
            new SimpleListProperty<>(FXCollections.observableArrayList());
    private final StringProperty selectedEmbeddingModel = new SimpleStringProperty();
    private final StringProperty selectedEmbeddingModelSize = new SimpleStringProperty("");
    private final IntegerProperty selectedEmbeddingModelMaxChunkSize = new SimpleIntegerProperty(DEFAULT_MAX_CHUNK_SIZE);

    private final StringProperty currentApiBaseUrl = new SimpleStringProperty();
    private final BooleanProperty disableApiBaseUrl = new SimpleBooleanProperty(true); // HuggingFaceChatModel and GoogleAiGeminiChatModel don't support setting an API base URL

    private final StringProperty openAiApiBaseUrl = new SimpleStringProperty();
    private final StringProperty mistralAiApiBaseUrl = new SimpleStringProperty();
    private final StringProperty geminiApiBaseUrl = new SimpleStringProperty();
    private final StringProperty anthropicApiBaseUrl = new SimpleStringProperty();
    private final StringProperty huggingFaceApiBaseUrl = new SimpleStringProperty();

    private final StringProperty chattingSystemMessageTemplate = new SimpleStringProperty();
    private final StringProperty chattingUserMessageTemplate = new SimpleStringProperty();
    private final StringProperty summarizationChunkSystemMessageTemplate = new SimpleStringProperty();
    private final StringProperty summarizationCombineSystemMessageTemplate = new SimpleStringProperty();
    private final StringProperty citationParsingSystemMessageTemplate = new SimpleStringProperty();
    private final StringProperty summarizationFullDocumentSystemMessageTemplate = new SimpleStringProperty();
    private final StringProperty markdownChatExportTemplate = new SimpleStringProperty();
    private final StringProperty followUpQuestionsTemplate = new SimpleStringProperty();

    private final BooleanProperty generateFollowUpQuestions = new SimpleBooleanProperty();
    private final IntegerProperty followUpQuestionsCount = new SimpleIntegerProperty();

    private final ListProperty<ResponseEngineKind> responseEnginesList =
            new SimpleListProperty<>(FXCollections.observableArrayList(ResponseEngineKind.values()));
    private final ObjectProperty<ResponseEngineKind> responseEngineProperty = new SimpleObjectProperty<>();

    private final ListProperty<SummarizatorKind> summarizationAlgorithmsList =
            new SimpleListProperty<>(FXCollections.observableArrayList(SummarizatorKind.values()));
    private final ObjectProperty<SummarizatorKind> summarizationAlgorithmProperty = new SimpleObjectProperty<>();

    private final ObjectProperty<TokenEstimatorKind> tokenEstimationAlgorithmProperty = new SimpleObjectProperty<>();
    private final ListProperty<TokenEstimatorKind> tokenEstimationAlgorithmsProperty =
            new SimpleListProperty<>(FXCollections.observableArrayList(TokenEstimatorKind.values()));

    private final StringProperty temperature = new SimpleStringProperty("");
    private final IntegerProperty contextWindowSize = new SimpleIntegerProperty();
    private final IntegerProperty documentSplitterChunkSize = new SimpleIntegerProperty();
    private final IntegerProperty documentSplitterOverlapSize = new SimpleIntegerProperty();
    private final IntegerProperty ragMaxResultsCount = new SimpleIntegerProperty();
    private final StringProperty ragMinScore = new SimpleStringProperty("");

    private final BooleanProperty disableBasicSettings = new SimpleBooleanProperty(true);
    private final BooleanProperty disableExpertSettings = new SimpleBooleanProperty(true);

    /// The live application preferences; only read in [#setValues()] and written in [#storeSettings()].
    private final AiPreferences aiPreferences;
    /// The dialog-scoped working copy shared with other tabs (see `PreferencesDialogViewModel`).
    private final AiPreferences workingAiPreferences;
    private final AiModelService aiModelService;
    private final TaskExecutor taskExecutor;
    private final EmbeddingModelMetadataService embeddingModelMetadataService;

    private final ObjectProperty<ConnectionTestState> connectionTestState = new SimpleObjectProperty<>(ConnectionTestState.IDLE);
    /// Details of the last failed connection test; empty otherwise.
    private final StringProperty connectionTestDetails = new SimpleStringProperty("");

    private final Validator apiKeyValidator;
    private final Validator chatModelValidator;
    private final Validator apiBaseUrlValidator;
    private final Validator embeddingModelValidator;
    private final Validator temperatureTypeValidator;
    private final Validator temperatureRangeValidator;
    private final Validator contextWindowSizeValidator;
    private final Validator documentSplitterChunkSizeValidator;
    private final Validator documentSplitterOverlapSizeValidator;
    private final Validator ragMaxResultsCountValidator;
    private final Validator ragMinScoreTypeValidator;
    private final Validator ragMinScoreRangeValidator;

    private final List<String> restartWarnings = new ArrayList<>();

    public AiTabViewModel(
            AiPreferences aiPreferences,
            AiPreferences workingAiPreferences,
            AiModelService aiModelService,
            TaskExecutor taskExecutor,
            EmbeddingModelMetadataService embeddingModelMetadataService
    ) {
        this.oldLocale = Locale.getDefault();

        this.aiPreferences = aiPreferences;
        this.workingAiPreferences = workingAiPreferences;
        this.aiModelService = aiModelService;
        this.taskExecutor = taskExecutor;
        this.embeddingModelMetadataService = embeddingModelMetadataService;
        // Discovering the models queries an external service, which must not block the JavaFX thread.
        BackgroundTask.wrap(embeddingModelMetadataService::getAvailableModels)
                      .onSuccess(models -> {
                          String selected = selectedEmbeddingModel.get();
                          embeddingModelsList.setAll(models);
                          // Filling the items can clear the combo's value.
                          selectedEmbeddingModel.set(selected);
                      })
                      .onFailure(e -> LOGGER.warn("Could not retrieve the available embedding models", e))
                      .executeWith(taskExecutor);

        // The master switch needs no validation, and other tabs (web search) depend on it, so it
        // is mirrored into the working copy while the dialog is open. All validated fields are
        // committed to the working copy only in storeSettings(). Seeding enableAi first keeps the
        // working copy's value intact when the bidirectional binding syncs the two.
        enableAi.set(workingAiPreferences.getAiFeaturesEnabledCurrently());
        workingAiPreferences.aiFeaturesEnabledCurrentlyProperty().bindBidirectional(enableAi);

        disableBasicSettings.bind(enableAi.not());
        disableExpertSettings.bind(enableAi.not().or(customizeExpertSettings.not()));

        this.selectedEmbeddingModel.addListener((_, _, newValue) -> updateSelectedEmbeddingModelMetadata(newValue));

        this.selectedAiProvider.addListener((_, oldValue, newValue) -> {
            if (newValue == null) {
                return;
            }

            List<String> models = PredefinedChatModelUtil.getAvailableModels(newValue);

            disableApiBaseUrl.set(newValue == AiProvider.HUGGING_FACE || newValue == AiProvider.GEMINI);

            // When we setAll on Hugging Face, models are empty, and currentChatModel become null.
            // It becomes null because `currentChatModel` is bound to combobox, and this combobox becomes empty.
            // For some reason, the custom-edited value in the combobox will be erased, so we need to store the old value.
            String oldChatModel = currentChatModel.get();
            chatModelsList.setAll(models);

            if (oldValue != null) {
                switch (oldValue) {
                    case OPEN_AI -> {
                        openAiChatModel.set(oldChatModel);
                        openAiApiKey.set(currentApiKey.get());
                        openAiApiBaseUrl.set(currentApiBaseUrl.get());
                    }
                    case MISTRAL_AI -> {
                        mistralAiChatModel.set(oldChatModel);
                        mistralAiApiKey.set(currentApiKey.get());
                        mistralAiApiBaseUrl.set(currentApiBaseUrl.get());
                    }
                    case GEMINI -> {
                        geminiChatModel.set(oldChatModel);
                        geminiAiApiKey.set(currentApiKey.get());
                        geminiApiBaseUrl.set(currentApiBaseUrl.get());
                    }
                    case ANTHROPIC -> {
                        anthropicChatModel.set(oldChatModel);
                        anthropicApiKey.set(currentApiKey.get());
                        anthropicApiBaseUrl.set(currentApiBaseUrl.get());
                    }
                    case HUGGING_FACE -> {
                        huggingFaceChatModel.set(oldChatModel);
                        huggingFaceApiKey.set(currentApiKey.get());
                        huggingFaceApiBaseUrl.set(currentApiBaseUrl.get());
                    }
                    case DEBUG -> {
                        // Will never be executed, as DEBUG should not appear in the AI provider selection.
                    }
                }
            }

            switch (newValue) {
                case OPEN_AI -> {
                    currentChatModel.set(openAiChatModel.get());
                    currentApiKey.set(openAiApiKey.get());
                    currentApiBaseUrl.set(openAiApiBaseUrl.get());
                }
                case MISTRAL_AI -> {
                    currentChatModel.set(mistralAiChatModel.get());
                    currentApiKey.set(mistralAiApiKey.get());
                    currentApiBaseUrl.set(mistralAiApiBaseUrl.get());
                }
                case GEMINI -> {
                    currentChatModel.set(geminiChatModel.get());
                    currentApiKey.set(geminiAiApiKey.get());
                    currentApiBaseUrl.set(geminiApiBaseUrl.get());
                }
                case ANTHROPIC -> {
                    currentChatModel.set(anthropicChatModel.get());
                    currentApiKey.set(anthropicApiKey.get());
                    currentApiBaseUrl.set(anthropicApiBaseUrl.get());
                }
                case HUGGING_FACE -> {
                    currentChatModel.set(huggingFaceChatModel.get());
                    currentApiKey.set(huggingFaceApiKey.get());
                    currentApiBaseUrl.set(huggingFaceApiBaseUrl.get());
                }
                case DEBUG -> {
                    // Will never be executed, as DEBUG should not appear in the AI provider selection.
                }
            }

            if (customizeExpertSettings.get() && enableAiDebugProvider.get()) {
                return;
            }

            new FetchAiModelsBackgroundTask(aiModelService, newValue, currentApiBaseUrl.get(), currentApiKey.get())
                    .onSuccess(foundModels -> {
                        String current = currentChatModel.get();
                        if (newValue == selectedAiProvider.get()) {
                            // Task returns both predefined models + latest, so it should always be non-empty.
                            chatModelsList.setAll(foundModels.stream().sorted().toList());
                            currentChatModel.set(current);
                        }
                    })
                    .executeWith(taskExecutor);
        });

        this.currentChatModel.addListener((_, _, newValue) -> {
            if (newValue == null) {
                return;
            }

            AiProvider aiProvider = selectedAiProvider.get();
            if (aiProvider == null) {
                return;
            }

            switch (aiProvider) {
                case OPEN_AI ->
                        openAiChatModel.set(newValue);
                case MISTRAL_AI ->
                        mistralAiChatModel.set(newValue);
                case GEMINI ->
                        geminiChatModel.set(newValue);
                case ANTHROPIC ->
                        anthropicChatModel.set(newValue);
                case HUGGING_FACE ->
                        huggingFaceChatModel.set(newValue);
                case DEBUG -> {
                    // Will never be executed, as DEBUG should not appear in the AI provider selection.
                }
            }

            contextWindowSize.set(PredefinedChatModelUtil.getContextWindowSize(aiProvider, newValue));
        });

        this.currentApiKey.addListener((_, _, newValue) -> {
            AiProvider aiProvider = selectedAiProvider.get();
            if (aiProvider == null) {
                return;
            }

            switch (aiProvider) {
                case OPEN_AI ->
                        openAiApiKey.set(newValue);
                case MISTRAL_AI ->
                        mistralAiApiKey.set(newValue);
                case GEMINI ->
                        geminiAiApiKey.set(newValue);
                case ANTHROPIC ->
                        anthropicApiKey.set(newValue);
                case HUGGING_FACE ->
                        huggingFaceApiKey.set(newValue);
                case DEBUG -> {
                    // Will never be executed, as DEBUG should not appear in the AI provider selection.
                }
            }
        });

        this.currentApiBaseUrl.addListener((_, _, newValue) -> {
            AiProvider aiProvider = selectedAiProvider.get();
            if (aiProvider == null) {
                return;
            }

            switch (aiProvider) {
                case OPEN_AI ->
                        openAiApiBaseUrl.set(newValue);
                case MISTRAL_AI ->
                        mistralAiApiBaseUrl.set(newValue);
                case GEMINI ->
                        geminiApiBaseUrl.set(newValue);
                case ANTHROPIC ->
                        anthropicApiBaseUrl.set(newValue);
                case HUGGING_FACE ->
                        huggingFaceApiBaseUrl.set(newValue);
                case DEBUG -> {
                    // Will never be executed, as DEBUG should not appear in the AI provider selection.
                }
            }
        });

        // A result only holds for the values it was tested with.
        Stream.of(selectedAiProvider, currentChatModel, currentApiKey, currentApiBaseUrl, customizeExpertSettings, enableAiDebugProvider)
              .forEach(property -> property.addListener((_, _, _) -> {
                  connectionTestState.set(ConnectionTestState.IDLE);
                  connectionTestDetails.set("");
              }));

        this.apiKeyValidator = new FunctionBasedValidator<>(
                currentApiKey,
                token -> !StringUtil.isBlank(token),
                ValidationMessage.error(Localization.lang("An API key has to be provided")));

        this.chatModelValidator = new FunctionBasedValidator<>(
                currentChatModel,
                chatModel -> !StringUtil.isBlank(chatModel),
                ValidationMessage.error(Localization.lang("Chat model has to be provided")));

        this.apiBaseUrlValidator = new FunctionBasedValidator<>(
                currentApiBaseUrl,
                token -> !StringUtil.isBlank(token),
                ValidationMessage.error(Localization.lang("API base URL has to be provided")));

        this.embeddingModelValidator = new FunctionBasedValidator<>(
                selectedEmbeddingModel,
                model -> !StringUtil.isBlank(model),
                ValidationMessage.error(Localization.lang("Embedding model has to be provided")));

        // [impl->req~ai.expert-settings.chat-inference-global.temperature~1]
        this.temperatureTypeValidator = new FunctionBasedValidator<>(
                temperature,
                temp -> StringUtil.isBlank(temp) || LocalizedNumbersUtils.stringToDouble(temp).isPresent(),
                ValidationMessage.error(Localization.lang("Temperature must be a number")));

        // Source: https://platform.openai.com/docs/api-reference/chat/create#chat-create-temperature
        this.temperatureRangeValidator = new FunctionBasedValidator<>(
                temperature,
                temp -> StringUtil.isBlank(temp) || LocalizedNumbersUtils.stringToDouble(temp).map(t -> t >= 0 && t <= 2).orElse(false),
                ValidationMessage.error(Localization.lang("Temperature must be between 0 and 2")));

        this.contextWindowSizeValidator = new FunctionBasedValidator<>(
                contextWindowSize,
                size -> size.intValue() > 0,
                ValidationMessage.error(Localization.lang("Context window size must be greater than 0")));

        this.documentSplitterChunkSizeValidator = new ObservableRuleBasedValidator(
                Bindings.createObjectBinding(
                        () -> {
                            int size = documentSplitterChunkSize.get();
                            if (size <= 0) {
                                return ValidationMessage.error(Localization.lang("Document splitter chunk size must be greater than 0"));
                            }
                            int maxChunkSize = selectedEmbeddingModelMaxChunkSize.get();
                            if (size > maxChunkSize) {
                                return ValidationMessage.error(Localization.lang("Document splitter chunk size must not exceed %0", maxChunkSize));
                            }
                            return null;
                        },
                        documentSplitterChunkSize,
                        selectedEmbeddingModelMaxChunkSize));

        this.documentSplitterOverlapSizeValidator = new ObservableRuleBasedValidator(
                Bindings.createObjectBinding(
                        () -> {
                            int size = documentSplitterOverlapSize.get();
                            if (size <= 0 || size >= documentSplitterChunkSize.get()) {
                                return ValidationMessage.error(Localization.lang("Document splitter overlap size must be greater than 0 and less than chunk size"));
                            }
                            return null;
                        },
                        documentSplitterOverlapSize,
                        documentSplitterChunkSize));

        this.ragMaxResultsCountValidator = new FunctionBasedValidator<>(
                ragMaxResultsCount,
                count -> count.intValue() > 0,
                ValidationMessage.error(Localization.lang("RAG max results count must be greater than 0")));

        this.ragMinScoreTypeValidator = new FunctionBasedValidator<>(
                ragMinScore,
                minScore -> LocalizedNumbersUtils.stringToDouble(minScore).isPresent(),
                ValidationMessage.error(Localization.lang("RAG minimum score must be a number")));

        this.ragMinScoreRangeValidator = new FunctionBasedValidator<>(
                ragMinScore,
                minScore -> LocalizedNumbersUtils.stringToDouble(minScore).map(s -> s > 0 && s < 1).orElse(false),
                ValidationMessage.error(Localization.lang("RAG minimum score must be greater than 0 and less than 1")));
    }

    @Override
    public void setValues() {
        workingAiPreferences.copyFrom(aiPreferences);

        openAiApiKey.setValue(aiPreferences.getApiKeyForAiProvider(AiProvider.OPEN_AI));
        mistralAiApiKey.setValue(aiPreferences.getApiKeyForAiProvider(AiProvider.MISTRAL_AI));
        geminiAiApiKey.setValue(aiPreferences.getApiKeyForAiProvider(AiProvider.GEMINI));
        anthropicApiKey.setValue(aiPreferences.getApiKeyForAiProvider(AiProvider.ANTHROPIC));
        huggingFaceApiKey.setValue(aiPreferences.getApiKeyForAiProvider(AiProvider.HUGGING_FACE));

        openAiApiBaseUrl.setValue(workingAiPreferences.getOpenAiApiBaseUrl());
        mistralAiApiBaseUrl.setValue(workingAiPreferences.getMistralAiApiBaseUrl());
        geminiApiBaseUrl.setValue(workingAiPreferences.getGeminiApiBaseUrl());
        anthropicApiBaseUrl.setValue(workingAiPreferences.getAnthropicApiBaseUrl());
        huggingFaceApiBaseUrl.setValue(workingAiPreferences.getHuggingFaceApiBaseUrl());

        openAiChatModel.setValue(workingAiPreferences.getOpenAiChatModel());
        mistralAiChatModel.setValue(workingAiPreferences.getMistralAiChatModel());
        geminiChatModel.setValue(workingAiPreferences.getGeminiChatModel());
        anthropicChatModel.setValue(workingAiPreferences.getAnthropicChatModel());
        huggingFaceChatModel.setValue(workingAiPreferences.getHuggingFaceChatModel());

        enableAi.setValue(workingAiPreferences.getAiFeaturesEnabledCurrently());
        autoGenerateSummaries.setValue(workingAiPreferences.getAutoGenerateSummaries());
        autoGenerateEmbeddings.setValue(workingAiPreferences.getAutoGenerateEmbeddings());

        customizeExpertSettings.setValue(workingAiPreferences.getCustomizeExpertSettings());
        enableAiDebugProvider.setValue(workingAiPreferences.enableAiDebugProviderProperty().get());

        AiProvider provider = workingAiPreferences.getAiProvider();
        if (provider == AiProvider.DEBUG) {
            // Will never be executed, as DEBUG should not appear in the AI provider selection.
            selectedAiProvider.setValue(AiDefaultEnums.AI_PROVIDER);
        } else {
            selectedAiProvider.setValue(provider);
        }

        selectedEmbeddingModel.setValue(workingAiPreferences.getEmbeddingModel());

        chattingSystemMessageTemplate.set(workingAiPreferences.getChattingSystemMessageTemplate());
        chattingUserMessageTemplate.set(workingAiPreferences.getChattingUserMessageTemplate());
        summarizationChunkSystemMessageTemplate.set(workingAiPreferences.getSummarizationChunkSystemMessageTemplate());
        summarizationCombineSystemMessageTemplate.set(workingAiPreferences.getSummarizationCombineSystemMessageTemplate());
        citationParsingSystemMessageTemplate.set(workingAiPreferences.getCitationParsingSystemMessageTemplate());
        summarizationFullDocumentSystemMessageTemplate.set(workingAiPreferences.getSummarizationFullDocumentSystemMessageTemplate());
        markdownChatExportTemplate.set(workingAiPreferences.getMarkdownChatExportTemplate());

        generateFollowUpQuestions.set(workingAiPreferences.getGenerateFollowUpQuestions());
        followUpQuestionsCount.set(workingAiPreferences.getFollowUpQuestionsCount());
        followUpQuestionsTemplate.set(workingAiPreferences.getFollowUpQuestionsTemplate());

        responseEngineProperty.set(workingAiPreferences.getResponseEngineKind());
        summarizationAlgorithmProperty.setValue(workingAiPreferences.getSummarizatorKind());
        tokenEstimationAlgorithmProperty.setValue(workingAiPreferences.getTokenEstimatorKind());

        Double storedTemperature = workingAiPreferences.temperatureProperty().get();
        temperature.setValue(storedTemperature == null ? "" : LocalizedNumbersUtils.doubleToString(storedTemperature));
        contextWindowSize.setValue(workingAiPreferences.getContextWindowSize());
        documentSplitterChunkSize.setValue(workingAiPreferences.getDocumentSplitterChunkSize());
        documentSplitterOverlapSize.setValue(workingAiPreferences.getDocumentSplitterOverlapSize());
        ragMaxResultsCount.setValue(workingAiPreferences.getRagMaxResultsCount());
        ragMinScore.setValue(LocalizedNumbersUtils.doubleToString(workingAiPreferences.getRagMinScore()));
    }

    @Override
    public void storeSettings() {
        if (enableAi.get() != aiPreferences.getAiFeaturesEnabledCurrently()) {
            restartWarnings.add(Localization.lang("AI features turned on/off."));
        }

        workingAiPreferences.setAiFeaturesEnabledCurrently(enableAi.get());
        workingAiPreferences.setAutoGenerateEmbeddings(autoGenerateEmbeddings.get());
        workingAiPreferences.setAutoGenerateSummaries(autoGenerateSummaries.get());

        if (selectedAiProvider.get() == AiProvider.DEBUG) {
            // Will never be executed, as DEBUG should not appear in the AI provider selection.
        } else if (selectedAiProvider.get() != null) {
            workingAiPreferences.setAiProvider(selectedAiProvider.get());
        }

        workingAiPreferences.setOpenAiChatModel(openAiChatModel.get() == null ? "" : openAiChatModel.get());
        workingAiPreferences.setMistralAiChatModel(mistralAiChatModel.get() == null ? "" : mistralAiChatModel.get());
        workingAiPreferences.setGeminiChatModel(geminiChatModel.get() == null ? "" : geminiChatModel.get());
        workingAiPreferences.setAnthropicChatModel(anthropicChatModel.get() == null ? "" : anthropicChatModel.get());
        workingAiPreferences.setHuggingFaceChatModel(huggingFaceChatModel.get() == null ? "" : huggingFaceChatModel.get());

        aiPreferences.storeAiApiKeyInKeyring(AiProvider.OPEN_AI, openAiApiKey.get() == null ? "" : openAiApiKey.get());
        aiPreferences.storeAiApiKeyInKeyring(AiProvider.MISTRAL_AI, mistralAiApiKey.get() == null ? "" : mistralAiApiKey.get());
        aiPreferences.storeAiApiKeyInKeyring(AiProvider.GEMINI, geminiAiApiKey.get() == null ? "" : geminiAiApiKey.get());
        aiPreferences.storeAiApiKeyInKeyring(AiProvider.ANTHROPIC, anthropicApiKey.get() == null ? "" : anthropicApiKey.get());
        aiPreferences.storeAiApiKeyInKeyring(AiProvider.HUGGING_FACE, huggingFaceApiKey.get() == null ? "" : huggingFaceApiKey.get());

        workingAiPreferences.setCustomizeExpertSettings(customizeExpertSettings.get());
        workingAiPreferences.setEnableAiDebugProvider(enableAiDebugProvider.get());

        workingAiPreferences.setEmbeddingModel(selectedEmbeddingModel.get());

        workingAiPreferences.setOpenAiApiBaseUrl(openAiApiBaseUrl.get() == null ? "" : openAiApiBaseUrl.get());
        workingAiPreferences.setMistralAiApiBaseUrl(mistralAiApiBaseUrl.get() == null ? "" : mistralAiApiBaseUrl.get());
        workingAiPreferences.setGeminiApiBaseUrl(geminiApiBaseUrl.get() == null ? "" : geminiApiBaseUrl.get());
        workingAiPreferences.setAnthropicApiBaseUrl(anthropicApiBaseUrl.get() == null ? "" : anthropicApiBaseUrl.get());
        workingAiPreferences.setHuggingFaceApiBaseUrl(huggingFaceApiBaseUrl.get() == null ? "" : huggingFaceApiBaseUrl.get());

        workingAiPreferences.setChattingSystemMessageTemplate(chattingSystemMessageTemplate.get());
        workingAiPreferences.setChattingUserMessageTemplate(chattingUserMessageTemplate.get());
        workingAiPreferences.setSummarizationChunkSystemMessageTemplate(summarizationChunkSystemMessageTemplate.get());
        workingAiPreferences.setSummarizationCombineSystemMessageTemplate(summarizationCombineSystemMessageTemplate.get());
        workingAiPreferences.setCitationParsingSystemMessageTemplate(citationParsingSystemMessageTemplate.get());
        workingAiPreferences.setSummarizationFullDocumentSystemMessageTemplate(summarizationFullDocumentSystemMessageTemplate.get());
        workingAiPreferences.setMarkdownChatExportTemplate(markdownChatExportTemplate.get());

        workingAiPreferences.setGenerateFollowUpQuestions(generateFollowUpQuestions.get());
        workingAiPreferences.setFollowUpQuestionsCount(followUpQuestionsCount.get());
        workingAiPreferences.setFollowUpQuestionsTemplate(followUpQuestionsTemplate.get());

        workingAiPreferences.setResponseEngineKind(responseEngineProperty.get());
        workingAiPreferences.setSummarizatorKind(summarizationAlgorithmProperty.get());
        workingAiPreferences.setTokenEstimatorKind(tokenEstimationAlgorithmProperty.get());

        // We already check the correctness of temperature and RAG minimum score in validators, so we don't need to check it here.
        workingAiPreferences.setTemperature(StringUtil.isBlank(temperature.get())
                                            ? null
                                            : LocalizedNumbersUtils.stringToDouble(oldLocale, temperature.get()).get());
        workingAiPreferences.setContextWindowSize(contextWindowSize.get());
        workingAiPreferences.setDocumentSplitterChunkSize(documentSplitterChunkSize.get());
        workingAiPreferences.setDocumentSplitterOverlapSize(documentSplitterOverlapSize.get());
        workingAiPreferences.setRagMaxResultsCount(ragMaxResultsCount.get());
        workingAiPreferences.setRagMinScore(LocalizedNumbersUtils.stringToDouble(oldLocale, ragMinScore.get()).get());

        aiPreferences.copyFrom(workingAiPreferences);
    }

    /// Tests the connection with the values currently entered in the dialog, not the stored preferences.
    public BackgroundTask<String> testConnectionTask() {
        boolean isDebug = customizeExpertSettings.get() && enableAiDebugProvider.get();
        AiProvider provider = isDebug ? AiProvider.DEBUG : (selectedAiProvider.get() != null ? selectedAiProvider.get() : AiDefaultEnums.AI_PROVIDER);
        String modelName = isDebug ? PredefinedChatModel.DEBUG.getName() : currentChatModel.get();
        String apiKey = isDebug ? "" : currentApiKey.get();
        String baseUrl = isDebug ? AiProvider.DEBUG.getApiUrl() : (customizeExpertSettings.get() ? currentApiBaseUrl.get() : provider.getApiUrl());
        @Nullable Double temperatureValue = customizeExpertSettings.get()
                                            ? LocalizedNumbersUtils.stringToDouble(temperature.get()).orElse(null)
                                            : null;
        int contextWindow = contextWindowSize.get();
        TokenEstimatorKind tokenEstimatorKind = tokenEstimationAlgorithmProperty.get();
        return BackgroundTask.wrap(() -> aiModelService.testConnection(provider, modelName, apiKey, temperatureValue, baseUrl, contextWindow, tokenEstimatorKind));
    }

    public void testConnection() {
        String modelName = currentChatModel.get();
        testConnectionTask()
                .onRunning(() -> {
                    connectionTestState.set(ConnectionTestState.TESTING);
                    connectionTestDetails.set("");
                })
                .onSuccess(_ -> connectionTestState.set(ConnectionTestState.SUCCESS))
                .onFailure(exception -> {
                    LOGGER.debug("AI connection test failed", exception);
                    // A model missing on the server cannot be downloaded through the OpenAI-compatible API, so the user is pointed to the Ollama command.
                    connectionTestDetails.set(AiModelService.isModelNotFound(exception)
                                              ? Localization.lang("The model %0 was not found on the server. If you use Ollama, download it with: %1", modelName, "ollama pull " + modelName)
                                              : Objects.toString(exception.getMessage(), exception.getClass().getSimpleName()));
                    connectionTestState.set(ConnectionTestState.FAILED);
                })
                .executeWith(taskExecutor);
    }

    public void resetApiBaseUrl() {
        currentApiBaseUrl.set(selectedAiProvider.get().getApiUrl());
    }

    public void resetExpertSettings() {
        resetApiBaseUrl();

        contextWindowSize.set(PredefinedChatModelUtil.getContextWindowSize(selectedAiProvider.get(), currentChatModel.get()));

        responseEngineProperty.set(AiDefaultExpertSettings.RESPONSE_ENGINE_KIND);
        summarizationAlgorithmProperty.set(AiDefaultExpertSettings.SUMMARIZATOR_KIND);
        tokenEstimationAlgorithmProperty.set(AiDefaultExpertSettings.TOKEN_ESTIMATOR_KIND);

        summarizationAlgorithmProperty.set(AiDefaultExpertSettings.SUMMARIZATOR_KIND);
        tokenEstimationAlgorithmProperty.set(AiDefaultExpertSettings.TOKEN_ESTIMATOR_KIND);
        selectedEmbeddingModel.set(AiDefaultExpertSettings.EMBEDDING_MODEL);
        temperature.set(LocalizedNumbersUtils.doubleToString(AiDefaultExpertSettings.TEMPERATURE));
        documentSplitterChunkSize.set(AiDefaultExpertSettings.DOCUMENT_SPLITTER_CHUNK_SIZE);
        documentSplitterOverlapSize.set(AiDefaultExpertSettings.DOCUMENT_SPLITTER_OVERLAP_SIZE);
        ragMaxResultsCount.set(AiDefaultExpertSettings.RAG_MAX_RESULTS_COUNT);
        ragMinScore.set(LocalizedNumbersUtils.doubleToString(AiDefaultExpertSettings.RAG_MIN_SCORE));
        enableAiDebugProvider.set(AiDefaultExpertSettings.ENABLE_AI_DEBUG_PROVIDER);
    }

    public void resetTemplates() {
        resetChattingSystemMessageTemplate();
        resetChattingUserMessageTemplate();
        resetSummarizationChunkSystemMessageTemplate();
        resetSummarizationCombineSystemMessageTemplate();
        resetCitationParsingSystemMessageTemplate();
        resetSummarizationFullDocumentSystemMessageTemplate();
        resetMarkdownChatExportTemplate();
        resetFollowUpQuestionsTemplate();
    }

    public void resetChattingSystemMessageTemplate() {
        chattingSystemMessageTemplate.set(AiDefaultTemplates.CHATTING_SYSTEM_MESSAGE_TEMPLATE);
    }

    public void resetChattingUserMessageTemplate() {
        chattingUserMessageTemplate.set(AiDefaultTemplates.CHATTING_USER_MESSAGE_TEMPLATE);
    }

    public void resetSummarizationChunkSystemMessageTemplate() {
        summarizationChunkSystemMessageTemplate.set(AiDefaultTemplates.SUMMARIZATION_CHUNK_SYSTEM_MESSAGE_TEMPLATE);
    }

    public void resetSummarizationCombineSystemMessageTemplate() {
        summarizationCombineSystemMessageTemplate.set(AiDefaultTemplates.SUMMARIZATION_COMBINE_SYSTEM_MESSAGE_TEMPLATE);
    }

    public void resetSummarizationFullDocumentSystemMessageTemplate() {
        summarizationFullDocumentSystemMessageTemplate.set(AiDefaultTemplates.SUMMARIZATION_FULL_DOCUMENT_SYSTEM_MESSAGE_TEMPLATE);
    }

    public void resetCitationParsingSystemMessageTemplate() {
        citationParsingSystemMessageTemplate.set(AiDefaultTemplates.CITATION_PARSING_SYSTEM_MESSAGE_TEMPLATE);
    }

    public void resetMarkdownChatExportTemplate() {
        markdownChatExportTemplate.set(AiDefaultTemplates.MARKDOWN_CHAT_EXPORT_TEMPLATE);
    }

    public StringProperty markdownChatExportTemplateProperty() {
        return markdownChatExportTemplate;
    }

    public void resetFollowUpQuestionsTemplate() {
        followUpQuestionsTemplate.set(AiDefaultTemplates.FOLLOW_UP_QUESTIONS_TEMPLATE);
    }

    @Override
    public boolean validateSettings() {
        if (enableAi.get()) {
            if (customizeExpertSettings.get()) {
                return validateBasicSettings() && validateExpertSettings();
            } else {
                return validateBasicSettings();
            }
        }

        return true;
    }

    public boolean validateBasicSettings() {
        List<Validator> validators = List.of(
                chatModelValidator
                // apiKeyValidator -- skipped, it will generate warning, but the preferences should be able to save.
        );

        return validators.stream().map(Validator::getValidationStatus).allMatch(ValidationStatus::isValid);
    }

    public boolean validateExpertSettings() {
        List<Validator> validators = List.of(
                apiBaseUrlValidator,
                embeddingModelValidator,
                temperatureTypeValidator,
                temperatureRangeValidator,
                contextWindowSizeValidator,
                documentSplitterChunkSizeValidator,
                documentSplitterOverlapSizeValidator,
                ragMaxResultsCountValidator,
                ragMinScoreTypeValidator,
                ragMinScoreRangeValidator
        );

        return validators.stream().map(Validator::getValidationStatus).allMatch(ValidationStatus::isValid);
    }

    @Override
    public List<String> getRestartWarnings() {
        return restartWarnings;
    }

    public BooleanProperty enableAi() {
        return enableAi;
    }

    public BooleanProperty autoGenerateEmbeddings() {
        return autoGenerateEmbeddings;
    }

    public BooleanProperty disableAutoGenerateEmbeddings() {
        return disableAutoGenerateEmbeddings;
    }

    public BooleanProperty autoGenerateSummaries() {
        return autoGenerateSummaries;
    }

    public BooleanProperty disableAutoGenerateSummaries() {
        return disableAutoGenerateSummaries;
    }

    public ReadOnlyListProperty<AiProvider> aiProvidersProperty() {
        return aiProvidersList;
    }

    public ObjectProperty<AiProvider> selectedAiProviderProperty() {
        return selectedAiProvider;
    }

    public ReadOnlyListProperty<String> chatModelsProperty() {
        return chatModelsList;
    }

    public StringProperty selectedChatModelProperty() {
        return currentChatModel;
    }

    public StringProperty apiKeyProperty() {
        return currentApiKey;
    }

    public BooleanProperty customizeExpertSettingsProperty() {
        return customizeExpertSettings;
    }

    public BooleanProperty enableAiDebugProviderProperty() {
        return enableAiDebugProvider;
    }

    public ReadOnlyListProperty<String> embeddingModelsProperty() {
        return embeddingModelsList;
    }

    public StringProperty selectedEmbeddingModelProperty() {
        return selectedEmbeddingModel;
    }

    public ReadOnlyObjectProperty<ConnectionTestState> connectionTestStateProperty() {
        return connectionTestState;
    }

    public ReadOnlyStringProperty connectionTestDetailsProperty() {
        return connectionTestDetails;
    }

    public StringProperty apiBaseUrlProperty() {
        return currentApiBaseUrl;
    }

    public BooleanProperty disableApiBaseUrlProperty() {
        return disableApiBaseUrl;
    }

    public StringProperty chattingSystemMessageTemplateProperty() {
        return chattingSystemMessageTemplate;
    }

    public StringProperty chattingUserMessageTemplateProperty() {
        return chattingUserMessageTemplate;
    }

    public StringProperty summarizationChunkSystemMessageTemplateProperty() {
        return summarizationChunkSystemMessageTemplate;
    }

    public StringProperty summarizationCombineSystemMessageTemplateProperty() {
        return summarizationCombineSystemMessageTemplate;
    }

    public StringProperty summarizationFullDocumentSystemMessageTemplateProperty() {
        return summarizationFullDocumentSystemMessageTemplate;
    }

    public StringProperty citationParsingSystemMessageTemplateProperty() {
        return citationParsingSystemMessageTemplate;
    }

    public ListProperty<ResponseEngineKind> responseEngineKindsProperty() {
        return responseEnginesList;
    }

    public ObjectProperty<ResponseEngineKind> responseEngineProperty() {
        return responseEngineProperty;
    }

    public ListProperty<SummarizatorKind> summarizationAlgorithmsProperty() {
        return summarizationAlgorithmsList;
    }

    public ObjectProperty<SummarizatorKind> summarizationAlgorithmProperty() {
        return summarizationAlgorithmProperty;
    }

    public ListProperty<TokenEstimatorKind> tokenEstimationAlgorithmsProperty() {
        return tokenEstimationAlgorithmsProperty;
    }

    public ObjectProperty<TokenEstimatorKind> tokenEstimationAlgorithmProperty() {
        return tokenEstimationAlgorithmProperty;
    }

    public StringProperty temperatureProperty() {
        return temperature;
    }

    public IntegerProperty contextWindowSizeProperty() {
        return contextWindowSize;
    }

    public IntegerProperty documentSplitterChunkSizeProperty() {
        return documentSplitterChunkSize;
    }

    public IntegerProperty documentSplitterOverlapSizeProperty() {
        return documentSplitterOverlapSize;
    }

    public IntegerProperty ragMaxResultsCountProperty() {
        return ragMaxResultsCount;
    }

    public StringProperty ragMinScoreProperty() {
        return ragMinScore;
    }

    public BooleanProperty disableBasicSettingsProperty() {
        return disableBasicSettings;
    }

    public BooleanProperty disableExpertSettingsProperty() {
        return disableExpertSettings;
    }

    public ValidationStatus getApiTokenValidationStatus() {
        return apiKeyValidator.getValidationStatus();
    }

    public ValidationStatus getChatModelValidationStatus() {
        return chatModelValidator.getValidationStatus();
    }

    public ValidationStatus getApiBaseUrlValidationStatus() {
        return apiBaseUrlValidator.getValidationStatus();
    }

    public ValidationStatus getEmbeddingModelValidationStatus() {
        return embeddingModelValidator.getValidationStatus();
    }

    public ValidationStatus getTemperatureTypeValidationStatus() {
        return temperatureTypeValidator.getValidationStatus();
    }

    public ValidationStatus getTemperatureRangeValidationStatus() {
        return temperatureRangeValidator.getValidationStatus();
    }

    public ValidationStatus getMessageWindowSizeValidationStatus() {
        return contextWindowSizeValidator.getValidationStatus();
    }

    public ValidationStatus getDocumentSplitterChunkSizeValidationStatus() {
        return documentSplitterChunkSizeValidator.getValidationStatus();
    }

    public ValidationStatus getDocumentSplitterOverlapSizeValidationStatus() {
        return documentSplitterOverlapSizeValidator.getValidationStatus();
    }

    public ValidationStatus getRagMaxResultsCountValidationStatus() {
        return ragMaxResultsCountValidator.getValidationStatus();
    }

    public ValidationStatus getRagMinScoreTypeValidationStatus() {
        return ragMinScoreTypeValidator.getValidationStatus();
    }

    public ValidationStatus getRagMinScoreRangeValidationStatus() {
        return ragMinScoreRangeValidator.getValidationStatus();
    }

    public BooleanProperty generateFollowUpQuestionsProperty() {
        return generateFollowUpQuestions;
    }

    public IntegerProperty followUpQuestionsCountProperty() {
        return followUpQuestionsCount;
    }

    public StringProperty followUpQuestionsTemplateProperty() {
        return followUpQuestionsTemplate;
    }

    public StringProperty selectedEmbeddingModelSizeProperty() {
        return selectedEmbeddingModelSize;
    }

    public IntegerProperty selectedEmbeddingModelMaxChunkSizeProperty() {
        return selectedEmbeddingModelMaxChunkSize;
    }

    private void updateSelectedEmbeddingModelMetadata(@Nullable String modelName) {
        if (StringUtil.isBlank(modelName)) {
            selectedEmbeddingModelSize.set("");
            selectedEmbeddingModelMaxChunkSize.set(DEFAULT_MAX_CHUNK_SIZE);
            return;
        }

        selectedEmbeddingModelSize.set(Localization.lang("Loading..."));
        selectedEmbeddingModelMaxChunkSize.set(DEFAULT_MAX_CHUNK_SIZE);
        BackgroundTask.wrap(() -> embeddingModelMetadataService.getMetadata(modelName))
                      .onSuccess(metadataOpt -> {
                          if (modelName.equals(selectedEmbeddingModel.get())) {
                              String sizeText = metadataOpt
                                      .map(EmbeddingModelMetadata::downloadSizeBytes)
                                      .filter(OptionalLong::isPresent)
                                      .map(OptionalLong::getAsLong)
                                      .map(FileUtils::byteCountToDisplaySize)
                                      .orElse(Localization.lang("Unknown"));
                              selectedEmbeddingModelSize.set(sizeText);

                              int maxTokens = metadataOpt
                                      .map(EmbeddingModelMetadata::maxSnippetTokens)
                                      .filter(OptionalInt::isPresent)
                                      .map(OptionalInt::orElseThrow)
                                      .orElse(DEFAULT_MAX_CHUNK_SIZE);
                              selectedEmbeddingModelMaxChunkSize.set(maxTokens);
                          }
                      })
                      .onFailure(e -> {
                          LOGGER.warn("Failed to fetch embedding model metadata for {}", modelName, e);
                          if (modelName.equals(selectedEmbeddingModel.get())) {
                              selectedEmbeddingModelSize.set(Localization.lang("Unknown"));
                              selectedEmbeddingModelMaxChunkSize.set(DEFAULT_MAX_CHUNK_SIZE);
                          }
                      })
                      .executeWith(taskExecutor);
    }
}
