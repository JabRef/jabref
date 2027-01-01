package org.jabref.gui.preferences.ai;

import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;

import org.jabref.gui.util.BaseDialog;
import org.jabref.gui.util.IconValidationDecorator;
import org.jabref.gui.util.ViewModelListCellFactory;
import org.jabref.logic.ai.AiNamingUtils;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.ai.llm.LlmProviderType;

import com.airhacks.afterburner.views.ViewLoader;
import de.saxsys.mvvmfx.utils.validation.visualization.ControlsFxVisualizer;

// [impl->req~ai.profiles.providers~1]
// [impl->req~ai.llms.test-connection~1]
public class EditLlmProviderDialog extends BaseDialog<Boolean> {
    @FXML private TextField labelField;
    @FXML private ComboBox<LlmProviderType> typeCombo;
    @FXML private TextField apiBaseUrlField;
    @FXML private Button resetUrlButton;
    @FXML private PasswordField apiKeyField;
    @FXML private Button testButton;
    @FXML private ProgressIndicator spinner;
    @FXML private Label statusLabel;
    @FXML private Label detailsLabel;

    private final EditLlmProviderViewModel viewModel;
    private final ControlsFxVisualizer visualizer = new ControlsFxVisualizer();

    public EditLlmProviderDialog(
            LlmProviderItemViewModel item,
            String title,
            ObservableList<LlmProviderItemViewModel> existingProviders,
            AiModelService aiModelService,
            TaskExecutor taskExecutor
    ) {
        setTitle(title);
        this.viewModel = new EditLlmProviderViewModel(item, existingProviders, aiModelService, taskExecutor);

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
        labelField.textProperty().bindBidirectional(viewModel.labelProperty());

        typeCombo.setItems(viewModel.availableTypesProperty());
        typeCombo.valueProperty().bindBidirectional(viewModel.typeProperty());
        new ViewModelListCellFactory<LlmProviderType>()
                .withText(AiNamingUtils::getDisplayName)
                .install(typeCombo);

        apiBaseUrlField.textProperty().bindBidirectional(viewModel.apiBaseUrlProperty());
        apiBaseUrlField.disableProperty().bind(viewModel.disableApiBaseUrlProperty());
        resetUrlButton.disableProperty().bind(viewModel.disableApiBaseUrlProperty());

        apiKeyField.textProperty().bindBidirectional(viewModel.apiKeyProperty());
        apiKeyField.disableProperty().bind(viewModel.disableApiKeyProperty());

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
            visualizer.initVisualization(viewModel.labelValidation(), labelField, true);
            visualizer.initVisualization(viewModel.apiBaseUrlValidation(), apiBaseUrlField, true);
            visualizer.initVisualization(viewModel.apiKeyValidation(), apiKeyField, true);
            labelField.requestFocus();
        });
    }

    @FXML
    private void resetApiBaseUrl() {
        viewModel.resetApiBaseUrl();
    }

    @FXML
    private void testConnection() {
        viewModel.testConnection();
    }
}
