package org.jabref.gui.preferences.ai;

import java.util.Objects;

import javafx.application.Platform;
import javafx.beans.property.IntegerProperty;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.util.BaseDialog;
import org.jabref.gui.util.IconValidationDecorator;
import org.jabref.gui.util.ViewModelListCellFactory;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import com.dlsc.unitfx.IntegerInputField;
import de.saxsys.mvvmfx.utils.validation.visualization.ControlsFxVisualizer;
import org.jspecify.annotations.NullMarked;

// [impl->req~ai.profiles.agents~1]
// [impl->feat~ai.expert-settings.chat-inference-global~1]
@NullMarked
public class EditAiAgentDialog extends BaseDialog<Boolean> {
    private final EditAiAgentViewModel viewModel;
    private final ControlsFxVisualizer visualizer = new ControlsFxVisualizer();

    private final TextField nameField = new TextField();
    private final ComboBox<LlmProviderItemViewModel> providerCombo = new ComboBox<>();
    private final ComboBox<String> chatModelCombo = new ComboBox<>();
    private final TextArea systemPromptArea = new TextArea();
    private final TextField temperatureField = new TextField();
    private final IntegerInputField contextWindowSizeField = new IntegerInputField();
    private final IntegerInputField ragMaxResultsField = new IntegerInputField();
    private final TextField ragMinScoreField = new TextField();

    public EditAiAgentDialog(
            AiAgentItemViewModel item,
            String title,
            ObservableList<LlmProviderItemViewModel> providers,
            ObservableList<AiAgentItemViewModel> existingAgents,
            AiModelService aiModelService,
            TaskExecutor taskExecutor,
            String defaultSystemPrompt,
            TokenEstimatorKind tokenEstimatorKind
    ) {
        setTitle(title);
        this.viewModel = new EditAiAgentViewModel(
                item,
                providers,
                existingAgents,
                aiModelService,
                taskExecutor,
                defaultSystemPrompt,
                tokenEstimatorKind
        );

        getDialogPane().setContent(buildContent());
        getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);

        Button okButton = (Button) getDialogPane().lookupButton(ButtonType.OK);
        okButton.disableProperty().bind(viewModel.validationStatus().validProperty().not());

        setResultConverter(button -> {
            if (button == ButtonType.OK) {
                viewModel.storeSettings();
                return true;
            }
            return false;
        });

        Platform.runLater(() -> {
            visualizer.setDecoration(new IconValidationDecorator());
            visualizer.initVisualization(viewModel.nameValidation(), nameField, true);
            visualizer.initVisualization(viewModel.providerValidation(), providerCombo, true);
            visualizer.initVisualization(viewModel.chatModelValidation(), chatModelCombo, true);
            visualizer.initVisualization(viewModel.temperatureTypeValidation(), temperatureField, true);
            visualizer.initVisualization(viewModel.temperatureRangeValidation(), temperatureField, true);
            visualizer.initVisualization(viewModel.contextWindowSizeValidation(), contextWindowSizeField, true);
            visualizer.initVisualization(viewModel.ragMaxResultsCountValidation(), ragMaxResultsField, true);
            visualizer.initVisualization(viewModel.ragMinScoreTypeValidation(), ragMinScoreField, true);
            visualizer.initVisualization(viewModel.ragMinScoreRangeValidation(), ragMinScoreField, true);
            nameField.requestFocus();
        });
    }

    private VBox buildContent() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));

        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(170);
        ColumnConstraints fieldCol = new ColumnConstraints();
        fieldCol.setHgrow(Priority.ALWAYS);
        fieldCol.setMinWidth(360);
        grid.getColumnConstraints().addAll(labelCol, fieldCol);

        nameField.textProperty().bindBidirectional(viewModel.nameProperty());
        nameField.setPromptText(Localization.lang("e.g. Research Assistant"));

        providerCombo.setItems(viewModel.providersProperty());
        providerCombo.valueProperty().bindBidirectional(viewModel.selectedProviderProperty());
        providerCombo.setMaxWidth(Double.MAX_VALUE);
        new ViewModelListCellFactory<LlmProviderItemViewModel>()
                .withText(LlmProviderItemViewModel::getLabel)
                .install(providerCombo);

        chatModelCombo.setEditable(true);
        chatModelCombo.setItems(viewModel.availableChatModelsProperty());
        chatModelCombo.valueProperty().bindBidirectional(viewModel.chatModelProperty());
        chatModelCombo.getEditor().setText(viewModel.chatModelProperty().get());
        chatModelCombo.getEditor().textProperty().addListener((_, _, newText) -> {
            String value = newText == null ? "" : newText;
            if (!Objects.equals(viewModel.chatModelProperty().get(), value)) {
                viewModel.chatModelProperty().set(value);
            }
        });
        viewModel.chatModelProperty().addListener((_, _, newValue) -> {
            String value = newValue == null ? "" : newValue;
            if (!Objects.equals(chatModelCombo.getEditor().getText(), value)) {
                chatModelCombo.getEditor().setText(value);
            }
        });
        chatModelCombo.disableProperty().bind(viewModel.disableChatModelAndConnectionProperty());
        chatModelCombo.setMaxWidth(Double.MAX_VALUE);

        systemPromptArea.textProperty().bindBidirectional(viewModel.systemPromptProperty());
        systemPromptArea.setPrefRowCount(4);
        systemPromptArea.setWrapText(true);

        Button resetPromptButton = new Button(Localization.lang("Reset"));
        resetPromptButton.setGraphic(IconTheme.JabRefIcons.REFRESH.getGraphicNode());
        resetPromptButton.setOnAction(_ -> viewModel.resetSystemPrompt());
        VBox promptBox = new VBox(4, systemPromptArea, resetPromptButton);

        temperatureField.textProperty().bindBidirectional(viewModel.temperatureProperty());

        bindIntegerField(contextWindowSizeField, viewModel.contextWindowSizeProperty());
        contextWindowSizeField.setMaxWidth(Double.MAX_VALUE);

        bindIntegerField(ragMaxResultsField, viewModel.ragMaxResultsCountProperty());
        ragMaxResultsField.setMaxWidth(Double.MAX_VALUE);

        ragMinScoreField.textProperty().bindBidirectional(viewModel.ragMinScoreProperty());

        Button testButton = new Button(Localization.lang("Test connection"));
        testButton.disableProperty().bind(viewModel.disableConnectionTestProperty());
        testButton.setOnAction(_ -> viewModel.testConnection());

        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(18, 18);
        spinner.visibleProperty().bind(viewModel.connectionTestStateProperty().isEqualTo(ConnectionTestState.TESTING));
        spinner.managedProperty().bind(spinner.visibleProperty());

        Label statusLabel = new Label();
        statusLabel.setWrapText(true);
        statusLabel.textProperty().bind(viewModel.connectionTestStateProperty().map(state -> switch (state) {
            case IDLE -> "";
            case TESTING -> Localization.lang("Testing connection...");
            case SUCCESS -> Localization.lang("Connection succeeded");
            case FAILED -> Localization.lang("Connection failed");
        }));

        Label detailsLabel = new Label();
        detailsLabel.setWrapText(true);
        detailsLabel.textProperty().bind(viewModel.connectionTestDetailsProperty());
        detailsLabel.visibleProperty().bind(viewModel.connectionTestDetailsProperty().isNotEmpty());
        detailsLabel.managedProperty().bind(detailsLabel.visibleProperty());

        HBox testRow = new HBox(10, testButton, spinner, statusLabel);

        grid.add(new Label(Localization.lang("Name")), 0, 0);
        grid.add(nameField, 1, 0);

        grid.add(new Label(Localization.lang("LLM provider")), 0, 1);
        grid.add(providerCombo, 1, 1);

        grid.add(new Label(Localization.lang("Chat model")), 0, 2);
        grid.add(chatModelCombo, 1, 2);

        grid.add(new Label(Localization.lang("System prompt")), 0, 3);
        grid.add(promptBox, 1, 3);

        grid.add(new Label(Localization.lang("Temperature")), 0, 4);
        grid.add(temperatureField, 1, 4);

        grid.add(new Label(Localization.lang("Context window size")), 0, 5);
        grid.add(contextWindowSizeField, 1, 5);

        grid.add(new Label(Localization.lang("RAG maximum results count")), 0, 6);
        grid.add(ragMaxResultsField, 1, 6);

        grid.add(new Label(Localization.lang("RAG minimum score")), 0, 7);
        grid.add(ragMinScoreField, 1, 7);

        grid.add(testRow, 1, 8);
        grid.add(detailsLabel, 1, 9);

        return new VBox(grid);
    }

    private static void bindIntegerField(IntegerInputField field, IntegerProperty value) {
        field.setValue(value.getValue());
        field.valueProperty().addListener((_, _, newValue) -> {
            int newInt = newValue == null ? 0 : newValue;
            if (value.get() != newInt) {
                value.set(newInt);
            }
        });
        value.addListener((_, _, newValue) -> {
            int newInt = newValue == null ? 0 : newValue.intValue();
            Integer currentFieldVal = field.getValue();
            if ((currentFieldVal == null && newInt != 0) || (currentFieldVal != null && currentFieldVal != newInt)) {
                field.setValue(newInt);
            }
        });
    }
}
