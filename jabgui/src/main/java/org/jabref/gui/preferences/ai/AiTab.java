package org.jabref.gui.preferences.ai;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.StringProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preferences.ai.AiTabViewModel.ConnectionTestState;
import org.jabref.gui.preferences.forms.PasswordFieldEditor;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.logic.ai.AiNamingUtils;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.ai.embedding.EmbeddingModelMetadataService;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.help.HelpFile;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.ai.llm.AiProvider;

import com.dlsc.unitfx.IntegerInputField;

import static org.jabref.gui.preferences.forms.FormMetrics.GAP;

public class AiTab extends AbstractPreferenceTabView<AiTabViewModel> {

    private static final String HUGGING_FACE_CHAT_MODEL_PROMPT = "TinyLlama/TinyLlama_v1.1 (or any other model name)";

    private final BooleanBinding aiDisabled;

    private TabPane templatesTabPane;
    private ComboBox<String> chatModelCombo;

    public AiTab(GuiPreferences preferences,
                 DialogService dialogService,
                 TaskExecutor taskExecutor,
                 NativeDesktop nativeDesktop,
                 AiService aiService,
                 AiPreferences workingAiPreferences) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.viewModel = new AiTabViewModel(
                preferences.getAiPreferences(),
                workingAiPreferences,
                aiService.getModelService(),
                taskExecutor,
                new EmbeddingModelMetadataService(workingAiPreferences));
        this.aiDisabled = viewModel.enableAi().not();

        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("AI");
    }

    private void buildView() {
        TextField embeddingModelSizeField = new TextField();
        embeddingModelSizeField.setEditable(false);
        embeddingModelSizeField.setFocusTraversable(false);
        embeddingModelSizeField.textProperty().bind(viewModel.selectedEmbeddingModelSizeProperty());

        TextField embeddingModelMaxChunkSizeField = new TextField();
        embeddingModelMaxChunkSizeField.setEditable(false);
        embeddingModelMaxChunkSizeField.setFocusTraversable(false);
        embeddingModelMaxChunkSizeField.textProperty().bind(viewModel.selectedEmbeddingModelMaxChunkSizeProperty().asString());

        setContent(form()

                .section(Localization.lang("General"), general -> general
                                // [impl->feat~ai.llms.providers~1]
                                .checkbox(Localization.lang("Enable AI functionality in JabRef"), viewModel.enableAi(),
                                        enableAi -> enableAi
                                                .description(Localization.lang("Chat with entries, summarize them, and turn citations into BibTeX or BibLaTeX entries."))),
                        generalSection -> generalSection.help(HelpFile.AI_GENERAL_SETTINGS))

                .section(Localization.lang("Connection"), connection -> connection
                        .combo(Localization.lang("AI provider"),
                                viewModel.aiProvidersProperty(),
                                viewModel.selectedAiProviderProperty(),
                                AiNamingUtils::getDisplayName,
                                provider -> provider.disableWhen(viewModel.disableBasicSettingsProperty()))
                        .field(Localization.lang("Chat model"), buildChatModelCombo(),
                                chatModel -> chatModel.disableWhen(viewModel.disableBasicSettingsProperty())
                                                      .validate(viewModel.getChatModelValidationStatus()))
                        .field(Localization.lang("API key"), PasswordFieldEditor.create(viewModel.apiKeyProperty())
                                                                                .withRevealButton()
                                                                                .withClearButton()
                                                                                .field(),
                                key -> key.disableWhen(viewModel.disableBasicSettingsProperty())
                                          .validate(viewModel.getApiTokenValidationStatus()))
                        // [impl->req~ai.llms.test-connection~1]
                        .button(Localization.lang("Test connection"), this::testConnection,
                                test -> test.disableWhen(Bindings.or(viewModel.disableBasicSettingsProperty(),
                                                    viewModel.connectionTestStateProperty().isEqualTo(ConnectionTestState.TESTING)))
                                            .configure(this::bindTestConnectionButton))
                        .custom(buildTestConnectionDetailsArea(),
                                details -> details.visibleWhen(viewModel.connectionTestDetailsProperty().isNotEmpty())))

                .section(Localization.lang("Expert settings"), expertSettings -> expertSettings
                                .checkbox(Localization.lang("Customize expert settings"), viewModel.customizeExpertSettingsProperty(),
                                        // Its band is disabled while it is off or AI is off, which covers every expert
                                        // control; individual controls only add their own extra conditions on top.
                                        customize -> customize.disableWhen(viewModel.disableBasicSettingsProperty())
                                                              .dependents(expert -> expert
                                                                      .stringField(Localization.lang("API base URL (used only for LLM)"), viewModel.apiBaseUrlProperty(),
                                                                              baseUrl -> baseUrl.disableWhen(viewModel.disableApiBaseUrlProperty())
                                                                                                .validate(viewModel.getApiBaseUrlValidationStatus())
                                                                                                .attach(buildResetApiBaseUrlButton()))
                                                                      .searchableCombo(Localization.lang("Embedding model"),
                                                                              viewModel.embeddingModelsProperty(),
                                                                              viewModel.selectedEmbeddingModelProperty(),
                                                                              model -> model != null ? model : "",
                                                                              embedding -> embedding.validate(viewModel.getEmbeddingModelValidationStatus()))
                                                                      .field(Localization.lang("Embedding model size"), embeddingModelSizeField)
                                                                      .field(Localization.lang("Embedding model maximum chunk size"), embeddingModelMaxChunkSizeField)
                                                                      // The six numeric expert settings, as two columns of caption-above-field cells.
                                                                      // [impl->feat~ai.expert-settings.chat-inference-global~1]
                                                                      // [impl->feat~ai.expert-settings.rag-global~1]
                                                                      .columns(expertColumns -> expertColumns
                                                                              .group(leftColumn -> leftColumn
                                                                                      .stackedField(Localization.lang("Context window size"), integerField(viewModel.contextWindowSizeProperty()),
                                                                                              windowSize -> windowSize.validate(viewModel.getMessageWindowSizeValidationStatus()))
                                                                                      .stackedField(Localization.lang("RAG - maximum results count"), integerField(viewModel.ragMaxResultsCountProperty()),
                                                                                              resultsCount -> resultsCount.validate(viewModel.getRagMaxResultsCountValidationStatus()))
                                                                                      .stackedField(Localization.lang("Document splitter - chunk size"), integerField(viewModel.documentSplitterChunkSizeProperty()),
                                                                                              chunkSize -> chunkSize.validate(viewModel.getDocumentSplitterChunkSizeValidationStatus())))
                                                                              .group(rightColumn -> rightColumn
                                                                                      // [impl->req~ai.expert-settings.chat-inference-global.temperature~1]
                                                                                      .stackedField(Localization.lang("Temperature"), textField(viewModel.temperatureProperty()),
                                                                                              temperature -> temperature.validate(viewModel.getTemperatureTypeValidationStatus())
                                                                                                                        .validate(viewModel.getTemperatureRangeValidationStatus()))
                                                                                      .stackedField(Localization.lang("RAG - minimum score"), textField(viewModel.ragMinScoreProperty()),
                                                                                              minScore -> minScore.validate(viewModel.getRagMinScoreTypeValidationStatus())
                                                                                                                  .validate(viewModel.getRagMinScoreRangeValidationStatus()))
                                                                                      .stackedField(Localization.lang("Document splitter - overlap size"), integerField(viewModel.documentSplitterOverlapSizeProperty()),
                                                                                              overlapSize -> overlapSize.validate(viewModel.getDocumentSplitterOverlapSizeValidationStatus()))))
                                                                      .checkbox(Localization.lang("Enable AI provider debugging"), viewModel.enableAiDebugProviderProperty())
                                                                      .button(Localization.lang("Reset expert settings to default"), IconTheme.JabRefIcons.REFRESH, viewModel::resetExpertSettings))),
                        expertSection -> expertSection.help(HelpFile.AI_EXPERT_SETTINGS))

                // [impl->feat~ai.expert-settings.templates~1]
                .section(Localization.lang("Templates"), templates -> templates
                                .custom(buildTemplatesRegion()),
                        templatesSection -> templatesSection.help(HelpFile.AI_TEMPLATES))

                .section(Localization.lang("Miscellaneous"), miscellaneous -> miscellaneous
                        // [impl->feat~ai.ingestion.automatic-trigger~1]
                        .checkbox(Localization.lang("Automatically generate embeddings for new entries"), viewModel.autoGenerateEmbeddings(),
                                embeddings -> embeddings.disableWhen(Bindings.or(aiDisabled, viewModel.disableAutoGenerateEmbeddings())))
                        // [impl->feat~ai.summarization.entries.auto~1]
                        .checkbox(Localization.lang("Automatically generate summaries for new entries"), viewModel.autoGenerateSummaries(),
                                summaries -> summaries.disableWhen(Bindings.or(aiDisabled, viewModel.disableAutoGenerateSummaries())))
                        .checkbox(Localization.lang("Generate follow-up questions after AI response"), viewModel.generateFollowUpQuestionsProperty(),
                                followUp -> followUp.disableWhen(viewModel.disableBasicSettingsProperty())
                                                    .dependents(questions -> questions
                                                            .field(Localization.lang("Number of follow-up questions"), buildFollowUpQuestionsCountSpinner())))
                        // [impl->feat~ai.response-engines.default~1]
                        .combo(Localization.lang("Default response engine"),
                                viewModel.responseEngineKindsProperty(),
                                viewModel.responseEngineProperty(),
                                AiNamingUtils::getDisplayName,
                                engine -> engine.disableWhen(viewModel.disableExpertSettingsProperty()))
                        // [impl->feat~ai.summarization.algorithm.default~1]
                        .combo(Localization.lang("Default summarization algorithm"),
                                viewModel.summarizationAlgorithmsProperty(),
                                viewModel.summarizationAlgorithmProperty(),
                                AiNamingUtils::getDisplayName,
                                algorithm -> algorithm.disableWhen(viewModel.disableExpertSettingsProperty()))
                        .combo(Localization.lang("Default token estimation algorithm"),
                                viewModel.tokenEstimationAlgorithmsProperty(),
                                viewModel.tokenEstimationAlgorithmProperty(),
                                AiNamingUtils::getDisplayName,
                                estimator -> estimator.disableWhen(viewModel.disableExpertSettingsProperty())))
                .build());
    }

    private void testConnection() {
        // A typed model name reaches the view model only on commit.
        chatModelCombo.commitValue();
        viewModel.testConnection();
    }

    private void bindTestConnectionButton(Button button) {
        ReadOnlyObjectProperty<ConnectionTestState> state = viewModel.connectionTestStateProperty();
        button.textProperty().bind(state.map(value -> switch (value) {
            case IDLE ->
                    Localization.lang("Test connection");
            case TESTING ->
                    Localization.lang("Testing...");
            case SUCCESS ->
                    Localization.lang("Connection successful");
            case FAILED ->
                    Localization.lang("Connection failed");
        }));
        button.graphicProperty().bind(state.map(value -> switch (value) {
            case IDLE ->
                    null;
            case TESTING ->
                    IconTheme.JabRefIcons.REFRESH.getGraphicNode();
            case SUCCESS ->
                    IconTheme.JabRefIcons.SUCCESS.getGraphicNode();
            case FAILED ->
                    IconTheme.JabRefIcons.ERROR.getGraphicNode();
        }));
        BindingsHelper.listen(state, value -> {
            button.getStyleClass().removeAll("text-success", "text-danger");
            switch (value) {
                case SUCCESS ->
                        button.getStyleClass().add("text-success");
                case FAILED ->
                        button.getStyleClass().add("text-danger");
                default -> {
                }
            }
        });
    }

    /// Read-only text area rather than a label, so that the error message (e.g., the `ollama pull` command) can be copied.
    private TextArea buildTestConnectionDetailsArea() {
        TextArea details = new TextArea();
        details.setEditable(false);
        details.setWrapText(true);
        details.setPrefRowCount(2);
        details.textProperty().bind(viewModel.connectionTestDetailsProperty());
        return details;
    }

    /// Editable combo whose prompt switches to a model-name hint once Hugging Face is selected.
    private ComboBox<String> buildChatModelCombo() {
        ComboBox<String> combo = new ComboBox<>();
        chatModelCombo = combo;
        combo.setEditable(true);
        combo.setMaxWidth(Double.MAX_VALUE);
        combo.itemsProperty().bind(viewModel.chatModelsProperty());
        combo.valueProperty().bindBidirectional(viewModel.selectedChatModelProperty());
        viewModel.selectedAiProviderProperty().addListener((_, _, newValue) -> {
            if (newValue == AiProvider.HUGGING_FACE) {
                combo.setPromptText(HUGGING_FACE_CHAT_MODEL_PROMPT);
            }
        });
        return combo;
    }

    private Spinner<Integer> buildFollowUpQuestionsCountSpinner() {
        Spinner<Integer> spinner = new Spinner<>();
        spinner.setEditable(true);
        spinner.setMaxWidth(100.0);
        spinner.setValueFactory(AiTabViewModel.followUpQuestionsCountValueFactory);
        spinner.getValueFactory().valueProperty().bindBidirectional(viewModel.followUpQuestionsCountProperty().asObject());
        return spinner;
    }

    /// [IntegerInputField] holds a nullable `Integer`; mirror it onto the view model's
    /// primitive property in both directions, mapping `null` to zero.
    private IntegerInputField integerField(IntegerProperty value) {
        IntegerInputField field = new IntegerInputField();
        field.setValue(value.getValue());
        field.valueProperty().addListener((_, _, newValue) -> {
            int newInt = newValue == null ? 0 : newValue;
            if (value.get() != newInt) {
                value.set(newInt);
            }
        });
        value.addListener((_, _, newValue) -> {
            int newInt = newValue == null ? 0 : newValue.intValue();
            if (field.getValue() == null || field.getValue() != newInt) {
                field.setValue(newInt);
            }
        });
        return field;
    }

    private TextField textField(StringProperty value) {
        TextField field = new TextField();
        field.textProperty().bindBidirectional(value);
        return field;
    }

    private Button buildResetApiBaseUrlButton() {
        Button resetButton = new Button();
        resetButton.setGraphic(IconTheme.JabRefIcons.REFRESH.getGraphicNode());
        resetButton.getStyleClass().addAll(StyleClasses.NARROW_ICON_BUTTON);
        resetButton.setTooltip(new Tooltip(Localization.lang("Reset to default")));
        resetButton.setOnAction(_ -> viewModel.resetApiBaseUrl());
        return resetButton;
    }

    /// One tab per prompt template, plus the two reset buttons underneath.
    private Node buildTemplatesRegion() {
        templatesTabPane = new TabPane();
        templatesTabPane.getTabs().addAll(
                // [impl->feat~ai.chat.customize-system-prompt~1]
                templateTab(Localization.lang("System message for chatting"), viewModel.chattingSystemMessageTemplateProperty(), viewModel::resetChattingSystemMessageTemplate),
                // [impl->feat~ai.response-engines.embeddings-search.prompt~1]
                // [impl->feat~ai.response-engines.full-document.prompt~1]
                templateTab(Localization.lang("User message for chatting"), viewModel.chattingUserMessageTemplateProperty(), viewModel::resetChattingUserMessageTemplate),
                // [impl->feat~ai.summarization.algorithms.chunked.system-prompt-chunk~1]
                templateTab(Localization.lang("System message for summarization of a chunk"), viewModel.summarizationChunkSystemMessageTemplateProperty(), viewModel::resetSummarizationChunkSystemMessageTemplate),
                // [impl->feat~ai.summarization.algorithms.chunked.system-prompt-combine~1]
                templateTab(Localization.lang("System message for summarization of several chunks"), viewModel.summarizationCombineSystemMessageTemplateProperty(), viewModel::resetSummarizationCombineSystemMessageTemplate),
                // [impl->feat~ai.summarization.algorithms.full.system-prompt~1]
                templateTab(Localization.lang("System message for 'full document' summarization"), viewModel.summarizationFullDocumentSystemMessageTemplateProperty(), viewModel::resetSummarizationFullDocumentSystemMessageTemplate),
                // [impl->feat~ai.citation-parsing.system-prompt-config~1]
                templateTab(Localization.lang("System message for parsing raw citations"), viewModel.citationParsingSystemMessageTemplateProperty(), viewModel::resetCitationParsingSystemMessageTemplate),
                templateTab(Localization.lang("Markdown chat export template"), viewModel.markdownChatExportTemplateProperty(), viewModel::resetMarkdownChatExportTemplate),
                templateTab(Localization.lang("Template for follow-up questions"), viewModel.followUpQuestionsTemplateProperty(), viewModel::resetFollowUpQuestionsTemplate));

        Button resetCurrent = resetButton(Localization.lang("Reset current template"), this::resetCurrentTemplate);
        Button resetAll = resetButton(Localization.lang("Reset templates to default"), viewModel::resetTemplates);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(GAP, resetCurrent, spacer, resetAll);
        buttons.setAlignment(Pos.CENTER_LEFT);

        return new VBox(GAP, templatesTabPane, buttons);
    }

    /// A template tab; its reset action is carried on the tab itself so that "reset current
    /// template" needs no chain of identity comparisons.
    ///
    /// The text area sits in a wrapper rather than being the content directly: [Tab] writes
    /// through to its content's `disable` property (on [Tab#setContent], on being added to a
    /// [TabPane], and whenever the tab itself is disabled), which throws against a bound
    /// value. The wrapper absorbs those writes; the text area keeps its own binding and the
    /// effective state is the union of both.
    private Tab templateTab(String title, StringProperty template, Runnable reset) {
        TextArea textArea = new TextArea();
        textArea.textProperty().bindBidirectional(template);
        textArea.disableProperty().bind(aiDisabled);

        Tab tab = new Tab(title, new StackPane(textArea));
        tab.setClosable(false);
        tab.setUserData(reset);
        return tab;
    }

    private void resetCurrentTemplate() {
        Tab selected = templatesTabPane.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getUserData() instanceof Runnable reset) {
            reset.run();
        }
    }

    private Button resetButton(String text, Runnable action) {
        Button button = new Button(text);
        button.setGraphic(IconTheme.JabRefIcons.REFRESH.getGraphicNode());
        button.setOnAction(_ -> action.run());
        button.disableProperty().bind(aiDisabled);
        return button;
    }
}
