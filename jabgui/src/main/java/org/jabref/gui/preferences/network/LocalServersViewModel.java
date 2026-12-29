package org.jabref.gui.preferences.network;

import java.net.URI;
import java.util.Optional;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import org.jabref.gui.StateManager;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.remote.CLIMessageHandler;
import org.jabref.http.server.manager.HttpServerManager;
import org.jabref.languageserver.controller.LanguageServerController;
import org.jabref.logic.UiMessageHandler;
import org.jabref.logic.citedrive.OAuthSessionRegistry;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.remote.RemotePreferences;
import org.jabref.logic.remote.RemoteUtil;
import org.jabref.logic.remote.server.RemoteListenerServerManager;

import de.saxsys.mvvmfx.utils.validation.CompositeValidator;
import de.saxsys.mvvmfx.utils.validation.FunctionBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ValidationMessage;
import de.saxsys.mvvmfx.utils.validation.ValidationStatus;
import de.saxsys.mvvmfx.utils.validation.Validator;
import org.jspecify.annotations.NullMarked;

/// The servers JabRef runs on this machine: the single-instance listener (remote operation), the
/// HTTP server and the language server. Part of the network settings; [NetworkTabViewModel] hands
/// the preference lifecycle on to it, so that the proxy and certificate settings stay apart from
/// starting and stopping servers.
@NullMarked
public class LocalServersViewModel {

    private final BooleanProperty remoteServerProperty = new SimpleBooleanProperty();
    private final StringProperty remotePortProperty = new SimpleStringProperty("");
    private final BooleanProperty enableHttpServerProperty = new SimpleBooleanProperty();
    private final StringProperty httpPortProperty = new SimpleStringProperty("");
    private final BooleanProperty enableLanguageServerProperty = new SimpleBooleanProperty();
    private final StringProperty languageServerPortProperty = new SimpleStringProperty("");

    private final Validator remotePortValidator;
    private final Validator httpPortValidator;
    private final Validator languageServerPortValidator;

    private final GuiPreferences preferences;
    private final RemotePreferences remotePreferences;
    private final HttpServerManager httpServerManager;
    private final LanguageServerController languageServerController;
    private final UiMessageHandler uiMessageHandler;
    private final OAuthSessionRegistry oAuthSessionRegistry;
    private final RemoteListenerServerManager remoteListenerServerManager;
    private final StateManager stateManager;

    public LocalServersViewModel(GuiPreferences preferences,
                                 HttpServerManager httpServerManager,
                                 LanguageServerController languageServerController,
                                 UiMessageHandler uiMessageHandler,
                                 OAuthSessionRegistry oAuthSessionRegistry,
                                 RemoteListenerServerManager remoteListenerServerManager,
                                 StateManager stateManager) {
        this.preferences = preferences;
        this.remotePreferences = preferences.getRemotePreferences();
        this.httpServerManager = httpServerManager;
        this.languageServerController = languageServerController;
        this.uiMessageHandler = uiMessageHandler;
        this.oAuthSessionRegistry = oAuthSessionRegistry;
        this.remoteListenerServerManager = remoteListenerServerManager;
        this.stateManager = stateManager;

        remotePortValidator = new FunctionBasedValidator<>(
                remotePortProperty,
                RemoteUtil::isStringUserPort,
                ValidationMessage.error("%s > %s %n %n %s".formatted(
                        Localization.lang("Network"),
                        Localization.lang("Remote operation"),
                        Localization.lang("You must enter an integer value in the interval 1025-65535"))));

        httpPortValidator = new FunctionBasedValidator<>(
                httpPortProperty,
                RemoteUtil::isStringUserPort,
                ValidationMessage.error(Localization.lang("You must enter an integer value in the interval 1025-65535")));

        languageServerPortValidator = new FunctionBasedValidator<>(
                languageServerPortProperty,
                RemoteUtil::isStringUserPort,
                ValidationMessage.error(Localization.lang("You must enter an integer value in the interval 1025-65535")));
    }

    public void setValues() {
        remoteServerProperty.setValue(remotePreferences.shouldEnableRemoteServer());
        remotePortProperty.setValue(String.valueOf(remotePreferences.getRemoteServerPort()));

        enableHttpServerProperty.setValue(remotePreferences.shouldEnableHttpServer());
        httpPortProperty.setValue(String.valueOf(remotePreferences.getHttpServerPort()));

        enableLanguageServerProperty.setValue(remotePreferences.shouldEnableLanguageServer());
        languageServerPortProperty.setValue(String.valueOf(remotePreferences.getLanguageServerPort()));
    }

    /// Stores the ports and (re)starts or stops every server, as a changed port takes effect only
    /// on a restart of its server.
    public void storeSettings() {
        getPortAsInt(remotePortProperty.getValue()).ifPresent(newPort -> {
            if (remotePreferences.isDifferentRemoteServerPort(newPort)) {
                remotePreferences.setRemoteServerPort(newPort);
            }
        });

        CLIMessageHandler messageHandler = new CLIMessageHandler(uiMessageHandler, preferences);
        // stop in all cases, because the port might have changed
        remoteListenerServerManager.stop();
        if (remoteServerProperty.getValue()) {
            remotePreferences.setEnableRemoteServer(true);
            remoteListenerServerManager.openAndStart(messageHandler, remotePreferences.getRemoteServerPort());
        } else {
            remotePreferences.setEnableRemoteServer(false);
            remoteListenerServerManager.stop();
        }

        getPortAsInt(httpPortProperty.getValue()).ifPresent(newPort -> {
            if (remotePreferences.isDifferentHttpServerPort(newPort)) {
                remotePreferences.setHttpServerPort(newPort);
            }
        });

        getPortAsInt(languageServerPortProperty.getValue()).ifPresent(newPort -> {
            if (remotePreferences.isDifferentLanguageServerPort(newPort)) {
                remotePreferences.setLanguageServerPort(newPort);
            }
        });

        // stop in all cases, because the port might have changed
        httpServerManager.stop();
        if (enableHttpServerProperty.getValue()) {
            remotePreferences.setEnableHttpServer(true);
            URI uri = remotePreferences.getHttpServerUri();

            httpServerManager.start(preferences, stateManager, uiMessageHandler, oAuthSessionRegistry, uri);
        } else {
            remotePreferences.setEnableHttpServer(false);
            httpServerManager.stop();
        }

        // stop in all cases, because the port might have changed (or other settings that can't be easily tracked https://github.com/JabRef/jabref/pull/13697#discussion_r2285997003)
        languageServerController.stop();
        if (enableLanguageServerProperty.getValue()) {
            remotePreferences.setEnableLanguageServer(true);
            languageServerController.start(messageHandler, remotePreferences.getLanguageServerPort());
        } else {
            remotePreferences.setEnableLanguageServer(false);
            languageServerController.stop();
        }
    }

    /// Adds the port checks of the servers that are switched on.
    public void addValidators(CompositeValidator validator) {
        if (remoteServerProperty.getValue()) {
            validator.addValidators(remotePortValidator);
        }
        if (enableHttpServerProperty.getValue()) {
            validator.addValidators(httpPortValidator);
        }
        if (enableLanguageServerProperty.getValue()) {
            validator.addValidators(languageServerPortValidator);
        }
    }

    public ValidationStatus remotePortValidationStatus() {
        return remotePortValidator.getValidationStatus();
    }

    public ValidationStatus httpPortValidationStatus() {
        return httpPortValidator.getValidationStatus();
    }

    public ValidationStatus languageServerPortValidationStatus() {
        return languageServerPortValidator.getValidationStatus();
    }

    public BooleanProperty remoteServerProperty() {
        return remoteServerProperty;
    }

    public StringProperty remotePortProperty() {
        return remotePortProperty;
    }

    public BooleanProperty enableHttpServerProperty() {
        return enableHttpServerProperty;
    }

    public StringProperty httpPortProperty() {
        return httpPortProperty;
    }

    public BooleanProperty directHttpImportProperty() {
        return remotePreferences.directHttpImportProperty();
    }

    public BooleanProperty enableLanguageServerProperty() {
        return enableLanguageServerProperty;
    }

    public StringProperty languageServerPortProperty() {
        return languageServerPortProperty;
    }

    private static Optional<Integer> getPortAsInt(String value) {
        try {
            return Optional.of(Integer.parseInt(value));
        } catch (NumberFormatException _) {
            return Optional.empty();
        }
    }
}
