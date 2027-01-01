package org.jabref.gui.preferences.ai;

import java.util.function.Supplier;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ObservableValue;

import org.jabref.logic.ai.AiNamingUtils;
import org.jabref.model.ai.AiDefaultEnums;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.llm.LlmProviderType;

import org.jspecify.annotations.NullMarked;

@NullMarked
public class LlmProviderItemViewModel {
    private final String id;
    private final StringProperty label = new SimpleStringProperty("");
    private final ObjectProperty<LlmProviderType> type = new SimpleObjectProperty<>(AiDefaultEnums.LLM_PROVIDER_TYPE);
    private final StringProperty apiBaseUrl = new SimpleStringProperty(AiDefaultEnums.LLM_PROVIDER_TYPE.getApiUrl());
    private final StringProperty apiKey = new SimpleStringProperty("");
    private final ObservableValue<String> typeDisplayName = type.map(AiNamingUtils::getDisplayName);
    private final Supplier<String> apiKeySupplier;
    private boolean apiKeyLoaded;

    public LlmProviderItemViewModel() {
        this.id = LlmProvider.newId();
        this.apiKeySupplier = () -> "";
        this.apiKeyLoaded = true;
    }

    public LlmProviderItemViewModel(LlmProvider provider, String apiKey) {
        this.id = provider.id();
        this.label.set(provider.label());
        this.type.set(provider.type());
        this.apiBaseUrl.set(provider.apiBaseUrl());
        this.apiKey.set(apiKey);
        this.apiKeySupplier = () -> apiKey;
        this.apiKeyLoaded = true;
    }

    public LlmProviderItemViewModel(LlmProvider provider, Supplier<String> apiKeySupplier) {
        this.id = provider.id();
        this.label.set(provider.label());
        this.type.set(provider.type());
        this.apiBaseUrl.set(provider.apiBaseUrl());
        this.apiKeySupplier = apiKeySupplier;
        this.apiKeyLoaded = false;
    }

    public String getId() {
        return id;
    }

    public String getLabel() {
        return label.get();
    }

    public StringProperty labelProperty() {
        return label;
    }

    public void setLabel(String label) {
        this.label.set(label);
    }

    public LlmProviderType getType() {
        return type.get();
    }

    public ObjectProperty<LlmProviderType> typeProperty() {
        return type;
    }

    public void setType(LlmProviderType type) {
        this.type.set(type);
    }

    public ObservableValue<String> typeDisplayNameProperty() {
        return typeDisplayName;
    }

    public String getApiBaseUrl() {
        return apiBaseUrl.get();
    }

    public StringProperty apiBaseUrlProperty() {
        return apiBaseUrl;
    }

    public void setApiBaseUrl(String apiBaseUrl) {
        this.apiBaseUrl.set(apiBaseUrl);
    }

    private void ensureApiKeyLoaded() {
        if (!apiKeyLoaded) {
            apiKeyLoaded = true;
            apiKey.set(apiKeySupplier.get());
        }
    }

    public String getApiKey() {
        ensureApiKeyLoaded();
        return apiKey.get();
    }

    public StringProperty apiKeyProperty() {
        ensureApiKeyLoaded();
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        apiKeyLoaded = true;
        this.apiKey.set(apiKey);
    }

    public LlmProvider toLlmProvider() {
        return new LlmProvider(id, label.get(), type.get(), apiBaseUrl.get());
    }

    @Override
    public String toString() {
        return label.get();
    }
}
