package org.jabref.gui.preferences.ai;

import java.util.Optional;

import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import org.jabref.logic.ai.preferences.AiDefaultExpertSettings;
import org.jabref.model.ai.AiAgent;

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
    private final ObjectProperty<@Nullable Double> temperature = new SimpleObjectProperty<>(AiDefaultExpertSettings.TEMPERATURE);
    private final IntegerProperty contextWindowSize = new SimpleIntegerProperty(AiDefaultExpertSettings.CONTEXT_WINDOW_SIZE);
    private final IntegerProperty ragMaxResultsCount = new SimpleIntegerProperty(AiDefaultExpertSettings.RAG_MAX_RESULTS_COUNT);
    private final DoubleProperty ragMinScore = new SimpleDoubleProperty(AiDefaultExpertSettings.RAG_MIN_SCORE);

    public AiAgentItemViewModel(String defaultSystemPrompt) {
        this.id = AiAgent.newId();
        this.systemPrompt.set(defaultSystemPrompt);
    }

    public AiAgentItemViewModel(AiAgent agent, String providerLabel) {
        this.id = agent.id();
        this.name.set(agent.name());
        this.providerId.set(agent.providerId());
        this.providerLabel.set(providerLabel);
        this.chatModel.set(agent.chatModel());
        this.systemPrompt.set(agent.systemPrompt());
        this.temperature.set(agent.temperature());
        this.contextWindowSize.set(agent.contextWindowSize());
        this.ragMaxResultsCount.set(agent.ragMaxResultsCount());
        this.ragMinScore.set(agent.ragMinScore());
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

    public Optional<Double> getTemperature() {
        return Optional.ofNullable(temperature.get());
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

    public AiAgent toAiAgent() {
        return new AiAgent(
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

    @Override
    public String toString() {
        return name.get();
    }
}
