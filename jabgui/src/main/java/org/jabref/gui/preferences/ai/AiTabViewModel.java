package org.jabref.gui.preferences.ai;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import javafx.beans.InvalidationListener;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.binding.BooleanExpression;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ListProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyListProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.SpinnerValueFactory;

import org.jabref.gui.DialogService;
import org.jabref.gui.preferences.PreferenceTabViewModel;
import org.jabref.logic.ai.embedding.EmbeddingModelMetadata;
import org.jabref.logic.ai.embedding.EmbeddingModelMetadataService;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.ai.preferences.AiDefaultExpertSettings;
import org.jabref.logic.ai.preferences.AiDefaultTemplates;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.embeddings.EmbeddingProviderType;
import org.jabref.model.ai.pipeline.ResponseEngineKind;
import org.jabref.model.ai.summarization.SummarizatorKind;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import de.saxsys.mvvmfx.utils.validation.FunctionBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ObservableRuleBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ValidationMessage;
import de.saxsys.mvvmfx.utils.validation.ValidationStatus;
import de.saxsys.mvvmfx.utils.validation.Validator;
import org.apache.commons.io.FileUtils;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@NullMarked
public class AiTabViewModel implements PreferenceTabViewModel {
    public static final int DEFAULT_MAX_CHUNK_SIZE = 512;

    protected static final SpinnerValueFactory<Integer> FOLLOW_UP_QUESTIONS_COUNT_VALUE_FACTORY =
            new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 5, 3);

    private static final Logger LOGGER = LoggerFactory.getLogger(AiTabViewModel.class);

    private final Locale oldLocale;

    private final CliPreferences preferences;
    private final AiPreferences aiPreferences;
    private final AiPreferences workingAiPreferences;
    private final AiModelService aiModelService;
    private final TaskExecutor taskExecutor;
    private final EmbeddingModelMetadataService embeddingModelMetadataService;
    private final DialogService dialogService;

    private final BooleanProperty enableAi = new SimpleBooleanProperty();
    private final BooleanProperty autoGenerateEmbeddings = new SimpleBooleanProperty();
    private final BooleanProperty autoGenerateSummaries = new SimpleBooleanProperty();
    private final BooleanProperty generateFollowUpQuestions = new SimpleBooleanProperty();
    private final IntegerProperty followUpQuestionsCount = new SimpleIntegerProperty();

    private final ObservableList<LlmProviderItemViewModel> providers = FXCollections.observableArrayList();
    private final ListProperty<AiAgentItemViewModel> agents = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final ObjectProperty<@Nullable AiAgentItemViewModel> defaultAgent = new SimpleObjectProperty<>();
    private final BooleanBinding disableAddAgent;
    private final BooleanBinding disableDefaultAgent;

    private final ListProperty<EmbeddingProviderType> embeddingProviderTypes =
            new SimpleListProperty<>(FXCollections.observableArrayList(EmbeddingProviderType.values()));
    private final ObjectProperty<EmbeddingProviderType> selectedEmbeddingProviderType = new SimpleObjectProperty<>();
    private final BooleanBinding disableEmbeddingConnectionFields;
    private final ListProperty<String> embeddingModelsList = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final StringProperty selectedEmbeddingModel = new SimpleStringProperty("");
    private final StringProperty selectedEmbeddingModelSize = new SimpleStringProperty("");
    private final IntegerProperty selectedEmbeddingModelMaxChunkSize = new SimpleIntegerProperty(DEFAULT_MAX_CHUNK_SIZE);
    private final StringProperty embeddingApiBaseUrl = new SimpleStringProperty("");
    private final StringProperty embeddingApiKey = new SimpleStringProperty("");

    private final ListProperty<ResponseEngineKind> responseEnginesList =
            new SimpleListProperty<>(FXCollections.observableArrayList(Arrays.asList(ResponseEngineKind.values())));
    private final ObjectProperty<ResponseEngineKind> responseEngineProperty = new SimpleObjectProperty<>();

    private final ListProperty<SummarizatorKind> summarizationAlgorithmsList =
            new SimpleListProperty<>(FXCollections.observableArrayList(Arrays.asList(SummarizatorKind.values())));
    private final ObjectProperty<SummarizatorKind> summarizationAlgorithmProperty = new SimpleObjectProperty<>();

    private final ListProperty<TokenEstimatorKind> tokenEstimationAlgorithmsProperty =
            new SimpleListProperty<>(FXCollections.observableArrayList(Arrays.asList(TokenEstimatorKind.values())));
    private final ObjectProperty<TokenEstimatorKind> tokenEstimationAlgorithmProperty = new SimpleObjectProperty<>();

    private final IntegerProperty documentSplitterChunkSize = new SimpleIntegerProperty();
    private final IntegerProperty documentSplitterOverlapSize = new SimpleIntegerProperty();

    private final StringProperty chattingSystemMessageTemplate = new SimpleStringProperty("");
    private final StringProperty chattingUserMessageTemplate = new SimpleStringProperty("");
    private final StringProperty summarizationChunkSystemMessageTemplate = new SimpleStringProperty("");
    private final StringProperty summarizationCombineSystemMessageTemplate = new SimpleStringProperty("");
    private final StringProperty summarizationFullDocumentSystemMessageTemplate = new SimpleStringProperty("");
    private final StringProperty citationParsingSystemMessageTemplate = new SimpleStringProperty("");
    private final StringProperty markdownChatExportTemplate = new SimpleStringProperty("");
    private final StringProperty followUpQuestionsTemplate = new SimpleStringProperty("");

    private final Validator embeddingModelValidator;
    private final Validator documentSplitterChunkSizeValidator;
    private final Validator documentSplitterOverlapSizeValidator;

    private boolean loadingValues;
    private boolean credentialsModified;

    public AiTabViewModel(
            CliPreferences preferences,
            AiPreferences workingAiPreferences,
            AiModelService aiModelService,
            TaskExecutor taskExecutor,
            EmbeddingModelMetadataService embeddingModelMetadataService,
            DialogService dialogService
    ) {
        this.oldLocale = Locale.getDefault();

        this.preferences = preferences;
        this.aiPreferences = preferences.getAiPreferences();
        this.workingAiPreferences = workingAiPreferences;
        this.aiModelService = aiModelService;
        this.taskExecutor = taskExecutor;
        this.embeddingModelMetadataService = embeddingModelMetadataService;
        this.dialogService = dialogService;

        // Discovering the models queries an external service, which must not block the JavaFX thread.
        BackgroundTask.wrap(embeddingModelMetadataService::getAvailableModels)
                      .onSuccess(models -> {
                          String selected = selectedEmbeddingModel.get();
                          embeddingModelsList.setAll(models);
                          selectedEmbeddingModel.set(selected);
                      })
                      .onFailure(e -> LOGGER.warn("Could not retrieve the available embedding models", e))
                      .executeWith(taskExecutor);

        enableAi.set(workingAiPreferences.getAiEnabled());
        workingAiPreferences.aiEnabledProperty().bindBidirectional(enableAi);

        this.disableAddAgent = Bindings.createBooleanBinding(() -> !enableAi.get() || providers.isEmpty(), enableAi, providers);
        this.disableDefaultAgent = Bindings.createBooleanBinding(() -> !enableAi.get() || agents.isEmpty(), enableAi, agents);
        this.disableEmbeddingConnectionFields = Bindings.createBooleanBinding(
                () -> !enableAi.get() || selectedEmbeddingProviderType.get() == null || selectedEmbeddingProviderType.get() == EmbeddingProviderType.LOCAL,
                enableAi,
                selectedEmbeddingProviderType
        );

        this.selectedEmbeddingModel.addListener((_, _, newValue) -> updateSelectedEmbeddingModelMetadata(newValue));
        this.providers.addListener((InvalidationListener) _ -> {
            if (!loadingValues) {
                credentialsModified = true;
            }
        });
        this.embeddingApiKey.addListener((_, _, _) -> {
            if (!loadingValues) {
                credentialsModified = true;
            }
        });

        this.embeddingModelValidator = new FunctionBasedValidator<>(
                selectedEmbeddingModel,
                model -> !StringUtil.isBlank(model),
                ValidationMessage.error(Localization.lang("Embedding model has to be provided"))
        );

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
                        selectedEmbeddingModelMaxChunkSize
                )
        );

        this.documentSplitterOverlapSizeValidator = new ObservableRuleBasedValidator(
                Bindings.createObjectBinding(
                        () -> {
                            int overlap = documentSplitterOverlapSize.get();
                            if (overlap < 0) {
                                return ValidationMessage.error(Localization.lang("Document splitter overlap size must not be negative"));
                            }
                            int chunkSize = documentSplitterChunkSize.get();
                            if (overlap >= chunkSize) {
                                return ValidationMessage.error(Localization.lang("Document splitter overlap size must be less than chunk size (%0)", chunkSize));
                            }
                            return null;
                        },
                        documentSplitterOverlapSize,
                        documentSplitterChunkSize
                )
        );
    }

    @Override
    public void setValues() {
        loadingValues = true;
        try {
            credentialsModified = false;

            enableAi.set(workingAiPreferences.getAiEnabled());
            autoGenerateEmbeddings.set(workingAiPreferences.getAutoGenerateEmbeddings());
            autoGenerateSummaries.set(workingAiPreferences.getAutoGenerateSummaries());
            generateFollowUpQuestions.set(workingAiPreferences.getGenerateFollowUpQuestions());
            followUpQuestionsCount.set(workingAiPreferences.getFollowUpQuestionsCount());

            providers.setAll(
                    workingAiPreferences.getProviders().stream()
                                        .map(provider -> new LlmProviderItemViewModel(
                                                provider,
                                                () -> workingAiPreferences.getApiKeyForProvider(provider.id())))
                                        .toList()
            );

            String defaultAgentId = workingAiPreferences.getDefaultAgentId();
            agents.setAll(
                    workingAiPreferences.getAgents().stream()
                                        .map(agent -> new AiAgentItemViewModel(
                                                agent,
                                                resolveProviderLabel(agent.providerId())))
                                        .toList()
            );
            AiAgentItemViewModel selectedDefault = agents.stream()
                                                         .filter(agent -> agent.getId().equals(defaultAgentId))
                                                         .findFirst()
                                                         .orElse(agents.isEmpty() ? null : agents.getLast());
            defaultAgent.set(selectedDefault);

            EmbeddingProviderType providerType = workingAiPreferences.getEmbeddingProviderType();
            selectedEmbeddingProviderType.set(providerType);
            selectedEmbeddingModel.set(workingAiPreferences.getEmbeddingModel());
            selectedEmbeddingModelMaxChunkSize.set(workingAiPreferences.getEmbeddingMaxChunkSize());
            embeddingApiBaseUrl.set(workingAiPreferences.getEmbeddingApiBaseUrl());
            embeddingApiKey.set(providerType == EmbeddingProviderType.LOCAL ? "" : workingAiPreferences.getEmbeddingApiKey());
            updateSelectedEmbeddingModelMetadata(workingAiPreferences.getEmbeddingModel());

            responseEngineProperty.set(workingAiPreferences.getResponseEngineKind());
            summarizationAlgorithmProperty.set(workingAiPreferences.getSummarizatorKind());
            tokenEstimationAlgorithmProperty.set(workingAiPreferences.getTokenEstimatorKind());

            documentSplitterChunkSize.set(workingAiPreferences.getDocumentSplitterChunkSize());
            documentSplitterOverlapSize.set(workingAiPreferences.getDocumentSplitterOverlapSize());

            chattingSystemMessageTemplate.set(workingAiPreferences.getChattingSystemMessageTemplate());
            chattingUserMessageTemplate.set(workingAiPreferences.getChattingUserMessageTemplate());
            summarizationChunkSystemMessageTemplate.set(workingAiPreferences.getSummarizationChunkSystemMessageTemplate());
            summarizationCombineSystemMessageTemplate.set(workingAiPreferences.getSummarizationCombineSystemMessageTemplate());
            summarizationFullDocumentSystemMessageTemplate.set(workingAiPreferences.getSummarizationFullDocumentSystemMessageTemplate());
            citationParsingSystemMessageTemplate.set(workingAiPreferences.getCitationParsingSystemMessageTemplate());
            markdownChatExportTemplate.set(workingAiPreferences.getMarkdownChatExportTemplate());
            followUpQuestionsTemplate.set(workingAiPreferences.getFollowUpQuestionsTemplate());
        } finally {
            loadingValues = false;
        }
    }

    @Override
    public void storeSettings() {
        workingAiPreferences.setAiEnabled(enableAi.get());
        workingAiPreferences.setAutoGenerateEmbeddings(autoGenerateEmbeddings.get());
        workingAiPreferences.setAutoGenerateSummaries(autoGenerateSummaries.get());
        workingAiPreferences.setGenerateFollowUpQuestions(generateFollowUpQuestions.get());
        workingAiPreferences.setFollowUpQuestionsCount(followUpQuestionsCount.get());

        List<LlmProvider> storedProviders = providers.stream()
                                                     .map(LlmProviderItemViewModel::toLlmProvider)
                                                     .toList();
        workingAiPreferences.setProviders(storedProviders);

        List<AiAgent> storedAgents = agents.stream()
                                           .map(AiAgentItemViewModel::toAiAgent)
                                           .toList();
        workingAiPreferences.setAgents(storedAgents);

        AiAgentItemViewModel selectedDefault = defaultAgent.get();
        workingAiPreferences.setDefaultAgentId(selectedDefault == null ? "" : selectedDefault.getId());

        if (credentialsModified) {
            workingAiPreferences.setApiKeys(collectApiKeys());
        }

        workingAiPreferences.setEmbeddingProviderType(selectedEmbeddingProviderType.get());
        workingAiPreferences.setEmbeddingModel(selectedEmbeddingModel.get());
        workingAiPreferences.setEmbeddingMaxChunkSize(selectedEmbeddingModelMaxChunkSize.get());
        workingAiPreferences.setEmbeddingApiBaseUrl(embeddingApiBaseUrl.get());

        workingAiPreferences.setResponseEngineKind(responseEngineProperty.get());
        workingAiPreferences.setSummarizatorKind(summarizationAlgorithmProperty.get());
        workingAiPreferences.setTokenEstimatorKind(tokenEstimationAlgorithmProperty.get());

        workingAiPreferences.setDocumentSplitterChunkSize(documentSplitterChunkSize.get());
        workingAiPreferences.setDocumentSplitterOverlapSize(documentSplitterOverlapSize.get());

        workingAiPreferences.setChattingSystemMessageTemplate(chattingSystemMessageTemplate.get());
        workingAiPreferences.setChattingUserMessageTemplate(chattingUserMessageTemplate.get());
        workingAiPreferences.setSummarizationChunkSystemMessageTemplate(summarizationChunkSystemMessageTemplate.get());
        workingAiPreferences.setSummarizationCombineSystemMessageTemplate(summarizationCombineSystemMessageTemplate.get());
        workingAiPreferences.setSummarizationFullDocumentSystemMessageTemplate(summarizationFullDocumentSystemMessageTemplate.get());
        workingAiPreferences.setCitationParsingSystemMessageTemplate(citationParsingSystemMessageTemplate.get());
        workingAiPreferences.setMarkdownChatExportTemplate(markdownChatExportTemplate.get());
        workingAiPreferences.setFollowUpQuestionsTemplate(followUpQuestionsTemplate.get());

        aiPreferences.copyFrom(workingAiPreferences);
    }

    @Override
    public Optional<CliPreferences.CredentialSave> prepareCredentialSave() {
        if (!credentialsModified) {
            return Optional.empty();
        }
        return Optional.of(preferences.prepareAiApiKeysSave(collectApiKeys()));
    }

    private Map<String, String> collectApiKeys() {
        Map<String, String> keys = new HashMap<>();
        for (LlmProviderItemViewModel provider : providers) {
            if (!StringUtil.isBlank(provider.getApiKey())) {
                keys.put(provider.getId(), provider.getApiKey());
            }
        }
        if (!StringUtil.isBlank(embeddingApiKey.get())) {
            keys.put(AiPreferences.EMBEDDING_API_KEY_ID, embeddingApiKey.get());
        }
        return keys;
    }

    public boolean addProvider() {
        LlmProviderItemViewModel item = new LlmProviderItemViewModel();
        Optional<Boolean> saved = dialogService.showCustomDialogAndWait(new EditLlmProviderDialog(
                item,
                Localization.lang("Add LLM provider"),
                providers,
                aiModelService,
                taskExecutor
        ));
        if (saved.orElse(false)) {
            providers.add(item);
            return true;
        }
        return false;
    }

    public boolean editProvider(LlmProviderItemViewModel item) {
        Optional<Boolean> saved = dialogService.showCustomDialogAndWait(new EditLlmProviderDialog(
                item,
                Localization.lang("Edit LLM provider"),
                providers,
                aiModelService,
                taskExecutor
        ));
        if (saved.orElse(false)) {
            credentialsModified = true;
            agents.stream()
                  .filter(agent -> agent.getProviderId().equals(item.getId()))
                  .forEach(agent -> agent.setProviderLabel(item.getLabel()));
            return true;
        }
        return false;
    }

    public void removeProvider(LlmProviderItemViewModel item) {
        long referencingAgents = agents.stream()
                                       .filter(agent -> agent.getProviderId().equals(item.getId()))
                                       .count();
        if (referencingAgents > 0) {
            boolean confirmed = dialogService.showConfirmationDialogAndWait(
                    Localization.lang("Delete LLM provider"),
                    Localization.lang("This LLM provider is used by %0 agent(s). Delete it anyway?", referencingAgents)
            );
            if (!confirmed) {
                return;
            }
            agents.stream()
                  .filter(agent -> agent.getProviderId().equals(item.getId()))
                  .forEach(agent -> agent.setProviderLabel(Localization.lang("Missing provider")));
        }
        providers.remove(item);
    }

    public boolean addAgent() {
        if (providers.isEmpty()) {
            return false;
        }
        AiAgentItemViewModel item = new AiAgentItemViewModel(chattingSystemMessageTemplate.get());
        Optional<Boolean> saved = dialogService.showCustomDialogAndWait(new EditAiAgentDialog(
                item,
                Localization.lang("Add AI agent"),
                providers,
                agents,
                aiModelService,
                taskExecutor,
                chattingSystemMessageTemplate.get(),
                tokenEstimationAlgorithmProperty.get()
        ));
        if (saved.orElse(false)) {
            boolean wasEmpty = agents.isEmpty();
            agents.add(item);
            if (wasEmpty || defaultAgent.get() == null) {
                defaultAgent.set(item);
            }
            return true;
        }
        return false;
    }

    public boolean editAgent(AiAgentItemViewModel item) {
        Optional<Boolean> saved = dialogService.showCustomDialogAndWait(new EditAiAgentDialog(
                item,
                Localization.lang("Edit AI agent"),
                providers,
                agents,
                aiModelService,
                taskExecutor,
                chattingSystemMessageTemplate.get(),
                tokenEstimationAlgorithmProperty.get()
        ));
        if (saved.orElse(false)) {
            int index = agents.indexOf(item);
            if (index >= 0) {
                boolean wasDefault = defaultAgent.get() == item;
                agents.set(index, item);
                if (wasDefault) {
                    defaultAgent.set(item);
                }
            }
            return true;
        }
        return false;
    }

    // [impl->req~ai.profiles.default-agent~1]
    public void removeAgent(AiAgentItemViewModel item) {
        boolean wasDefault = defaultAgent.get() == item;
        agents.remove(item);
        if (wasDefault) {
            defaultAgent.set(agents.isEmpty() ? null : agents.getLast());
        }
    }

    private String resolveProviderLabel(String providerId) {
        return providers.stream()
                        .filter(provider -> provider.getId().equals(providerId))
                        .map(LlmProviderItemViewModel::getLabel)
                        .findFirst()
                        .orElse(Localization.lang("Missing provider"));
    }

    public void resetRagSettings() {
        documentSplitterChunkSize.set(AiDefaultExpertSettings.DOCUMENT_SPLITTER_CHUNK_SIZE);
        documentSplitterOverlapSize.set(AiDefaultExpertSettings.DOCUMENT_SPLITTER_OVERLAP_SIZE);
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

    public void resetFollowUpQuestionsTemplate() {
        followUpQuestionsTemplate.set(AiDefaultTemplates.FOLLOW_UP_QUESTIONS_TEMPLATE);
    }

    @Override
    public boolean validateSettings() {
        if (!enableAi.get()) {
            return true;
        }
        return embeddingModelValidator.getValidationStatus().isValid()
                && documentSplitterChunkSizeValidator.getValidationStatus().isValid()
                && documentSplitterOverlapSizeValidator.getValidationStatus().isValid();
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

    public BooleanProperty enableAi() {
        return enableAi;
    }

    public BooleanProperty autoGenerateEmbeddings() {
        return autoGenerateEmbeddings;
    }

    public BooleanProperty autoGenerateSummaries() {
        return autoGenerateSummaries;
    }

    public BooleanProperty generateFollowUpQuestionsProperty() {
        return generateFollowUpQuestions;
    }

    public IntegerProperty followUpQuestionsCountProperty() {
        return followUpQuestionsCount;
    }

    public ObservableList<LlmProviderItemViewModel> providersProperty() {
        return providers;
    }

    public ListProperty<AiAgentItemViewModel> agentsProperty() {
        return agents;
    }

    public ObjectProperty<@Nullable AiAgentItemViewModel> defaultAgentProperty() {
        return defaultAgent;
    }

    public BooleanExpression disableAddAgentProperty() {
        return disableAddAgent;
    }

    public BooleanExpression disableDefaultAgentProperty() {
        return disableDefaultAgent;
    }

    public ListProperty<EmbeddingProviderType> embeddingProviderTypesProperty() {
        return embeddingProviderTypes;
    }

    public ObjectProperty<EmbeddingProviderType> selectedEmbeddingProviderTypeProperty() {
        return selectedEmbeddingProviderType;
    }

    public BooleanExpression disableEmbeddingConnectionFieldsProperty() {
        return disableEmbeddingConnectionFields;
    }

    public ReadOnlyListProperty<String> embeddingModelsProperty() {
        return embeddingModelsList;
    }

    public StringProperty selectedEmbeddingModelProperty() {
        return selectedEmbeddingModel;
    }

    public StringProperty selectedEmbeddingModelSizeProperty() {
        return selectedEmbeddingModelSize;
    }

    public IntegerProperty selectedEmbeddingModelMaxChunkSizeProperty() {
        return selectedEmbeddingModelMaxChunkSize;
    }

    public StringProperty embeddingApiBaseUrlProperty() {
        return embeddingApiBaseUrl;
    }

    public StringProperty embeddingApiKeyProperty() {
        return embeddingApiKey;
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

    public IntegerProperty documentSplitterChunkSizeProperty() {
        return documentSplitterChunkSize;
    }

    public IntegerProperty documentSplitterOverlapSizeProperty() {
        return documentSplitterOverlapSize;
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

    public StringProperty markdownChatExportTemplateProperty() {
        return markdownChatExportTemplate;
    }

    public StringProperty followUpQuestionsTemplateProperty() {
        return followUpQuestionsTemplate;
    }

    public ValidationStatus getEmbeddingModelValidationStatus() {
        return embeddingModelValidator.getValidationStatus();
    }

    public ValidationStatus getDocumentSplitterChunkSizeValidationStatus() {
        return documentSplitterChunkSizeValidator.getValidationStatus();
    }

    public ValidationStatus getDocumentSplitterOverlapSizeValidationStatus() {
        return documentSplitterOverlapSizeValidator.getValidationStatus();
    }
}
