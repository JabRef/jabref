package org.jabref.gui.preferences.ai;

import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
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
import org.jabref.logic.ai.AiNamingUtils;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.ai.llm.LlmProviderType;

import de.saxsys.mvvmfx.utils.validation.visualization.ControlsFxVisualizer;
import org.jspecify.annotations.NullMarked;

// [impl->req~ai.profiles.providers~1]
// [impl->req~ai.llms.test-connection~1]
@NullMarked
public class EditLlmProviderDialog extends BaseDialog<Boolean> {
    private final EditLlmProviderViewModel viewModel;
    private final ControlsFxVisualizer visualizer = new ControlsFxVisualizer();

    private final TextField labelField = new TextField();
    private final ComboBox<LlmProviderType> typeCombo = new ComboBox<>();
    private final TextField apiBaseUrlField = new TextField();
    private final PasswordField apiKeyField = new PasswordField();

    public EditLlmProviderDialog(
            LlmProviderItemViewModel item,
            String title,
            ObservableList<LlmProviderItemViewModel> existingProviders,
            AiModelService aiModelService,
            TaskExecutor taskExecutor
    ) {
        setTitle(title);
        this.viewModel = new EditLlmProviderViewModel(item, existingProviders, aiModelService, taskExecutor);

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
            visualizer.initVisualization(viewModel.labelValidation(), labelField, true);
            visualizer.initVisualization(viewModel.apiBaseUrlValidation(), apiBaseUrlField, true);
            visualizer.initVisualization(viewModel.apiKeyValidation(), apiKeyField, true);
            labelField.requestFocus();
        });
    }

    private VBox buildContent() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));

        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(120);
        ColumnConstraints fieldCol = new ColumnConstraints();
        fieldCol.setHgrow(Priority.ALWAYS);
        fieldCol.setMinWidth(320);
        grid.getColumnConstraints().addAll(labelCol, fieldCol);

        labelField.textProperty().bindBidirectional(viewModel.labelProperty());
        labelField.setPromptText(Localization.lang("e.g. Work OpenAI"));

        typeCombo.setItems(viewModel.availableTypesProperty());
        typeCombo.valueProperty().bindBidirectional(viewModel.typeProperty());
        typeCombo.setMaxWidth(Double.MAX_VALUE);
        new ViewModelListCellFactory<LlmProviderType>()
                .withText(AiNamingUtils::getDisplayName)
                .install(typeCombo);

        apiBaseUrlField.textProperty().bindBidirectional(viewModel.apiBaseUrlProperty());
        apiBaseUrlField.disableProperty().bind(viewModel.disableApiBaseUrlProperty());

        Button resetUrlButton = new Button();
        resetUrlButton.setGraphic(IconTheme.JabRefIcons.REFRESH.getGraphicNode());
        resetUrlButton.disableProperty().bind(viewModel.disableApiBaseUrlProperty());
        resetUrlButton.setOnAction(_ -> viewModel.resetApiBaseUrl());

        HBox urlRow = new HBox(6, apiBaseUrlField, resetUrlButton);
        HBox.setHgrow(apiBaseUrlField, Priority.ALWAYS);

        apiKeyField.textProperty().bindBidirectional(viewModel.apiKeyProperty());
        apiKeyField.disableProperty().bind(viewModel.disableApiKeyProperty());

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

        grid.add(new Label(Localization.lang("Label")), 0, 0);
        grid.add(labelField, 1, 0);

        grid.add(new Label(Localization.lang("Type")), 0, 1);
        grid.add(typeCombo, 1, 1);

        grid.add(new Label(Localization.lang("API base URL")), 0, 2);
        grid.add(urlRow, 1, 2);

        grid.add(new Label(Localization.lang("API key")), 0, 3);
        grid.add(apiKeyField, 1, 3);

        grid.add(testRow, 1, 4);
        grid.add(detailsLabel, 1, 5);

        return new VBox(grid);
    }
}
