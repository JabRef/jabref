package org.jabref.logic.ai.summarization.listeners;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.ai.AiAgent;
import org.jabref.logic.ai.AiDatabaseListener;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.summarization.SummarizationTaskAggregator;
import org.jabref.logic.ai.summarization.logic.summarizationalgorithms.Summarizator;
import org.jabref.logic.ai.summarization.tasks.GenerateSummaryTaskRequest;
import org.jabref.logic.ai.summarization.util.SummarizatorFactory;
import org.jabref.logic.util.ObservablesHelper;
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
    private final ReadOnlyObjectProperty<@Nullable AiAgent> defaultAgent;

    private final ObjectProperty<Summarizator> summarizator = new SimpleObjectProperty<>();

    public GenerateSummaryAiDatabaseListener(
            AiPreferences aiPreferences,
            FilePreferences filePreferences,
            SummarizationTaskAggregator summarizationTaskAggregator,
            ReadOnlyObjectProperty<@Nullable AiAgent> defaultAgent
    ) {
        this.aiPreferences = aiPreferences;
        this.filePreferences = filePreferences;
        this.summarizationTaskAggregator = summarizationTaskAggregator;
        this.defaultAgent = defaultAgent;

        setupBindings();
    }

    private void setupBindings() {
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

    @Override
    public void close() {
        // Nothing to close.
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
                AiAgent agent = defaultAgent.get();
                if (agent == null) {
                    return;
                }

                summarizationTaskAggregator.start(new GenerateSummaryTaskRequest(
                        filePreferences,
                        agent.chatModel(),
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
            AiAgent agent = defaultAgent.get();
            if (agent == null) {
                return;
            }

            summarizationTaskAggregator.start(new GenerateSummaryTaskRequest(
                    filePreferences,
                    agent.chatModel(),
                    summarizator.get(),
                    new FullBibEntry(context, event.getBibEntry()),
                    false
            ));
        }
    }
}
