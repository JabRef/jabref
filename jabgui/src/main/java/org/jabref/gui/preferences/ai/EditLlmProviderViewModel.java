package org.jabref.gui.preferences.ai;

import java.util.Objects;

import javafx.beans.binding.BooleanExpression;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import org.jabref.gui.util.BindingsHelper;
import org.jabref.logic.ai.models.AiModelService;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.ai.llm.LlmProviderType;

import de.saxsys.mvvmfx.utils.validation.CompositeValidator;
import de.saxsys.mvvmfx.utils.validation.FunctionBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ObservableRuleBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ValidationMessage;
import de.saxsys.mvvmfx.utils.validation.ValidationStatus;
import de.saxsys.mvvmfx.utils.validation.Validator;
import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@NullMarked
public class EditLlmProviderViewModel {
    private static final Logger LOGGER = LoggerFactory.getLogger(EditLlmProviderViewModel.class);

    private final LlmProviderItemViewModel item;
    private final ObservableList<LlmProviderItemViewModel> existingProviders;
    private final AiModelService aiModelService;
    private final TaskExecutor taskExecutor;

    private final StringProperty label = new SimpleStringProperty("");
    private final ObjectProperty<LlmProviderType> type = new SimpleObjectProperty<>();
    private final StringProperty apiBaseUrl = new SimpleStringProperty("");
    private final StringProperty apiKey = new SimpleStringProperty("");

    private final ObservableList<LlmProviderType> availableTypes = FXCollections.observableArrayList(LlmProviderType.values());

    private final BooleanExpression disableApiBaseUrl;
    private final BooleanExpression disableApiKey;
    private final BooleanExpression disableConnectionTest;

    private final ObjectProperty<ConnectionTestState> connectionTestState = new SimpleObjectProperty<>(ConnectionTestState.IDLE);
    private final StringProperty connectionTestDetails = new SimpleStringProperty("");

    private final Validator labelValidator;
    private final Validator apiBaseUrlValidator;
    private final Validator apiKeyValidator;
    private final CompositeValidator compositeValidator = new CompositeValidator();

    public EditLlmProviderViewModel(
            LlmProviderItemViewModel item,
            ObservableList<LlmProviderItemViewModel> existingProviders,
            AiModelService aiModelService,
            TaskExecutor taskExecutor
    ) {
        this.item = item;
        this.existingProviders = existingProviders;
        this.aiModelService = aiModelService;
        this.taskExecutor = taskExecutor;

        this.label.set(item.getLabel());
        this.type.set(item.getType());
        this.apiBaseUrl.set(item.getApiBaseUrl());
        this.apiKey.set(item.getApiKey());

        BooleanExpression supportsCustomApiBaseUrl = BooleanExpression.booleanExpression(
                type.map(LlmProviderType::supportsCustomApiBaseUrl).orElse(false)
        );
        BooleanExpression supportsApiKey = BooleanExpression.booleanExpression(
                type.map(LlmProviderType::supportsApiKey).orElse(false)
        );
        BooleanExpression requiresApiKey = BooleanExpression.booleanExpression(
                type.map(LlmProviderType::requiresApiKey).orElse(false)
        );
        BooleanExpression supportsConnectionTest = BooleanExpression.booleanExpression(
                type.map(LlmProviderType::supportsConnectionTest).orElse(false)
        );
        BooleanExpression apiBaseUrlNotBlank = BooleanExpression.booleanExpression(
                apiBaseUrl.map(StringUtil::isNotBlank).orElse(false)
        );
        BooleanExpression apiKeyNotBlank = BooleanExpression.booleanExpression(
                apiKey.map(StringUtil::isNotBlank).orElse(false)
        );

        this.disableApiBaseUrl = supportsCustomApiBaseUrl.not();
        this.disableApiKey = supportsApiKey.not();
        this.disableConnectionTest = supportsConnectionTest.not()
                                                           .or(connectionTestState.isEqualTo(ConnectionTestState.TESTING));

        this.type.addListener((_, oldType, newType) -> {
            if (newType == null) {
                return;
            }
            if (oldType == null || StringUtil.isBlank(apiBaseUrl.get()) || apiBaseUrl.get().equals(oldType.getApiUrl())) {
                apiBaseUrl.set(newType.getApiUrl());
            } else if (!newType.supportsCustomApiBaseUrl()) {
                apiBaseUrl.set(newType.getApiUrl());
            }
            if (!newType.supportsApiKey()) {
                apiKey.set("");
            }
        });

        BindingsHelper.listen(() -> {
            connectionTestState.set(ConnectionTestState.IDLE);
            connectionTestDetails.set("");
        }, type, apiBaseUrl, apiKey);

        this.labelValidator = new FunctionBasedValidator<>(
                label,
                value -> !StringUtil.isBlank(value) && existingProviders.stream()
                                                                        .filter(other -> other != item)
                                                                        .noneMatch(other -> other.getLabel().trim().equalsIgnoreCase(value.trim())),
                ValidationMessage.error(Localization.lang("A unique provider label has to be provided"))
        );

        this.apiBaseUrlValidator = new ObservableRuleBasedValidator(
                supportsCustomApiBaseUrl.not().or(apiBaseUrlNotBlank),
                ValidationMessage.error(Localization.lang("API base URL has to be provided"))
        );

        this.apiKeyValidator = new ObservableRuleBasedValidator(
                requiresApiKey.not().or(apiKeyNotBlank),
                ValidationMessage.error(Localization.lang("An API key has to be provided"))
        );

        compositeValidator.addValidators(labelValidator, apiBaseUrlValidator, apiKeyValidator);
    }

    public void testConnection() {
        LlmProviderType currentType = type.get();
        if (currentType == null || !currentType.supportsConnectionTest()) {
            return;
        }
        String currentUrl = currentType.supportsCustomApiBaseUrl() ? apiBaseUrl.get() : currentType.getApiUrl();
        String currentKey = currentType.supportsApiKey() ? apiKey.get() : "";

        BackgroundTask.wrap(() -> {
                          aiModelService.testProviderConnection(currentType, currentUrl, currentKey);
                          return null;
                      }).onRunning(() -> {
                          connectionTestState.set(ConnectionTestState.TESTING);
                          connectionTestDetails.set("");
                      }).onSuccess(_ -> connectionTestState.set(ConnectionTestState.SUCCESS))
                      .onFailure(exception -> {
                          LOGGER.debug("LLM provider connection test failed", exception);
                          connectionTestDetails.set(Objects.toString(exception.getMessage(), exception.getClass().getSimpleName()));
                          connectionTestState.set(ConnectionTestState.FAILED);
                      })
                      .executeWith(taskExecutor);
    }

    public void resetApiBaseUrl() {
        LlmProviderType currentType = type.get();
        if (currentType != null) {
            apiBaseUrl.set(currentType.getApiUrl());
        }
    }

    public void storeSettings() {
        LlmProviderType currentType = type.get();
        item.setLabel(label.get().trim());
        item.setType(currentType);
        item.setApiBaseUrl(currentType.supportsCustomApiBaseUrl() ? apiBaseUrl.get().trim() : currentType.getApiUrl());
        item.setApiKey(currentType.supportsApiKey() ? apiKey.get() : "");
    }

    public StringProperty labelProperty() {
        return label;
    }

    public ObjectProperty<LlmProviderType> typeProperty() {
        return type;
    }

    public ObservableList<LlmProviderType> availableTypesProperty() {
        return availableTypes;
    }

    public StringProperty apiBaseUrlProperty() {
        return apiBaseUrl;
    }

    public StringProperty apiKeyProperty() {
        return apiKey;
    }

    public BooleanExpression disableApiBaseUrlProperty() {
        return disableApiBaseUrl;
    }

    public BooleanExpression disableApiKeyProperty() {
        return disableApiKey;
    }

    public BooleanExpression disableConnectionTestProperty() {
        return disableConnectionTest;
    }

    public ReadOnlyObjectProperty<ConnectionTestState> connectionTestStateProperty() {
        return connectionTestState;
    }

    public ReadOnlyStringProperty connectionTestDetailsProperty() {
        return connectionTestDetails;
    }

    public ValidationStatus labelValidation() {
        return labelValidator.getValidationStatus();
    }

    public ValidationStatus apiBaseUrlValidation() {
        return apiBaseUrlValidator.getValidationStatus();
    }

    public ValidationStatus apiKeyValidation() {
        return apiKeyValidator.getValidationStatus();
    }

    public ValidationStatus validationStatus() {
        return compositeValidator.getValidationStatus();
    }
}
