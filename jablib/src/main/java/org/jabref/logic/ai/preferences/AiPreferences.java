package org.jabref.logic.ai.preferences;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.AiDefaultEnums;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.embeddings.EmbeddingProviderType;
import org.jabref.model.ai.pipeline.DocumentSplitterKind;
import org.jabref.model.ai.pipeline.ResponseEngineKind;
import org.jabref.model.ai.summarization.SummarizatorKind;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import org.jspecify.annotations.Nullable;

/// Low-level persisted AI preferences.
///
/// Stores scalar global preferences, persisted [LlmProvider] and [AiAgent] configurations,
/// and lazily loaded API keys mapped by provider identifier (plus [#EMBEDDING_API_KEY_ID]).
/// Keyring access is deferred via a supplier until an API key is actually requested (for example,
/// when sending a chat request or editing provider credentials in preferences).
// [impl->feat~ai.profiles~1]
public class AiPreferences {
    public static final String EMBEDDING_API_KEY_ID = "embedding";

    private final BooleanProperty aiEnabled;
    private final BooleanProperty autoGenerateEmbeddings;
    private final BooleanProperty autoGenerateSummaries;

    private final ObservableList<LlmProvider> providers;
    private final ObservableList<AiAgent> agents;
    private final StringProperty defaultAgentId;

    private final Object apiKeysLock = new Object();
    private Supplier<Map<String, String>> apiKeysLoader;
    private @Nullable Map<String, String> loadedApiKeys;
    private final InvalidationTracker apiKeysObservable = new InvalidationTracker();

    private final ObjectProperty<EmbeddingProviderType> embeddingProviderType;
    private final StringProperty embeddingModel;
    private final IntegerProperty embeddingMaxChunkSize;
    private final StringProperty embeddingApiBaseUrl;

    private final ObjectProperty<SummarizatorKind> summarizatorKind;
    private final ObjectProperty<TokenEstimatorKind> tokenEstimatorKind;
    private final ObjectProperty<ResponseEngineKind> responseEngineKind;

    private final ObjectProperty<DocumentSplitterKind> documentSplitterKind;
    private final IntegerProperty documentSplitterChunkSize;
    private final IntegerProperty documentSplitterOverlapSize;

    private final StringProperty chattingSystemMessageTemplate;
    private final StringProperty chattingUserMessageTemplate;
    private final StringProperty summarizationChunkSystemMessageTemplate;
    private final StringProperty summarizationCombineSystemMessageTemplate;
    private final StringProperty summarizationFullDocumentSystemMessageTemplate;
    private final StringProperty citationParsingSystemMessageTemplate;
    private final StringProperty markdownChatExportTemplate;

    private final BooleanProperty generateFollowUpQuestions;
    private final IntegerProperty followUpQuestionsCount;
    private final StringProperty followUpQuestionsTemplate;

    private AiPreferences() {
        this(
                false,                                                                       // AI disabled
                false,                                                                       // Auto-generate embeddings
                false,                                                                       // Auto-generate summaries
                List.of(),                                                                   // Empty LLM providers for new users
                List.of(),                                                                   // Empty AI agents for new users
                "",                                                                          // No default agent for new users
                Map.of(),                                                                    // No API keys
                AiDefaultEnums.EMBEDDING_PROVIDER_TYPE,                                      // Local embedding provider
                AiDefaultExpertSettings.EMBEDDING_MODEL,                                     // Embedding model
                AiDefaultExpertSettings.EMBEDDING_MAX_CHUNK_SIZE,                            // Embedding max chunk size
                "",                                                                          // Embedding API base URL
                AiDefaultExpertSettings.SUMMARIZATOR_KIND,                                   // Summarizator kind
                AiDefaultExpertSettings.TOKEN_ESTIMATOR_KIND,                                // Token estimator kind
                AiDefaultExpertSettings.RESPONSE_ENGINE_KIND,                                // Response engine kind
                AiDefaultExpertSettings.DOCUMENT_SPLITTER_KIND,                              // Document splitter kind
                AiDefaultExpertSettings.DOCUMENT_SPLITTER_CHUNK_SIZE,                        // Document splitter chunk size
                AiDefaultExpertSettings.DOCUMENT_SPLITTER_OVERLAP_SIZE,                      // Document splitter overlap size
                AiDefaultTemplates.CHATTING_SYSTEM_MESSAGE_TEMPLATE,                         // Default chatting system message template
                AiDefaultTemplates.CHATTING_USER_MESSAGE_TEMPLATE,                           // Chatting user message template
                AiDefaultTemplates.SUMMARIZATION_CHUNK_SYSTEM_MESSAGE_TEMPLATE,              // Summarization chunk system message template
                AiDefaultTemplates.SUMMARIZATION_COMBINE_SYSTEM_MESSAGE_TEMPLATE,            // Summarization combine system message template
                AiDefaultTemplates.SUMMARIZATION_FULL_DOCUMENT_SYSTEM_MESSAGE_TEMPLATE,      // Summarization full document system message template
                AiDefaultTemplates.CITATION_PARSING_SYSTEM_MESSAGE_TEMPLATE,                 // Citation parsing system message template
                AiDefaultTemplates.MARKDOWN_CHAT_EXPORT_TEMPLATE,                            // Markdown chat export template
                true,                                                                        // Generate follow-up questions
                3,                                                                           // Follow-up questions count
                AiDefaultTemplates.FOLLOW_UP_QUESTIONS_TEMPLATE                              // Follow-up questions template
        );
    }

    public AiPreferences(
            boolean aiEnabled,
            boolean autoGenerateEmbeddings,
            boolean autoGenerateSummaries,
            List<LlmProvider> providers,
            List<AiAgent> agents,
            String defaultAgentId,
            Map<String, String> apiKeys,
            EmbeddingProviderType embeddingProviderType,
            String embeddingModel,
            int embeddingMaxChunkSize,
            String embeddingApiBaseUrl,
            SummarizatorKind summarizatorKind,
            TokenEstimatorKind tokenEstimatorKind,
            ResponseEngineKind responseEngineKind,
            DocumentSplitterKind documentSplitterKind,
            int documentSplitterChunkSize,
            int documentSplitterOverlapSize,
            String chattingSystemMessageTemplate,
            String chattingUserMessageTemplate,
            String summarizationChunkSystemMessageTemplate,
            String summarizationCombineSystemMessageTemplate,
            String summarizationFullDocumentSystemMessageTemplate,
            String citationParsingSystemMessageTemplate,
            String markdownChatExportTemplate,
            boolean generateFollowUpQuestions,
            int followUpQuestionsCount,
            String followUpQuestionsTemplate
    ) {
        this.aiEnabled = new SimpleBooleanProperty(aiEnabled);
        this.autoGenerateEmbeddings = new SimpleBooleanProperty(autoGenerateEmbeddings);
        this.autoGenerateSummaries = new SimpleBooleanProperty(autoGenerateSummaries);

        this.providers = FXCollections.observableArrayList(providers);
        this.agents = FXCollections.observableArrayList(agents);
        this.defaultAgentId = new SimpleStringProperty(defaultAgentId);
        this.apiKeysLoader = Map::of;
        this.loadedApiKeys = sanitizeApiKeys(apiKeys);

        this.embeddingProviderType = new SimpleObjectProperty<>(embeddingProviderType);
        this.embeddingModel = new SimpleStringProperty(embeddingModel);
        this.embeddingMaxChunkSize = new SimpleIntegerProperty(embeddingMaxChunkSize);
        this.embeddingApiBaseUrl = new SimpleStringProperty(embeddingApiBaseUrl);

        this.summarizatorKind = new SimpleObjectProperty<>(summarizatorKind);
        this.tokenEstimatorKind = new SimpleObjectProperty<>(tokenEstimatorKind);
        this.responseEngineKind = new SimpleObjectProperty<>(responseEngineKind);

        this.documentSplitterKind = new SimpleObjectProperty<>(documentSplitterKind);
        this.documentSplitterChunkSize = new SimpleIntegerProperty(documentSplitterChunkSize);
        this.documentSplitterOverlapSize = new SimpleIntegerProperty(documentSplitterOverlapSize);

        this.chattingSystemMessageTemplate = new SimpleStringProperty(chattingSystemMessageTemplate);
        this.chattingUserMessageTemplate = new SimpleStringProperty(chattingUserMessageTemplate);
        this.summarizationChunkSystemMessageTemplate = new SimpleStringProperty(summarizationChunkSystemMessageTemplate);
        this.summarizationCombineSystemMessageTemplate = new SimpleStringProperty(summarizationCombineSystemMessageTemplate);
        this.summarizationFullDocumentSystemMessageTemplate = new SimpleStringProperty(summarizationFullDocumentSystemMessageTemplate);
        this.citationParsingSystemMessageTemplate = new SimpleStringProperty(citationParsingSystemMessageTemplate);
        this.markdownChatExportTemplate = new SimpleStringProperty(markdownChatExportTemplate);

        this.generateFollowUpQuestions = new SimpleBooleanProperty(generateFollowUpQuestions);
        this.followUpQuestionsCount = new SimpleIntegerProperty(followUpQuestionsCount);
        this.followUpQuestionsTemplate = new SimpleStringProperty(followUpQuestionsTemplate);
    }

    public AiPreferences(
            boolean aiEnabled,
            boolean autoGenerateEmbeddings,
            boolean autoGenerateSummaries,
            List<LlmProvider> providers,
            List<AiAgent> agents,
            String defaultAgentId,
            Supplier<Map<String, String>> apiKeysLoader,
            EmbeddingProviderType embeddingProviderType,
            String embeddingModel,
            int embeddingMaxChunkSize,
            String embeddingApiBaseUrl,
            SummarizatorKind summarizatorKind,
            TokenEstimatorKind tokenEstimatorKind,
            ResponseEngineKind responseEngineKind,
            DocumentSplitterKind documentSplitterKind,
            int documentSplitterChunkSize,
            int documentSplitterOverlapSize,
            String chattingSystemMessageTemplate,
            String chattingUserMessageTemplate,
            String summarizationChunkSystemMessageTemplate,
            String summarizationCombineSystemMessageTemplate,
            String summarizationFullDocumentSystemMessageTemplate,
            String citationParsingSystemMessageTemplate,
            String markdownChatExportTemplate,
            boolean generateFollowUpQuestions,
            int followUpQuestionsCount,
            String followUpQuestionsTemplate
    ) {
        this(
                aiEnabled,
                autoGenerateEmbeddings,
                autoGenerateSummaries,
                providers,
                agents,
                defaultAgentId,
                Map.of(),
                embeddingProviderType,
                embeddingModel,
                embeddingMaxChunkSize,
                embeddingApiBaseUrl,
                summarizatorKind,
                tokenEstimatorKind,
                responseEngineKind,
                documentSplitterKind,
                documentSplitterChunkSize,
                documentSplitterOverlapSize,
                chattingSystemMessageTemplate,
                chattingUserMessageTemplate,
                summarizationChunkSystemMessageTemplate,
                summarizationCombineSystemMessageTemplate,
                summarizationFullDocumentSystemMessageTemplate,
                citationParsingSystemMessageTemplate,
                markdownChatExportTemplate,
                generateFollowUpQuestions,
                followUpQuestionsCount,
                followUpQuestionsTemplate
        );
        this.apiKeysLoader = apiKeysLoader;
        this.loadedApiKeys = null;
    }

    public static AiPreferences getDefault() {
        return new AiPreferences();
    }

    /// Creates an independent copy of `other`, e.g. as a dialog-scoped working copy that is
    /// edited freely and flushed back via [#copyFrom(AiPreferences)] on save.
    public static AiPreferences copyOf(AiPreferences other) {
        AiPreferences copy = new AiPreferences();
        copy.copyFrom(other);
        return copy;
    }

    /// Copies all user-editable values from `other` into this instance.
    public void copyFrom(AiPreferences other) {
        setAiEnabled(other.getAiEnabled());
        setAutoGenerateEmbeddings(other.getAutoGenerateEmbeddings());
        setAutoGenerateSummaries(other.getAutoGenerateSummaries());

        setProviders(other.getProviders());
        setAgents(other.getAgents());
        setDefaultAgentId(other.getDefaultAgentId());
        synchronized (other.apiKeysLock) {
            if (other.loadedApiKeys != null) {
                setApiKeys(other.loadedApiKeys);
            } else {
                resetApiKeysLoader(other::getApiKeys);
            }
        }

        setEmbeddingProviderType(other.getEmbeddingProviderType());
        setEmbeddingModel(other.getEmbeddingModel());
        setEmbeddingMaxChunkSize(other.getEmbeddingMaxChunkSize());
        setEmbeddingApiBaseUrl(other.getEmbeddingApiBaseUrl());

        setSummarizatorKind(other.getSummarizatorKind());
        setTokenEstimatorKind(other.getTokenEstimatorKind());
        setResponseEngineKind(other.getResponseEngineKind());

        setDocumentSplitterKind(other.getDocumentSplitterKind());
        setDocumentSplitterChunkSize(other.getDocumentSplitterChunkSize());
        setDocumentSplitterOverlapSize(other.getDocumentSplitterOverlapSize());

        setChattingSystemMessageTemplate(other.getChattingSystemMessageTemplate());
        setChattingUserMessageTemplate(other.getChattingUserMessageTemplate());
        setSummarizationChunkSystemMessageTemplate(other.getSummarizationChunkSystemMessageTemplate());
        setSummarizationCombineSystemMessageTemplate(other.getSummarizationCombineSystemMessageTemplate());
        setSummarizationFullDocumentSystemMessageTemplate(other.getSummarizationFullDocumentSystemMessageTemplate());
        setCitationParsingSystemMessageTemplate(other.getCitationParsingSystemMessageTemplate());
        setMarkdownChatExportTemplate(other.getMarkdownChatExportTemplate());

        setGenerateFollowUpQuestions(other.getGenerateFollowUpQuestions());
        setFollowUpQuestionsCount(other.getFollowUpQuestionsCount());
        setFollowUpQuestionsTemplate(other.getFollowUpQuestionsTemplate());
    }

    public BooleanProperty aiEnabledProperty() {
        return aiEnabled;
    }

    public boolean getAiEnabled() {
        return aiEnabledProperty().get();
    }

    public void setAiEnabled(boolean aiEnabled) {
        this.aiEnabled.set(aiEnabled);
    }

    public BooleanProperty autoGenerateEmbeddingsProperty() {
        return autoGenerateEmbeddings;
    }

    public boolean getAutoGenerateEmbeddings() {
        return autoGenerateEmbeddings.get();
    }

    public void setAutoGenerateEmbeddings(boolean autoGenerateEmbeddings) {
        this.autoGenerateEmbeddings.set(autoGenerateEmbeddings);
    }

    public BooleanProperty autoGenerateSummariesProperty() {
        return autoGenerateSummaries;
    }

    public boolean getAutoGenerateSummaries() {
        return autoGenerateSummaries.get();
    }

    public void setAutoGenerateSummaries(boolean autoGenerateSummaries) {
        this.autoGenerateSummaries.set(autoGenerateSummaries);
    }

    public ObservableList<LlmProvider> getProviders() {
        return providers;
    }

    public void setProviders(List<LlmProvider> providers) {
        this.providers.setAll(providers);
    }

    public Optional<LlmProvider> getProvider(String providerId) {
        if (StringUtil.isBlank(providerId)) {
            return Optional.empty();
        }
        return providers.stream()
                        .filter(provider -> provider.id().equals(providerId))
                        .findFirst();
    }

    public ObservableList<AiAgent> getAgents() {
        return agents;
    }

    public void setAgents(List<AiAgent> agents) {
        this.agents.setAll(agents);
    }

    public Optional<AiAgent> getAgent(String agentId) {
        if (StringUtil.isBlank(agentId)) {
            return Optional.empty();
        }
        return agents.stream()
                     .filter(agent -> agent.id().equals(agentId))
                     .findFirst();
    }

    public StringProperty defaultAgentIdProperty() {
        return defaultAgentId;
    }

    public String getDefaultAgentId() {
        return defaultAgentId.get();
    }

    public void setDefaultAgentId(String defaultAgentId) {
        this.defaultAgentId.set(defaultAgentId);
    }

    public Optional<AiAgent> getDefaultAgent() {
        Optional<AiAgent> explicitDefault = getAgent(defaultAgentId.get())
                .filter(agent -> getProvider(agent.providerId()).isPresent());
        if (explicitDefault.isPresent()) {
            return explicitDefault;
        }
        List<AiAgent> validAgents = agents.stream()
                                          .filter(agent -> getProvider(agent.providerId()).isPresent())
                                          .toList();
        return validAgents.isEmpty() ? Optional.empty() : Optional.of(validAgents.getLast());
    }

    private Map<String, String> ensureApiKeysLoaded() {
        synchronized (apiKeysLock) {
            if (loadedApiKeys == null) {
                loadedApiKeys = sanitizeApiKeys(apiKeysLoader.get());
            }
            return loadedApiKeys;
        }
    }

    private static Map<String, String> sanitizeApiKeys(Map<String, String> source) {
        Map<String, String> cleaned = new HashMap<>();
        source.forEach((id, key) -> {
            if (StringUtil.isNotBlank(id) && StringUtil.isNotBlank(key)) {
                cleaned.put(id, key);
            }
        });
        return cleaned;
    }

    public Map<String, String> getApiKeys() {
        synchronized (apiKeysLock) {
            return Map.copyOf(ensureApiKeysLoaded());
        }
    }

    public void setApiKeys(Map<String, String> newApiKeys) {
        synchronized (apiKeysLock) {
            this.loadedApiKeys = sanitizeApiKeys(newApiKeys);
        }
        apiKeysObservable.fireInvalidated();
    }

    /// Replaces the lazy API key loader without triggering an immediate keyring read.
    public void resetApiKeysLoader(Supplier<Map<String, String>> loader) {
        synchronized (apiKeysLock) {
            this.apiKeysLoader = loader;
            this.loadedApiKeys = null;
        }
        apiKeysObservable.fireInvalidated();
    }

    public String getApiKeyForProvider(String providerId) {
        synchronized (apiKeysLock) {
            return ensureApiKeysLoaded().getOrDefault(providerId, "");
        }
    }

    public void setApiKeyForProvider(String providerId, String apiKey) {
        synchronized (apiKeysLock) {
            Map<String, String> keys = ensureApiKeysLoaded();
            if (StringUtil.isBlank(apiKey)) {
                keys.remove(providerId);
            } else {
                keys.put(providerId, apiKey);
            }
        }
        apiKeysObservable.fireInvalidated();
    }

    public String getEmbeddingApiKey() {
        return getApiKeyForProvider(EMBEDDING_API_KEY_ID);
    }

    public void setEmbeddingApiKey(String apiKey) {
        setApiKeyForProvider(EMBEDDING_API_KEY_ID, apiKey);
    }

    public ObjectProperty<EmbeddingProviderType> embeddingProviderTypeProperty() {
        return embeddingProviderType;
    }

    public EmbeddingProviderType getEmbeddingProviderType() {
        return embeddingProviderType.get();
    }

    public void setEmbeddingProviderType(EmbeddingProviderType embeddingProviderType) {
        this.embeddingProviderType.set(embeddingProviderType);
    }

    public StringProperty embeddingModelProperty() {
        return embeddingModel;
    }

    public String getEmbeddingModel() {
        return embeddingModel.get();
    }

    public void setEmbeddingModel(String embeddingModel) {
        this.embeddingModel.set(embeddingModel);
    }

    public IntegerProperty embeddingMaxChunkSizeProperty() {
        return embeddingMaxChunkSize;
    }

    public int getEmbeddingMaxChunkSize() {
        return embeddingMaxChunkSize.get();
    }

    public void setEmbeddingMaxChunkSize(int embeddingMaxChunkSize) {
        this.embeddingMaxChunkSize.set(embeddingMaxChunkSize);
    }

    public StringProperty embeddingApiBaseUrlProperty() {
        return embeddingApiBaseUrl;
    }

    public String getEmbeddingApiBaseUrl() {
        return embeddingApiBaseUrl.get();
    }

    public void setEmbeddingApiBaseUrl(String embeddingApiBaseUrl) {
        this.embeddingApiBaseUrl.set(embeddingApiBaseUrl);
    }

    public ObjectProperty<SummarizatorKind> summarizatorKindProperty() {
        return summarizatorKind;
    }

    public SummarizatorKind getSummarizatorKind() {
        return summarizatorKind.get();
    }

    public void setSummarizatorKind(SummarizatorKind summarizatorKind) {
        this.summarizatorKind.set(summarizatorKind);
    }

    public ObjectProperty<TokenEstimatorKind> tokenEstimatorKindProperty() {
        return tokenEstimatorKind;
    }

    public TokenEstimatorKind getTokenEstimatorKind() {
        return tokenEstimatorKind.get();
    }

    public void setTokenEstimatorKind(TokenEstimatorKind tokenEstimatorKind) {
        this.tokenEstimatorKind.set(tokenEstimatorKind);
    }

    public ObjectProperty<DocumentSplitterKind> documentSplitterKindProperty() {
        return documentSplitterKind;
    }

    public DocumentSplitterKind getDocumentSplitterKind() {
        return documentSplitterKind.get();
    }

    public void setDocumentSplitterKind(DocumentSplitterKind documentSplitterKind) {
        this.documentSplitterKind.set(documentSplitterKind);
    }

    public IntegerProperty documentSplitterChunkSizeProperty() {
        return documentSplitterChunkSize;
    }

    public int getDocumentSplitterChunkSize() {
        return documentSplitterChunkSize.get();
    }

    public void setDocumentSplitterChunkSize(int documentSplitterChunkSize) {
        this.documentSplitterChunkSize.set(documentSplitterChunkSize);
    }

    public IntegerProperty documentSplitterOverlapSizeProperty() {
        return documentSplitterOverlapSize;
    }

    public int getDocumentSplitterOverlapSize() {
        return documentSplitterOverlapSize.get();
    }

    public void setDocumentSplitterOverlapSize(int documentSplitterOverlapSize) {
        this.documentSplitterOverlapSize.set(documentSplitterOverlapSize);
    }

    public ObjectProperty<ResponseEngineKind> responseEngineKindProperty() {
        return responseEngineKind;
    }

    public ResponseEngineKind getResponseEngineKind() {
        return responseEngineKind.get();
    }

    public void setResponseEngineKind(ResponseEngineKind responseEngineKind) {
        this.responseEngineKind.set(responseEngineKind);
    }

    public List<Observable> getEmbeddingsProperties() {
        return List.of(
                embeddingProviderType,
                embeddingModel,
                embeddingMaxChunkSize,
                embeddingApiBaseUrl,
                documentSplitterKind,
                documentSplitterChunkSize,
                documentSplitterOverlapSize
        );
    }

    public List<Observable> getAgentsProperties() {
        return List.of(
                aiEnabled,
                providers,
                agents,
                defaultAgentId,
                apiKeysObservable,
                tokenEstimatorKind
        );
    }

    public List<Observable> getChatModelProperties() {
        return List.of(
                providers,
                apiKeysObservable,
                tokenEstimatorKind
        );
    }

    public List<Observable> getSummarizatorProperties() {
        return List.of(
                aiEnabled,
                summarizatorKind,
                summarizationChunkSystemMessageTemplate,
                summarizationCombineSystemMessageTemplate,
                summarizationFullDocumentSystemMessageTemplate
        );
    }

    public List<Observable> getResponseEngineProperties() {
        return List.of(
                aiEnabled,
                embeddingProviderType,
                embeddingModel,
                embeddingMaxChunkSize,
                embeddingApiBaseUrl,
                responseEngineKind
        );
    }

    public List<Observable> getDocumentSplitterProperties() {
        return List.of(
                aiEnabled,
                documentSplitterKind,
                documentSplitterChunkSize,
                documentSplitterOverlapSize
        );
    }

    public StringProperty chattingSystemMessageTemplateProperty() {
        return chattingSystemMessageTemplate;
    }

    public String getChattingSystemMessageTemplate() {
        return chattingSystemMessageTemplate.get();
    }

    public void setChattingSystemMessageTemplate(String template) {
        chattingSystemMessageTemplate.set(template);
    }

    public StringProperty chattingUserMessageTemplateProperty() {
        return chattingUserMessageTemplate;
    }

    public String getChattingUserMessageTemplate() {
        return chattingUserMessageTemplate.get();
    }

    public void setChattingUserMessageTemplate(String template) {
        chattingUserMessageTemplate.set(template);
    }

    public StringProperty summarizationChunkSystemMessageTemplateProperty() {
        return summarizationChunkSystemMessageTemplate;
    }

    public String getSummarizationChunkSystemMessageTemplate() {
        return summarizationChunkSystemMessageTemplate.get();
    }

    public void setSummarizationChunkSystemMessageTemplate(String template) {
        summarizationChunkSystemMessageTemplate.set(template);
    }

    public StringProperty summarizationCombineSystemMessageTemplateProperty() {
        return summarizationCombineSystemMessageTemplate;
    }

    public String getSummarizationCombineSystemMessageTemplate() {
        return summarizationCombineSystemMessageTemplate.get();
    }

    public void setSummarizationCombineSystemMessageTemplate(String template) {
        summarizationCombineSystemMessageTemplate.set(template);
    }

    public StringProperty summarizationFullDocumentSystemMessageTemplateProperty() {
        return summarizationFullDocumentSystemMessageTemplate;
    }

    public String getSummarizationFullDocumentSystemMessageTemplate() {
        return summarizationFullDocumentSystemMessageTemplate.get();
    }

    public void setSummarizationFullDocumentSystemMessageTemplate(String template) {
        summarizationFullDocumentSystemMessageTemplate.set(template);
    }

    public StringProperty citationParsingSystemMessageTemplateProperty() {
        return citationParsingSystemMessageTemplate;
    }

    public String getCitationParsingSystemMessageTemplate() {
        return citationParsingSystemMessageTemplate.get();
    }

    public void setCitationParsingSystemMessageTemplate(String template) {
        citationParsingSystemMessageTemplate.set(template);
    }

    public StringProperty markdownChatExportTemplateProperty() {
        return markdownChatExportTemplate;
    }

    public String getMarkdownChatExportTemplate() {
        return markdownChatExportTemplate.get();
    }

    public void setMarkdownChatExportTemplate(String template) {
        markdownChatExportTemplate.set(template);
    }

    public BooleanProperty generateFollowUpQuestionsProperty() {
        return generateFollowUpQuestions;
    }

    public boolean getGenerateFollowUpQuestions() {
        return generateFollowUpQuestions.get();
    }

    public void setGenerateFollowUpQuestions(boolean generateFollowUpQuestions) {
        this.generateFollowUpQuestions.set(generateFollowUpQuestions);
    }

    public IntegerProperty followUpQuestionsCountProperty() {
        return followUpQuestionsCount;
    }

    public int getFollowUpQuestionsCount() {
        return followUpQuestionsCount.get();
    }

    public void setFollowUpQuestionsCount(int followUpQuestionsCount) {
        this.followUpQuestionsCount.set(followUpQuestionsCount);
    }

    public StringProperty followUpQuestionsTemplateProperty() {
        return followUpQuestionsTemplate;
    }

    public String getFollowUpQuestionsTemplate() {
        return followUpQuestionsTemplate.get();
    }

    public void setFollowUpQuestionsTemplate(String followUpQuestionsTemplate) {
        this.followUpQuestionsTemplate.set(followUpQuestionsTemplate);
    }

    private static final class InvalidationTracker implements Observable {
        private final List<InvalidationListener> listeners = new CopyOnWriteArrayList<>();

        @Override
        public void addListener(InvalidationListener listener) {
            listeners.add(listener);
        }

        @Override
        public void removeListener(InvalidationListener listener) {
            listeners.remove(listener);
        }

        void fireInvalidated() {
            listeners.forEach(listener -> listener.invalidated(this));
        }
    }
}
