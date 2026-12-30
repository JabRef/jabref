package org.jabref.gui.preferences.ai;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ObservableValue;

import org.jabref.logic.ai.AiNamingUtils;
import org.jabref.logic.ai.preferences.StoredLlmProvider;
import org.jabref.model.ai.AiDefaultEnums;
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

    public LlmProviderItemViewModel() {
        this.id = StoredLlmProvider.newId();
    }

    public LlmProviderItemViewModel(StoredLlmProvider stored, String apiKey) {
        this.id = stored.id();
        this.label.set(stored.label());
        this.type.set(stored.type());
        this.apiBaseUrl.set(stored.apiBaseUrl());
        this.apiKey.set(apiKey);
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

    public String getApiKey() {
        return apiKey.get();
    }

    public StringProperty apiKeyProperty() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey.set(apiKey);
    }

    public StoredLlmProvider toStored() {
        return new StoredLlmProvider(id, label.get(), type.get(), apiBaseUrl.get());
    }

    @Override
    public String toString() {
        return label.get();
    }
}
