package org.jabref.gui.ai.summary;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;

import org.jabref.gui.AbstractViewModel;
import org.jabref.gui.DialogService;
import org.jabref.gui.preferences.PreferencesDialogView;
import org.jabref.gui.preferences.ai.AiTab;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.ai.AiAgent;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.ingestion.logic.parsing.UniversalContentParser;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.summarization.InMemorySummaryCache;
import org.jabref.logic.ai.summarization.SummarizationTaskAggregator;
import org.jabref.logic.ai.summarization.logic.summarizationalgorithms.Summarizator;
import org.jabref.logic.ai.summarization.repositories.SummariesRepository;
import org.jabref.logic.ai.summarization.tasks.GenerateSummaryTask;
import org.jabref.logic.ai.summarization.tasks.GenerateSummaryTaskRequest;
import org.jabref.logic.ai.summarization.util.SummarizatorFactory;
import org.jabref.logic.ai.util.TrackedBackgroundTask;
import org.jabref.logic.util.ObservablesHelper;
import org.jabref.model.ai.identifiers.FullBibEntry;
import org.jabref.model.ai.summarization.AiSummary;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;

import com.tobiasdiez.easybind.EasyBind;
import org.jspecify.annotations.Nullable;

public class AiSummaryViewModel extends AbstractViewModel {
    public enum State {
        AI_TURNED_OFF,
        NO_AGENT_CONFIGURED,
        NO_FILES,
        NO_SUPPORTED_FILE_TYPES,
        NO_LOCAL_FILE,
        PROCESSING,
        DONE,
        ERROR_WHILE_GENERATING,
        READY,
        CANCELLED
    }

    private final ObjectProperty<State> state = new SimpleObjectProperty<>(State.AI_TURNED_OFF);
    private final ObjectProperty<Exception> error = new SimpleObjectProperty<>(null);
    private final ObjectProperty<AiSummary> summary = new SimpleObjectProperty<>();

    private final ObjectProperty<FullBibEntry> entry = new SimpleObjectProperty<>();
    private final ObjectProperty<ChatModel> chatModel = new SimpleObjectProperty<>();
    private final ObjectProperty<Summarizator> summarizator = new SimpleObjectProperty<>();

    private final ObjectProperty<GenerateSummaryTask> currentTask = new SimpleObjectProperty<>();
    private @Nullable ChangeListener<TrackedBackgroundTask.Status> taskStateListener;

    private final AiPreferences aiPreferences;
    private final FilePreferences filePreferences;
    private final AiService aiService;
    private final SummariesRepository summariesRepository;
    private final InMemorySummaryCache inMemoryCache;
    private final SummarizationTaskAggregator summarizationTaskAggregator;
    private final DialogService dialogService;

    public AiSummaryViewModel(
            AiPreferences aiPreferences,
            FilePreferences filePreferences,
            AiService aiService,
            DialogService dialogService
    ) {
        this.aiPreferences = aiPreferences;
        this.filePreferences = filePreferences;
        this.aiService = aiService;
        this.summariesRepository = aiService.getSummariesRepository();
        this.inMemoryCache = aiService.getSummaryCache();
        this.summarizationTaskAggregator = aiService.getSummarizationTaskAggregator();
        this.dialogService = dialogService;

        setupBindings();
        setupListeners();
    }

    private void setupBindings() {
        BindingsHelper.bindEnum(
                state,
                State.READY,

                Map.entry(State.AI_TURNED_OFF,
                        aiPreferences.aiEnabledProperty().not()
                ),

                Map.entry(State.NO_FILES,
                        entry.map(FullBibEntry::entry)
                             .map(BibEntry::getFiles)
                             .map(List::isEmpty)
                ),

                Map.entry(State.NO_LOCAL_FILE,
                        entry.map(FullBibEntry::entry)
                             .map(BibEntry::getFiles)
                             .map(l -> l.stream()
                                        .allMatch(LinkedFile::isOnlineLink))
                ),

                Map.entry(State.NO_SUPPORTED_FILE_TYPES,
                        entry.map(FullBibEntry::entry)
                             .map(BibEntry::getFiles)
                             .map(l -> l.stream()
                                        .filter(f -> !f.isOnlineLink())
                                        .map(f -> Path.of(f.getLink()))
                                        .noneMatch(UniversalContentParser::isSupportedFileType))
                ),

                Map.entry(State.DONE,
                        summary.isNotNull()
                ),

                Map.entry(State.CANCELLED,
                        currentTask.map(TrackedBackgroundTask::getStatus)
                                   .map(s -> s == TrackedBackgroundTask.Status.CANCELLED)
                                   .orElse(false)
                ),

                Map.entry(State.ERROR_WHILE_GENERATING,
                        error.isNotNull()
                ),

                Map.entry(State.PROCESSING,
                        currentTask.isNotNull()
                ),

                Map.entry(State.NO_AGENT_CONFIGURED,
                        aiService.defaultAgentProperty().isNull()
                )
        );

        Function<GenerateSummaryTask, ReadOnlyObjectProperty<TrackedBackgroundTask.Status>> propertyExtractor = GenerateSummaryTask::statusProperty;

        currentTask.addListener((_, oldVal, newVal) -> {
            if (oldVal != null) {
                propertyExtractor.apply(oldVal).removeListener(taskStateListener);
            }
            if (newVal != null) {
                taskStateListener = (_, _, value) -> updateByTaskState(newVal, value);
                propertyExtractor.apply(newVal).addListener(taskStateListener);
            }
        });

        this.chatModel.bind(aiService.defaultAgentProperty().map(agent -> agent == null ? null : agent.chatModel()));

        setupSummarizatorBinding();
    }

    private void setupSummarizatorBinding() {
        summarizator.bind(ObservablesHelper.createObjectBinding(
                () -> SummarizatorFactory.create(aiPreferences),
                aiPreferences.getSummarizatorProperties()
        ));
    }

    private void setupListeners() {
        EasyBind.subscribe(entry, _ -> prepareForEntry());
        EasyBind.subscribe(entry, this::processEntry);
        state.addListener((_, oldState, newState) -> {
            if (newState == State.READY && oldState != State.READY) {
                processEntry(entry.get());
            }
        });
    }

    /// Resets the chat model and summarizator to the default values from AI preferences.
    /// Called before generating a summary to ensure default models are used
    /// (as opposed to a custom summarizator set by [#regenerateCustom()]).
    private void setDefaultModels() {
        summarizator.unbind();
        setupSummarizatorBinding();
    }

    private void clearTask() {
        if (currentTask.get() != null) {
            currentTask.set(null);
        }
    }

    public void regenerate() {
        regenerate(getEntry());
    }

    public void regenerateCustom() {
        regenerateCustom(getEntry());
    }

    public void generate() {
        generate(getEntry());
    }

    public void cancel() {
        if (currentTask.get() != null) {
            currentTask.get().cancel();
        }
    }

    private void prepareForEntry() {
        clearTask();
        summary.set(null);
        error.set(null);
    }

    public void openAiPreferences() {
        dialogService.showCustomDialogAndWait(new PreferencesDialogView(AiTab.class));
    }

    private void processEntry(FullBibEntry fullEntry) {
        if (fullEntry == null || (state.get() != State.READY && state.get() != State.NO_AGENT_CONFIGURED)) {
            return;
        }

        // THe retrieval is done in 4 steps:
        // 1. Check the repository if there is a generated entry.
        // 2. Check the in-memory cache.
        // 3. Check if there is a running task.
        // 4. Otherwise, start a new task.

        Optional<AiSummary> persistedSummary = fullEntry.toAiSummaryIdentifier()
                                                        .flatMap(summariesRepository::get);
        if (persistedSummary.isPresent()) {
            this.summary.set(persistedSummary.get());
            return;
        }

        Optional<AiSummary> cachedSummary = inMemoryCache.get(fullEntry.entry());
        if (cachedSummary.isPresent()) {
            this.summary.set(cachedSummary.get());
            return;
        }

        Optional<GenerateSummaryTask> runningTask = summarizationTaskAggregator.getTask(fullEntry.entry());
        if (runningTask.isPresent()) {
            GenerateSummaryTask task = runningTask.get();
            currentTask.set(task);
            summarizator.set(task.getRequest().summarizator());
            chatModel.set(task.getRequest().chatModel());

            switch (task.getStatus()) {
                case SUCCESS -> {
                    summary.set(task.getResult());
                    clearTask();
                }
                case ERROR -> {
                    error.set(task.getException());
                    clearTask();
                }
                default -> {
                }
            }
            return;
        }

        if (state.get() == State.READY) {
            generate();
        }
    }

    private void regenerate(FullBibEntry identifier) {
        clearSummary(identifier);
        generate(identifier);
    }

    private void regenerateCustom(FullBibEntry identifier) {
        if (identifier == null) {
            return;
        }

        AiSummaryParametersDialog parametersDialog = new AiSummaryParametersDialog();
        Optional<Boolean> result = dialogService.showCustomDialogAndWait(parametersDialog);

        if (result.isEmpty() || !result.get()) {
            return;
        }

        @Nullable Summarizator customSummarizator = parametersDialog.summarizatorProperty().get();

        if (customSummarizator == null) {
            return;
        }

        summarizator.unbind();
        summarizator.set(customSummarizator);

        clearSummary(identifier);
        startSummarization(identifier);
    }

    private void generate(FullBibEntry identifier) {
        setDefaultModels();
        clearSummary(identifier);
        startSummarization(identifier);
    }

    public void clearSummary(FullBibEntry fullEntry) {
        if (fullEntry == null) {
            return;
        }

        inMemoryCache.remove(fullEntry.entry());

        fullEntry.toAiSummaryIdentifier()
                 .ifPresent(summariesRepository::clear);

        summary.set(null);
    }

    private void startSummarization(FullBibEntry fullEntry) {
        if (fullEntry == null) {
            return;
        }

        AiAgent agent = aiService.getDefaultAgent();
        if (agent == null) {
            return;
        }

        error.set(null);
        GenerateSummaryTask task = summarizationTaskAggregator.start(
                new GenerateSummaryTaskRequest(
                        filePreferences,
                        agent.chatModel(),
                        summarizator.get(),
                        fullEntry,
                        true
                )
        );

        currentTask.set(task);
        // The task may have finished before the status listener was attached
        updateByTaskState(task, task.getStatus());
    }

    private void updateByTaskState(GenerateSummaryTask task, TrackedBackgroundTask.Status value) {
        UiTaskExecutor.runInJavaFXThread(() -> {
            if (currentTask.get() != task) {
                return;
            }
            switch (value) {
                case TrackedBackgroundTask.Status.ERROR -> {
                    error.set(task.getException());
                    clearTask();
                }
                case TrackedBackgroundTask.Status.SUCCESS -> {
                    summary.set(task.getResult());
                    clearTask();
                }
            }
        });
    }

    public ObjectProperty<FullBibEntry> entryProperty() {
        return entry;
    }

    public FullBibEntry getEntry() {
        return entry.get();
    }

    public void setEntry(FullBibEntry entry) {
        this.entry.set(entry);
    }

    public ObjectProperty<State> stateProperty() {
        return state;
    }

    public ObjectProperty<Exception> errorProperty() {
        return error;
    }

    public ObjectProperty<AiSummary> summaryProperty() {
        return summary;
    }

    public ObjectProperty<Summarizator> summarizatorProperty() {
        return summarizator;
    }

    public ObjectProperty<ChatModel> chatModelProperty() {
        return chatModel;
    }
}
