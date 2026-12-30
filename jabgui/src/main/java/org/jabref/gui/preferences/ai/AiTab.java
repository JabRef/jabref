package org.jabref.gui.preferences.ai;

import java.util.List;

import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.StringProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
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
import org.jabref.gui.preferences.forms.PasswordFieldEditor;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.gui.util.ValueTableCellFactory;
import org.jabref.logic.ai.AiNamingUtils;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.ai.embedding.EmbeddingModelMetadataService;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.help.HelpFile;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;

import com.dlsc.unitfx.IntegerInputField;

import static org.jabref.gui.preferences.forms.FormMetrics.GAP;

public class AiTab extends AbstractPreferenceTabView<AiTabViewModel> {

    private final BooleanBinding aiDisabled;

    private TabPane templatesTabPane;
    private TableView<LlmProviderItemViewModel> providersTable;
    private TableView<AiAgentItemViewModel> agentsTable;

    public AiTab(GuiPreferences preferences,
                 DialogService dialogService,
                 TaskExecutor taskExecutor,
                 NativeDesktop nativeDesktop,
                 AiService aiService,
                 AiPreferences workingAiPreferences) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.viewModel = new AiTabViewModel(
                preferences,
                workingAiPreferences,
                aiService.getModelService(),
                taskExecutor,
                new EmbeddingModelMetadataService(workingAiPreferences),
                dialogService);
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
                                                .description(Localization.lang("Chat with entries, summarize them, and turn citations into BibTeX or BibLaTeX entries.")))
                                // [impl->feat~ai.ingestion.automatic-trigger~1]
                                .checkbox(Localization.lang("Automatically generate embeddings for new entries"), viewModel.autoGenerateEmbeddings(),
                                        embeddings -> embeddings.disableWhen(aiDisabled))
                                // [impl->feat~ai.summarization.entries.auto~1]
                                .checkbox(Localization.lang("Automatically generate summaries for new entries"), viewModel.autoGenerateSummaries(),
                                        summaries -> summaries.disableWhen(aiDisabled))
                                .checkbox(Localization.lang("Generate follow-up questions after AI response"), viewModel.generateFollowUpQuestionsProperty(),
                                        followUp -> followUp.disableWhen(aiDisabled)
                                                            .dependents(questions -> questions
                                                                    .field(Localization.lang("Number of follow-up questions"), buildFollowUpQuestionsCountSpinner())))
                                // [impl->feat~ai.response-engines.default~1]
                                .combo(Localization.lang("Default response engine"),
                                        viewModel.responseEngineKindsProperty(),
                                        viewModel.responseEngineProperty(),
                                        AiNamingUtils::getDisplayName,
                                        engine -> engine.disableWhen(aiDisabled))
                                // [impl->feat~ai.summarization.algorithm.default~1]
                                .combo(Localization.lang("Default summarization algorithm"),
                                        viewModel.summarizationAlgorithmsProperty(),
                                        viewModel.summarizationAlgorithmProperty(),
                                        AiNamingUtils::getDisplayName,
                                        algorithm -> algorithm.disableWhen(aiDisabled))
                                .combo(Localization.lang("Token estimation algorithm"),
                                        viewModel.tokenEstimationAlgorithmsProperty(),
                                        viewModel.tokenEstimationAlgorithmProperty(),
                                        AiNamingUtils::getDisplayName,
                                        estimator -> estimator.disableWhen(aiDisabled)),
                        generalSection -> generalSection.help(HelpFile.AI_GENERAL_SETTINGS))

                .section(Localization.lang("LLM providers"), llmProviders -> llmProviders
                        .table(buildProvidersTable(), table -> table.disableWhen(aiDisabled))
                        .button(Localization.lang("Add"), this::addProvider,
                                add -> add.disableWhen(aiDisabled)))

                // [impl->req~ai.profiles.embedding~1]
                .section(Localization.lang("Embedding model"), embedding -> embedding
                        .combo(Localization.lang("Provider type"),
                                viewModel.embeddingProviderTypesProperty(),
                                viewModel.selectedEmbeddingProviderTypeProperty(),
                                AiNamingUtils::getDisplayName,
                                type -> type.disableWhen(aiDisabled))
                        .searchableCombo(Localization.lang("Embedding model"),
                                viewModel.embeddingModelsProperty(),
                                viewModel.selectedEmbeddingModelProperty(),
                                model -> model != null ? model : "",
                                model -> model.disableWhen(aiDisabled)
                                              .validate(viewModel.getEmbeddingModelValidationStatus()))
                        .field(Localization.lang("Embedding model size"), embeddingModelSizeField,
                                size -> size.disableWhen(aiDisabled))
                        .field(Localization.lang("Embedding model maximum chunk size"), embeddingModelMaxChunkSizeField,
                                maxChunk -> maxChunk.disableWhen(aiDisabled))
                        .stringField(Localization.lang("API base URL"), viewModel.embeddingApiBaseUrlProperty(),
                                url -> url.disableWhen(viewModel.disableEmbeddingConnectionFieldsProperty()))
                        .field(Localization.lang("API key"), PasswordFieldEditor.create(viewModel.embeddingApiKeyProperty())
                                                                                .withRevealButton()
                                                                                .withClearButton()
                                                                                .field(),
                                key -> key.disableWhen(viewModel.disableEmbeddingConnectionFieldsProperty())))

                .section(Localization.lang("AI agents"), agents -> agents
                        .table(buildAgentsTable(), table -> table.disableWhen(aiDisabled))
                        .button(Localization.lang("Add"), this::addAgent,
                                add -> add.disableWhen(viewModel.disableAddAgentProperty())))

                .section(Localization.lang("RAG settings"), ragSettings -> ragSettings
                                // [impl->feat~ai.expert-settings.rag-global~1]
                                .columns(ragColumns -> ragColumns
                                        .group(leftColumn -> leftColumn
                                                .stackedField(Localization.lang("Document splitter - chunk size"), integerField(viewModel.documentSplitterChunkSizeProperty()),
                                                        chunkSize -> chunkSize.disableWhen(aiDisabled)
                                                                              .validate(viewModel.getDocumentSplitterChunkSizeValidationStatus())))
                                        .group(rightColumn -> rightColumn
                                                .stackedField(Localization.lang("Document splitter - overlap size"), integerField(viewModel.documentSplitterOverlapSizeProperty()),
                                                        overlapSize -> overlapSize.disableWhen(aiDisabled)
                                                                                  .validate(viewModel.getDocumentSplitterOverlapSizeValidationStatus()))))
                                .button(Localization.lang("Reset RAG settings to default"), IconTheme.JabRefIcons.REFRESH, viewModel::resetRagSettings,
                                        reset -> reset.disableWhen(aiDisabled)),
                        ragSection -> ragSection.help(HelpFile.AI_EXPERT_SETTINGS))

                // [impl->feat~ai.expert-settings.templates~1]
                .section(Localization.lang("Templates"), templates -> templates
                                .custom(buildTemplatesRegion()),
                        templatesSection -> templatesSection.help(HelpFile.AI_TEMPLATES))

                .build());
    }

    private TableView<LlmProviderItemViewModel> buildProvidersTable() {
        providersTable = new TableView<>();
        providersTable.setItems(viewModel.providersProperty());
        providersTable.setPrefHeight(180);
        providersTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<LlmProviderItemViewModel, String> labelColumn = new TableColumn<>(Localization.lang("Label"));
        labelColumn.setCellValueFactory(cellData -> cellData.getValue().labelProperty());
        new ValueTableCellFactory<LlmProviderItemViewModel, String>()
                .withText(text -> text)
                .install(labelColumn);

        TableColumn<LlmProviderItemViewModel, String> typeColumn = new TableColumn<>(Localization.lang("Type"));
        typeColumn.setPrefWidth(140.0);
        typeColumn.setCellValueFactory(cellData -> cellData.getValue().typeDisplayNameProperty());
        new ValueTableCellFactory<LlmProviderItemViewModel, String>()
                .withText(text -> text)
                .install(typeColumn);

        TableColumn<LlmProviderItemViewModel, String> urlColumn = new TableColumn<>(Localization.lang("API base URL"));
        urlColumn.setCellValueFactory(cellData -> cellData.getValue().apiBaseUrlProperty());
        new ValueTableCellFactory<LlmProviderItemViewModel, String>()
                .withText(text -> text)
                .install(urlColumn);

        TableColumn<LlmProviderItemViewModel, Boolean> editColumn = new TableColumn<>();
        editColumn.setMinWidth(40.0);
        editColumn.setMaxWidth(40.0);
        editColumn.setCellValueFactory(_ -> BindingsHelper.constantOf(true));
        new ValueTableCellFactory<LlmProviderItemViewModel, Boolean>()
                .withGraphic(_ -> IconTheme.JabRefIcons.EDIT.getGraphicNode())
                .withOnMouseClickedEvent((provider, _) -> _ -> editProvider(provider))
                .install(editColumn);

        TableColumn<LlmProviderItemViewModel, Boolean> deleteColumn = new TableColumn<>();
        deleteColumn.setMinWidth(40.0);
        deleteColumn.setMaxWidth(40.0);
        deleteColumn.setCellValueFactory(_ -> BindingsHelper.constantOf(true));
        new ValueTableCellFactory<LlmProviderItemViewModel, Boolean>()
                .withGraphic(_ -> IconTheme.JabRefIcons.DELETE_ENTRY.getGraphicNode())
                .withOnMouseClickedEvent((provider, _) -> _ -> viewModel.removeProvider(provider))
                .install(deleteColumn);

        providersTable.getColumns().addAll(List.of(labelColumn, typeColumn, urlColumn, editColumn, deleteColumn));
        return providersTable;
    }

    private TableView<AiAgentItemViewModel> buildAgentsTable() {
        agentsTable = new TableView<>();
        agentsTable.setItems(viewModel.agentsProperty());
        agentsTable.setPrefHeight(200);
        agentsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<AiAgentItemViewModel, Boolean> defaultColumn = new TableColumn<>(Localization.lang("Default"));
        defaultColumn.setMinWidth(65.0);
        defaultColumn.setMaxWidth(75.0);
        defaultColumn.setCellValueFactory(cellData -> cellData.getValue().defaultAgentProperty());
        defaultColumn.setCellFactory(_ -> new TableCell<>() {
            private final RadioButton radioButton = new RadioButton();

            {
                radioButton.setOnAction(_ -> {
                    AiAgentItemViewModel item = getTableRow().getItem();
                    if (item != null) {
                        viewModel.setDefaultAgent(item);
                    }
                });
                setAlignment(Pos.CENTER);
            }

            @Override
            protected void updateItem(Boolean isDefault, boolean empty) {
                super.updateItem(isDefault, empty);
                if (empty || getTableRow().getItem() == null) {
                    setGraphic(null);
                } else {
                    radioButton.setSelected(Boolean.TRUE.equals(isDefault));
                    setGraphic(radioButton);
                }
            }
        });

        TableColumn<AiAgentItemViewModel, String> nameColumn = new TableColumn<>(Localization.lang("Name"));
        nameColumn.setCellValueFactory(cellData -> cellData.getValue().nameProperty());
        new ValueTableCellFactory<AiAgentItemViewModel, String>()
                .withText(text -> text)
                .install(nameColumn);

        TableColumn<AiAgentItemViewModel, String> providerColumn = new TableColumn<>(Localization.lang("LLM provider"));
        providerColumn.setCellValueFactory(cellData -> cellData.getValue().providerLabelProperty());
        new ValueTableCellFactory<AiAgentItemViewModel, String>()
                .withText(text -> text)
                .install(providerColumn);

        TableColumn<AiAgentItemViewModel, String> modelColumn = new TableColumn<>(Localization.lang("Chat model"));
        modelColumn.setCellValueFactory(cellData -> cellData.getValue().chatModelProperty());
        new ValueTableCellFactory<AiAgentItemViewModel, String>()
                .withText(text -> text)
                .install(modelColumn);

        TableColumn<AiAgentItemViewModel, Boolean> editColumn = new TableColumn<>();
        editColumn.setMinWidth(40.0);
        editColumn.setMaxWidth(40.0);
        editColumn.setCellValueFactory(_ -> BindingsHelper.constantOf(true));
        new ValueTableCellFactory<AiAgentItemViewModel, Boolean>()
                .withGraphic(_ -> IconTheme.JabRefIcons.EDIT.getGraphicNode())
                .withOnMouseClickedEvent((agent, _) -> _ -> editAgent(agent))
                .install(editColumn);

        TableColumn<AiAgentItemViewModel, Boolean> deleteColumn = new TableColumn<>();
        deleteColumn.setMinWidth(40.0);
        deleteColumn.setMaxWidth(40.0);
        deleteColumn.setCellValueFactory(_ -> BindingsHelper.constantOf(true));
        new ValueTableCellFactory<AiAgentItemViewModel, Boolean>()
                .withGraphic(_ -> IconTheme.JabRefIcons.DELETE_ENTRY.getGraphicNode())
                .withOnMouseClickedEvent((agent, _) -> _ -> viewModel.removeAgent(agent))
                .install(deleteColumn);

        agentsTable.getColumns().addAll(List.of(defaultColumn, nameColumn, providerColumn, modelColumn, editColumn, deleteColumn));
        return agentsTable;
    }

    private void addProvider() {
        if (viewModel.addProvider()) {
            providersTable.getSelectionModel().selectLast();
            providersTable.scrollTo(viewModel.providersProperty().size() - 1);
        }
    }

    private void editProvider(LlmProviderItemViewModel provider) {
        viewModel.editProvider(provider);
        providersTable.refresh();
        agentsTable.refresh();
    }

    private void addAgent() {
        if (viewModel.addAgent()) {
            agentsTable.getSelectionModel().selectLast();
            agentsTable.scrollTo(viewModel.agentsProperty().size() - 1);
        }
    }

    private void editAgent(AiAgentItemViewModel agent) {
        viewModel.editAgent(agent);
        agentsTable.refresh();
    }

    private Spinner<Integer> buildFollowUpQuestionsCountSpinner() {
        Spinner<Integer> spinner = new Spinner<>();
        spinner.setEditable(true);
        spinner.setMaxWidth(100.0);
        spinner.setValueFactory(AiTabViewModel.FOLLOW_UP_QUESTIONS_COUNT_VALUE_FACTORY);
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

    /// One tab per prompt template, plus the two reset buttons underneath.
    private Node buildTemplatesRegion() {
        templatesTabPane = new TabPane();
        templatesTabPane.getTabs().addAll(
                // [impl->feat~ai.chat.customize-system-prompt~1]
                templateTab(Localization.lang("Default system message for chatting"), viewModel.chattingSystemMessageTemplateProperty(), viewModel::resetChattingSystemMessageTemplate),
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
