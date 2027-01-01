package org.jabref.logic.ai.summarization.listeners;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.ai.AiDatabaseListener;
import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.chatting.util.ChatModelFactory;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.summarization.SummarizationTaskAggregator;
import org.jabref.logic.ai.summarization.logic.summarizationalgorithms.Summarizator;
import org.jabref.logic.ai.summarization.tasks.GenerateSummaryTaskRequest;
import org.jabref.logic.ai.summarization.util.SummarizatorFactory;
import org.jabref.logic.util.ObservablesHelper;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.identifiers.FullBibEntry;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.event.EntriesAddedEvent;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.entry.field.StandardField;

import com.google.common.eventbus.Subscribe;
import org.jspecify.annotations.Nullable;

public class GenerateSummaryAiDatabaseListener implements AiDatabaseListener {
    private final AiPreferences aiPreferences;
    private final FilePreferences filePreferences;
    private final SummarizationTaskAggregator summarizationTaskAggregator;

    private final ObjectProperty<@Nullable AiAgent> defaultAgent = new SimpleObjectProperty<>();
    private final ObjectProperty<@Nullable ChatModel> chatModel = new SimpleObjectProperty<>();
    private final ObjectProperty<Summarizator> summarizator = new SimpleObjectProperty<>();

    public GenerateSummaryAiDatabaseListener(
            AiPreferences aiPreferences,
            FilePreferences filePreferences,
            SummarizationTaskAggregator summarizationTaskAggregator
    ) {
        this.aiPreferences = aiPreferences;
        this.filePreferences = filePreferences;
        this.summarizationTaskAggregator = summarizationTaskAggregator;

        setupBindings();
    }

    public ObjectProperty<@Nullable AiAgent> defaultAgentProperty() {
        return defaultAgent;
    }

    private void setupBindings() {
        this.chatModel.bind(ChatModelFactory.createBinding(aiPreferences, defaultAgent));
        this.summarizator.bind(ObservablesHelper.createObjectBinding(
                () -> SummarizatorFactory.create(aiPreferences),
                aiPreferences.getSummarizatorProperties()
        ));
    }

    @Override
    public void setupDatabase(BibDatabaseContext context) {
        // GC was eating the listeners, so we have to fall back to the event bus.
        context.getDatabase().registerListener(new EntriesChangedListener(context));
    }

    private class EntriesChangedListener {
        private final BibDatabaseContext context;

        public EntriesChangedListener(BibDatabaseContext context) {
            this.context = context;
        }

        @Subscribe
        public void listen(EntriesAddedEvent event) {
            event.getBibEntries().forEach(entry -> {
                // [impl->req~ai.summarization.entries.auto.privacy-policy~1]
                if (!aiPreferences.getAiEnabled() || !aiPreferences.getAutoGenerateSummaries()) {
                    return;
                }

                ChatModel currentChatModel = chatModel.get();
                if (currentChatModel == null) {
                    return;
                }

                summarizationTaskAggregator.start(new GenerateSummaryTaskRequest(
                        filePreferences,
                        currentChatModel,
                        summarizator.get(),
                        new FullBibEntry(context, entry),
                        false
                ));
            });
        }

        @Subscribe
        public void listen(FieldChangedEvent event) {
            // [impl->req~ai.summarization.entries.auto.privacy-policy~1]
            if (!aiPreferences.getAiEnabled() || !aiPreferences.getAutoGenerateSummaries() || event.getField() != StandardField.FILE) {
                return;
            }

            ChatModel currentChatModel = chatModel.get();
            if (currentChatModel == null) {
                return;
            }

            summarizationTaskAggregator.start(new GenerateSummaryTaskRequest(
                    filePreferences,
                    currentChatModel,
                    summarizator.get(),
                    new FullBibEntry(context, event.getBibEntry()),
                    false
            ));
        }
    }
}
