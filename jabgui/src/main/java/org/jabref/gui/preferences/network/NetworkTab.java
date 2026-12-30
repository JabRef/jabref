package org.jabref.gui.preferences.network;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.Button;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preferences.forms.PasswordFieldEditor;
import org.jabref.gui.util.ValueTableCellFactory;
import org.jabref.http.server.manager.HttpServerManager;
import org.jabref.languageserver.controller.LanguageServerController;
import org.jabref.logic.UiMessageHandler;
import org.jabref.logic.citedrive.OAuthSessionRegistry;
import org.jabref.logic.help.HelpFile;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.remote.server.RemoteListenerServerManager;
import org.jabref.logic.util.TaskExecutor;

import com.tobiasdiez.easybind.EasyBind;

public class NetworkTab extends AbstractPreferenceTabView<NetworkTabViewModel> {

    public NetworkTab(GuiPreferences preferences,
                      DialogService dialogService,
                      TaskExecutor taskExecutor,
                      NativeDesktop nativeDesktop,
                      ReadOnlyBooleanProperty keyringAvailable,
                      HttpServerManager httpServerManager,
                      LanguageServerController languageServerController,
                      UiMessageHandler uiMessageHandler,
                      OAuthSessionRegistry oAuthSessionRegistry,
                      RemoteListenerServerManager remoteListenerServerManager,
                      StateManager stateManager) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.viewModel = new NetworkTabViewModel(
                dialogService,
                preferences,
                preferences.getInternalPreferences(),
                preferences.getSSLPreferences(),
                preferences.getFilePreferences(),
                keyringAvailable,
                new LocalServersViewModel(
                        preferences,
                        httpServerManager,
                        languageServerController,
                        uiMessageHandler,
                        oAuthSessionRegistry,
                        remoteListenerServerManager,
                        stateManager));
        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("Network");
    }

    private void buildView() {
        setContent(form()
                .checkbox(Localization.lang("Check for updates on startup"), viewModel.versionCheckProperty(),
                        versionCheck -> versionCheck.description(Localization.lang("If you encounter an issue or a bug, please check the latest version, whether the issue is still present.")))

                .section(Localization.lang("Single instance"), singleInstance -> singleInstance
                        .checkWithField(Localization.lang("Enforce single JabRef instance (and allow remote operations) using port"),
                                viewModel.localServers().remoteServerProperty(), viewModel.localServers().remotePortProperty(),
                                port -> port.validate(viewModel.localServers().remotePortValidationStatus())
                                            .help(HelpFile.REMOTE)))

                .section(Localization.lang("HTTP Server"), httpServer -> httpServer
                        .checkWithField(Localization.lang("Enable HTTP Server (e.g., for JabMap) on port"),
                                viewModel.localServers().enableHttpServerProperty(), viewModel.localServers().httpPortProperty(),
                                port -> port.validate(viewModel.localServers().httpPortValidationStatus()))
                        .checkbox(Localization.lang("Skip import dialog for entries received from browser extensions"), viewModel.localServers().directHttpImportProperty()))

                .section(Localization.lang("LSP Server"), lspServer -> lspServer
                        .checkWithField(Localization.lang("Enable LSP Server on port"),
                                viewModel.localServers().enableLanguageServerProperty(), viewModel.localServers().languageServerPortProperty(),
                                port -> port.validate(viewModel.localServers().languageServerPortValidationStatus())))

                .section(Localization.lang("Proxy configuration"), proxy -> proxy
                        .checkbox(Localization.lang("Use custom proxy configuration"), viewModel.proxyUseProperty(),
                                proxyUse -> proxyUse.dependents(server -> server
                                        .stringField(Localization.lang("Hostname"), viewModel.proxyHostnameProperty(),
                                                hostname -> hostname.validate(viewModel.proxyHostnameValidationStatus()))
                                        .stringField(Localization.lang("Port"), viewModel.proxyPortProperty(),
                                                port -> port.validate(viewModel.proxyPortValidationStatus()))
                                        .checkbox(Localization.lang("Proxy requires authentication"), viewModel.proxyUseAuthenticationProperty(),
                                                authentication -> authentication.dependents(credentials -> credentials
                                                        .stringField(Localization.lang("Username"), viewModel.proxyUsernameProperty(),
                                                                username -> username.validate(viewModel.proxyUsernameValidationStatus()))
                                                        .field(Localization.lang("Password"),
                                                                PasswordFieldEditor.create(viewModel.proxyPasswordProperty()).withRevealButton().withClearButton().field(),
                                                                password -> password.validate(viewModel.proxyPasswordValidationStatus()))
                                                        .checkbox(Localization.lang("Persist password between sessions"), viewModel.proxyPersistPasswordProperty(),
                                                                persist -> persist.disableWhen(viewModel.passwordPersistAvailable().not(),
                                                                        Localization.lang("Credential store not available.")))))))
                        .button(Localization.lang("Check connection"), viewModel::checkConnection))

                .section(Localization.lang("SSL configuration"), ssl -> ssl
                        .table(buildCertificateTable())
                        .buttonRow(buildAddCertificateButton()))

                .build());
    }

    private TableView<CustomCertificateViewModel> buildCertificateTable() {
        TableView<CustomCertificateViewModel> table = new TableView<>();
        table.setPrefHeight(200.0);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);

        table.getColumns().add(column(Localization.lang("Serial number"), data -> data.getValue().serialNumberProperty()));
        table.getColumns().add(column(Localization.lang("Issuer"), data -> data.getValue().issuerProperty()));
        table.getColumns().add(column(Localization.lang("Valid from"), data -> EasyBind.map(data.getValue().validFromProperty(), this::formatDate)));
        table.getColumns().add(column(Localization.lang("Valid to"), data -> EasyBind.map(data.getValue().validToProperty(), this::formatDate)));
        table.getColumns().add(column(Localization.lang("Signature algorithm"), data -> data.getValue().signatureAlgorithmProperty()));
        table.getColumns().add(column(Localization.lang("Version"), data -> EasyBind.map(data.getValue().versionProperty(), this::formatVersion)));

        TableColumn<CustomCertificateViewModel, String> actions = new TableColumn<>();
        actions.setMaxWidth(35.0);
        actions.setMinWidth(35.0);
        actions.setPrefWidth(35.0);
        actions.setResizable(false);
        actions.setReorderable(false);
        actions.setCellValueFactory(cellData -> new SimpleStringProperty(cellData.getValue().getThumbprint()));
        new ValueTableCellFactory<CustomCertificateViewModel, String>()
                .withGraphic(_ -> IconTheme.JabRefIcons.DELETE_ENTRY.getGraphicNode())
                .withTooltip(name -> Localization.lang("Remove formatter '%0'", name))
                .withOnMouseClickedEvent(thumbprint -> _ -> viewModel.customCertificateListProperty().removeIf(cert -> cert.getThumbprint().equals(thumbprint)))
                .install(actions);
        table.getColumns().add(actions);

        table.itemsProperty().set(viewModel.customCertificateListProperty());
        return table;
    }

    private Button buildAddCertificateButton() {
        Button addCertificate = new Button(Localization.lang("Browse for certificate..."));
        addCertificate.setGraphic(IconTheme.JabRefIcons.ADD_NOBOX.getGraphicNode());
        addCertificate.getStyleClass().add("add-certificate");
        addCertificate.setOnAction(_ -> viewModel.addCertificateFile(this.getContent().getScene().getWindow()));
        return addCertificate;
    }

    private TableColumn<CustomCertificateViewModel, String> column(
            String title,
            javafx.util.Callback<TableColumn.CellDataFeatures<CustomCertificateViewModel, String>, javafx.beans.value.ObservableValue<String>> valueFactory) {
        TableColumn<CustomCertificateViewModel, String> column = new TableColumn<>(title);
        column.setCellValueFactory(valueFactory);
        return column;
    }

    private String formatDate(LocalDate localDate) {
        return localDate.format(DateTimeFormatter.ofPattern("dd-MMM-yyyy"));
    }

    private String formatVersion(String version) {
        return "V%s".formatted(version);
    }
}
