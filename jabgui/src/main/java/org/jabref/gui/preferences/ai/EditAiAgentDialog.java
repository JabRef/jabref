package org.jabref.gui.preferences.ai;

import java.util.Objects;

import javafx.application.Platform;
import javafx.beans.property.IntegerProperty;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;

import org.jabref.gui.util.BaseDialog;
import org.jabref.gui.util.IconValidationDecorator;
import org.jabref.gui.util.ViewModelListCellFactory;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import com.airhacks.afterburner.views.ViewLoader;
import com.dlsc.unitfx.IntegerInputField;
import de.saxsys.mvvmfx.utils.validation.visualization.ControlsFxVisualizer;

// [impl->req~ai.profiles.agents~1]
// [impl->feat~ai.expert-settings.chat-inference-global~1]
public class EditAiAgentDialog extends BaseDialog<Boolean> {
    @FXML private TextField nameField;
    @FXML private ComboBox<LlmProviderItemViewModel> providerCombo;
    @FXML private ComboBox<String> chatModelCombo;
    @FXML private TextArea systemPromptArea;
    @FXML private TextField temperatureField;
    @FXML private IntegerInputField contextWindowSizeField;
    @FXML private IntegerInputField ragMaxResultsField;
    @FXML private TextField ragMinScoreField;
    @FXML private Button testButton;
    @FXML private ProgressIndicator spinner;
    @FXML private Label statusLabel;
    @FXML private Label detailsLabel;

    private final EditAiAgentViewModel viewModel;
    private final ControlsFxVisualizer visualizer = new ControlsFxVisualizer();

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

        ViewLoader.view(this)
                  .load()
                  .setAsDialogPane(this);

        Button okButton = (Button) getDialogPane().lookupButton(ButtonType.OK);
        okButton.disableProperty().bind(viewModel.validationStatus().validProperty().not());

        setResultConverter(button -> {
            if (button == ButtonType.OK) {
                viewModel.storeSettings();
                return true;
            }
            return false;
        });
    }

    @FXML
    private void initialize() {
        nameField.textProperty().bindBidirectional(viewModel.nameProperty());

        providerCombo.setItems(viewModel.providersProperty());
        providerCombo.valueProperty().bindBidirectional(viewModel.selectedProviderProperty());
        new ViewModelListCellFactory<LlmProviderItemViewModel>()
                .withText(LlmProviderItemViewModel::getLabel)
                .install(providerCombo);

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

        systemPromptArea.textProperty().bindBidirectional(viewModel.systemPromptProperty());
        temperatureField.textProperty().bindBidirectional(viewModel.temperatureProperty());

        bindIntegerField(contextWindowSizeField, viewModel.contextWindowSizeProperty());
        bindIntegerField(ragMaxResultsField, viewModel.ragMaxResultsCountProperty());

        ragMinScoreField.textProperty().bindBidirectional(viewModel.ragMinScoreProperty());

        testButton.disableProperty().bind(viewModel.disableConnectionTestProperty());

        spinner.visibleProperty().bind(viewModel.connectionTestStateProperty().isEqualTo(ConnectionTestState.TESTING));
        spinner.managedProperty().bind(spinner.visibleProperty());

        statusLabel.textProperty().bind(viewModel.connectionTestStateProperty().map(state -> switch (state) {
            case IDLE ->
                    "";
            case TESTING ->
                    Localization.lang("Testing connection...");
            case SUCCESS ->
                    Localization.lang("Connection succeeded");
            case FAILED ->
                    Localization.lang("Connection failed");
        }));

        detailsLabel.textProperty().bind(viewModel.connectionTestDetailsProperty());
        detailsLabel.visibleProperty().bind(viewModel.connectionTestDetailsProperty().isNotEmpty());
        detailsLabel.managedProperty().bind(detailsLabel.visibleProperty());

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

    @FXML
    private void resetSystemPrompt() {
        viewModel.resetSystemPrompt();
    }

    @FXML
    private void testConnection() {
        viewModel.testConnection();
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
