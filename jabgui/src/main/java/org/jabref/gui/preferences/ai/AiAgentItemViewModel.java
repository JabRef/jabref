package org.jabref.gui.preferences.ai;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import org.jabref.logic.ai.preferences.AiDefaultExpertSettings;
import org.jabref.logic.ai.preferences.StoredAiAgent;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public class AiAgentItemViewModel {
    private final String id;
    private final StringProperty name = new SimpleStringProperty("");
    private final StringProperty providerId = new SimpleStringProperty("");
    private final StringProperty providerLabel = new SimpleStringProperty("");
    private final StringProperty chatModel = new SimpleStringProperty("");
    private final StringProperty systemPrompt = new SimpleStringProperty("");
    private final ObjectProperty<@Nullable Double> temperature = new SimpleObjectProperty<>((double) AiDefaultExpertSettings.TEMPERATURE);
    private final IntegerProperty contextWindowSize = new SimpleIntegerProperty(AiDefaultExpertSettings.CONTEXT_WINDOW_SIZE);
    private final IntegerProperty ragMaxResultsCount = new SimpleIntegerProperty(AiDefaultExpertSettings.RAG_MAX_RESULTS_COUNT);
    private final DoubleProperty ragMinScore = new SimpleDoubleProperty(AiDefaultExpertSettings.RAG_MIN_SCORE);
    private final BooleanProperty defaultAgent = new SimpleBooleanProperty(false);

    public AiAgentItemViewModel(String defaultSystemPrompt) {
        this.id = StoredAiAgent.newId();
        this.systemPrompt.set(defaultSystemPrompt);
    }

    public AiAgentItemViewModel(StoredAiAgent stored, boolean isDefault, String providerLabel) {
        this.id = stored.id();
        this.name.set(stored.name());
        this.providerId.set(stored.providerId());
        this.providerLabel.set(providerLabel);
        this.chatModel.set(stored.chatModel());
        this.systemPrompt.set(stored.systemPrompt());
        this.temperature.set(stored.temperature());
        this.contextWindowSize.set(stored.contextWindowSize());
        this.ragMaxResultsCount.set(stored.ragMaxResultsCount());
        this.ragMinScore.set(stored.ragMinScore());
        this.defaultAgent.set(isDefault);
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name.get();
    }

    public StringProperty nameProperty() {
        return name;
    }

    public void setName(String name) {
        this.name.set(name);
    }

    public String getProviderId() {
        return providerId.get();
    }

    public StringProperty providerIdProperty() {
        return providerId;
    }

    public void setProviderId(String providerId) {
        this.providerId.set(providerId);
    }

    public String getProviderLabel() {
        return providerLabel.get();
    }

    public StringProperty providerLabelProperty() {
        return providerLabel;
    }

    public void setProviderLabel(String providerLabel) {
        this.providerLabel.set(providerLabel);
    }

    public String getChatModel() {
        return chatModel.get();
    }

    public StringProperty chatModelProperty() {
        return chatModel;
    }

    public void setChatModel(String chatModel) {
        this.chatModel.set(chatModel);
    }

    public String getSystemPrompt() {
        return systemPrompt.get();
    }

    public StringProperty systemPromptProperty() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt.set(systemPrompt);
    }

    public @Nullable Double getTemperature() {
        return temperature.get();
    }

    public ObjectProperty<@Nullable Double> temperatureProperty() {
        return temperature;
    }

    public void setTemperature(@Nullable Double temperature) {
        this.temperature.set(temperature);
    }

    public int getContextWindowSize() {
        return contextWindowSize.get();
    }

    public IntegerProperty contextWindowSizeProperty() {
        return contextWindowSize;
    }

    public void setContextWindowSize(int contextWindowSize) {
        this.contextWindowSize.set(contextWindowSize);
    }

    public int getRagMaxResultsCount() {
        return ragMaxResultsCount.get();
    }

    public IntegerProperty ragMaxResultsCountProperty() {
        return ragMaxResultsCount;
    }

    public void setRagMaxResultsCount(int ragMaxResultsCount) {
        this.ragMaxResultsCount.set(ragMaxResultsCount);
    }

    public double getRagMinScore() {
        return ragMinScore.get();
    }

    public DoubleProperty ragMinScoreProperty() {
        return ragMinScore;
    }

    public void setRagMinScore(double ragMinScore) {
        this.ragMinScore.set(ragMinScore);
    }

    public boolean isDefaultAgent() {
        return defaultAgent.get();
    }

    public BooleanProperty defaultAgentProperty() {
        return defaultAgent;
    }

    public void setDefaultAgent(boolean defaultAgent) {
        this.defaultAgent.set(defaultAgent);
    }

    public StoredAiAgent toStored() {
        return new StoredAiAgent(
                id,
                name.get(),
                providerId.get(),
                chatModel.get(),
                systemPrompt.get(),
                temperature.get(),
                contextWindowSize.get(),
                ragMaxResultsCount.get(),
                ragMinScore.get()
        );
    }
}
