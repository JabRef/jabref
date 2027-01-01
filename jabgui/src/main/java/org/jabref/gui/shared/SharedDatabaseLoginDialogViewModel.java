package org.jabref.gui.shared;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.prefs.BackingStoreException;
import java.util.stream.Stream;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

import org.jabref.gui.AbstractViewModel;
import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.exporter.SaveDatabaseAction;
import org.jabref.gui.help.HelpAction;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.help.HelpFile;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.shared.DBMSConnectionProperties;
import org.jabref.logic.shared.DBMSConnectionPropertiesBuilder;
import org.jabref.logic.shared.DBMSConnectionUrl;
import org.jabref.logic.shared.DBMSType;
import org.jabref.logic.shared.DatabaseNotSupportedException;
import org.jabref.logic.shared.prefs.SharedDatabasePreferences;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.util.FileUpdateMonitor;

import com.tobiasdiez.easybind.EasyBind;
import de.saxsys.mvvmfx.utils.validation.CompositeValidator;
import de.saxsys.mvvmfx.utils.validation.FunctionBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ValidationMessage;
import de.saxsys.mvvmfx.utils.validation.ValidationStatus;
import de.saxsys.mvvmfx.utils.validation.Validator;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SharedDatabaseLoginDialogViewModel extends AbstractViewModel {

    private static final Logger LOGGER = LoggerFactory.getLogger(SharedDatabaseLoginDialogViewModel.class);

    private final StringProperty database = new SimpleStringProperty("");
    private final StringProperty host = new SimpleStringProperty("");
    private final StringProperty port = new SimpleStringProperty(Integer.toString(DBMSType.POSTGRESQL.getDefaultPort()));
    private final StringProperty user = new SimpleStringProperty("");
    private final StringProperty password = new SimpleStringProperty("");
    private final StringProperty folder = new SimpleStringProperty("");
    private final BooleanProperty autosave = new SimpleBooleanProperty();
    private final BooleanProperty rememberPassword = new SimpleBooleanProperty();
    private final boolean keyringAvailable;
    private final BooleanProperty useSSL = new SimpleBooleanProperty();
    private final BooleanProperty expertMode = new SimpleBooleanProperty();
    private final StringProperty jdbcUrl = new SimpleStringProperty("");
    /// While the stored password is read, connecting would authenticate without it
    private final BooleanProperty passwordLoading = new SimpleBooleanProperty();
    private final StringProperty connectionUrl = new SimpleStringProperty("");
    private final ObservableList<SavedConnection> savedConnections = FXCollections.observableArrayList();
    private final ObjectProperty<@Nullable SavedConnection> selectedSavedConnection = new SimpleObjectProperty<>();
    private final BooleanBinding hasSavedConnections = Bindings.isNotEmpty(savedConnections);

    private final LibraryTabContainer tabContainer;
    private final DialogService dialogService;
    private final GuiPreferences preferences;
    private final NativeDesktop nativeDesktop;
    private final AiService aiService;
    /// The connection used last; the other stored connections are reached through it
    private final SharedDatabasePreferences sharedDatabasePreferences;
    /// Numbers the reads of a stored password: a read only fills in the password while it is the current one. Applying
    /// another connection, editing the connection, typing a password, or clearing the form start a new number.
    private long passwordRead;
    /// Set while a saved connection fills the form, which is not an edit by the user
    private boolean applyingSavedConnection;
    private final StateManager stateManager;
    private final BibEntryTypesManager entryTypesManager;
    private final FileUpdateMonitor fileUpdateMonitor;
    private final ClipBoardManager clipBoardManager;
    private final TaskExecutor taskExecutor;
    private final JournalAbbreviationRepository journalAbbreviationRepository;
    private final GitHandlerRegistry gitHandlerRegistry;

    private final Validator databaseValidator;
    private final Validator hostValidator;
    private final Validator portValidator;
    private final Validator userValidator;
    private final Validator folderValidator;
    private final Validator connectionUrlValidator;
    private final Validator jdbcUrlValidator;
    private final CompositeValidator formValidator;

    public SharedDatabaseLoginDialogViewModel(LibraryTabContainer tabContainer,
                                              DialogService dialogService,
                                              GuiPreferences preferences,
                                              SharedDatabasePreferences sharedDatabasePreferences,
                                              BooleanSupplier keyringAvailability,
                                              AiService aiService,
                                              StateManager stateManager,
                                              BibEntryTypesManager entryTypesManager,
                                              FileUpdateMonitor fileUpdateMonitor,
                                              ClipBoardManager clipBoardManager,
                                              TaskExecutor taskExecutor,
                                              JournalAbbreviationRepository journalAbbreviationRepository,
                                              GitHandlerRegistry gitHandlerRegistry,
                                              NativeDesktop nativeDesktop) {
        this.tabContainer = tabContainer;
        this.dialogService = dialogService;
        this.preferences = preferences;
        this.nativeDesktop = nativeDesktop;
        this.sharedDatabasePreferences = sharedDatabasePreferences;
        this.keyringAvailable = keyringAvailability.getAsBoolean();
        this.aiService = aiService;
        this.stateManager = stateManager;
        this.entryTypesManager = entryTypesManager;
        this.fileUpdateMonitor = fileUpdateMonitor;
        this.clipBoardManager = clipBoardManager;
        this.taskExecutor = taskExecutor;
        this.journalAbbreviationRepository = journalAbbreviationRepository;
        this.gitHandlerRegistry = gitHandlerRegistry;

        // In expert mode the JDBC URL replaces host, port, and database; re-run their validators on toggling
        EasyBind.subscribe(expertMode, _ -> {
            for (StringProperty property : List.of(host, port, database, jdbcUrl)) {
                String current = property.getValue();
                property.setValue(null);
                property.setValue(current);
            }
        });
        EasyBind.subscribe(autosave, _ -> {
            String current = folder.getValue();
            folder.setValue(null);
            folder.setValue(current);
        });

        Predicate<String> notEmpty = input -> (input != null) && !input.isBlank();
        Predicate<String> folderRule = input -> {
            if (!autosave.get()) {
                return true;
            } else if (input != null) {
                try {
                    Path p = Path.of(input.trim());
                    p = p.getParent();
                    return (p != null) && Files.isDirectory(p);
                } catch (InvalidPathException _) {
                    return false;
                }
            }
            return false;
        };

        Predicate<String> notEmptyUnlessExpert = input -> expertMode.get() || notEmpty.test(input);
        Predicate<String> portNumber = input -> expertMode.get() || (notEmpty.test(input) && input.chars().allMatch(Character::isDigit));
        databaseValidator = new FunctionBasedValidator<>(database, notEmptyUnlessExpert, ValidationMessage.error(Localization.lang("Required field \"%0\" is empty.", Localization.lang("Library"))));
        hostValidator = new FunctionBasedValidator<>(host, notEmptyUnlessExpert, ValidationMessage.error(Localization.lang("Required field \"%0\" is empty.", Localization.lang("Host"))));
        portValidator = new FunctionBasedValidator<>(port, portNumber, ValidationMessage.error(Localization.lang("Port must be a number.")));
        userValidator = new FunctionBasedValidator<>(user, notEmpty, ValidationMessage.error(Localization.lang("Required field \"%0\" is empty.", Localization.lang("User"))));
        folderValidator = new FunctionBasedValidator<>(folder, folderRule, ValidationMessage.error(Localization.lang("Please enter a valid file path.")));
        connectionUrlValidator = new FunctionBasedValidator<>(connectionUrl, input -> !notEmpty.test(input) || DBMSConnectionUrl.parse(input).isPresent(), ValidationMessage.error(Localization.lang("Not a PostgreSQL connection URL.")));
        jdbcUrlValidator = new FunctionBasedValidator<>(jdbcUrl, this::isValidJdbcUrl, ValidationMessage.error(Localization.lang("Not a PostgreSQL connection URL.")));

        formValidator = new CompositeValidator();
        formValidator.addValidators(databaseValidator, hostValidator, portValidator, userValidator, folderValidator, connectionUrlValidator, jdbcUrlValidator);

        // The stored password belongs to the connection as stored: once it is edited, or a password is typed, it no longer applies
        for (StringProperty connectionField : List.of(host, port, database, user, jdbcUrl, password)) {
            connectionField.addListener((_, _, _) -> {
                if (!applyingSavedConnection) {
                    cancelPasswordRead();
                }
            });
        }

        reloadSavedConnections();
        applyPreferences(sharedDatabasePreferences);

        EasyBind.subscribe(selectedSavedConnection, selected -> Optional.ofNullable(selected).ifPresent(this::applySavedConnection));

        EasyBind.subscribe(connectionUrl, text -> DBMSConnectionUrl.parse(text).ifPresent(this::applyConnectionUrl));
    }

    /// Prefills the connection URL field from the clipboard, so a copied URL only has to be confirmed.
    public void applyClipboardConnectionUrl() {
        String contents = ClipBoardManager.getContents();
        DBMSConnectionUrl.parse(contents).ifPresent(_ -> connectionUrl.set(contents));
    }

    private void applyConnectionUrl(DBMSConnectionUrl url) {
        host.set(url.host());
        port.set(Integer.toString(url.port()));
        database.set(url.database());
        url.user().ifPresent(user::set);
        url.password().ifPresent(password::set);
        useSSL.set(url.useSSL());
        // Parameters without a dedicated field (e.g. sslmode=verify-full) survive only in the custom JDBC URL
        expertMode.set(!url.query().isEmpty());
        jdbcUrl.set(url.toJdbcUrl());
        if (url.password().isPresent()) {
            connectionUrl.set("");
        }
    }

    private boolean isValidJdbcUrl(String input) {
        return !expertMode.get() || ((input != null)
                && input.regionMatches(true, 0, "jdbc:postgresql://", 0, "jdbc:postgresql://".length())
                && DBMSConnectionUrl.parse(input).isPresent());
    }

    /// Connects in the background after `onConnected` closes the dialog and reveals a loading tab.
    public void openDatabase(Runnable onConnected) {
        DBMSConnectionProperties connectionProperties = new DBMSConnectionPropertiesBuilder()
                .setType(DBMSType.POSTGRESQL)
                .setHost(host.getValue())
                .setPort(expertMode.get() ? DBMSType.POSTGRESQL.getDefaultPort() : Integer.parseInt(port.getValue()))
                .setDatabase(database.getValue())
                .setUser(user.getValue())
                .setPassword(password.getValue())
                .setUseSSL(useSSL.getValue())
                // Authorize client to retrieve RSA server public key when serverRsaPublicKeyFile is not set (for sha256_password and caching_sha2_password authentication password)
                .setAllowPublicKeyRetrieval(true)
                .setExpertMode(expertMode.getValue())
                .setJdbcUrl(jdbcUrl.getValue())
                .createDBMSConnectionProperties();

        openSharedDatabase(connectionProperties, rememberPassword.get(), autosave.get(), folder.getValue(), onConnected, Optional.empty());
    }

    private void openSharedDatabase(DBMSConnectionProperties connectionProperties, boolean shouldRememberPassword, boolean shouldAutosave, String autosavePath, Runnable onConnected, Optional<String> sharedDatabaseId) {
        SharedDatabaseUIManager manager = new SharedDatabaseUIManager(
                tabContainer,
                dialogService,
                preferences,
                aiService,
                stateManager,
                entryTypesManager,
                fileUpdateMonitor,
                clipBoardManager,
                taskExecutor,
                gitHandlerRegistry,
                nativeDesktop);
        SharedDatabaseUIManager.findOpenTab(tabContainer, connectionProperties).ifPresentOrElse(alreadyOpen -> {
            dialogService.showWarningDialogAndWait(Localization.lang("Shared database connection"),
                    Localization.lang("You are already connected to a database using entered connection details."));
            tabContainer.showLibraryTab(alreadyOpen);
            onConnected.run();
        }, () -> connect(manager, connectionProperties, shouldRememberPassword, shouldAutosave, autosavePath, onConnected, sharedDatabaseId));
    }

    private void connect(SharedDatabaseUIManager manager, DBMSConnectionProperties connectionProperties, boolean shouldRememberPassword, boolean shouldAutosave, String autosavePath, Runnable onConnected, Optional<String> sharedDatabaseId) {
        if (shouldAutosave) {
            Path localFilePath = Path.of(autosavePath);

            if (Files.exists(localFilePath) && !Files.isDirectory(localFilePath)) {
                boolean overwriteFilePressed = dialogService.showConfirmationDialogAndWait(Localization.lang("Existing file"),
                        Localization.lang("'%0' exists. Overwrite file?", localFilePath.getFileName().toString()),
                        Localization.lang("Overwrite file"),
                        Localization.lang("Cancel"));
                if (!overwriteFilePressed) {
                    return;
                }
            }
        }

        onConnected.run();

        BibDatabaseContext placeholderContext = manager.createPlaceholderContext();
        sharedDatabaseId.ifPresent(placeholderContext.getDatabase()::setSharedDatabaseID);

        LibraryTab libraryTab = LibraryTab.createLibraryTab(
                () -> manager.connect(connectionProperties),
                placeholderContext,
                connectionProperties.getDatabase(),
                dialogService,
                aiService,
                preferences,
                stateManager,
                tabContainer,
                fileUpdateMonitor,
                entryTypesManager,
                clipBoardManager,
                taskExecutor,
                gitHandlerRegistry,
                (tab, context) -> {
                    sharedDatabaseId.ifPresent(context.getDatabase()::setSharedDatabaseID);
                    handleSharedDatabaseConnectionSuccess(tab, context, connectionProperties, shouldRememberPassword, shouldAutosave, autosavePath);
                },
                exception -> showConnectionFailure(exception, connectionProperties, shouldRememberPassword, shouldAutosave, autosavePath, onConnected, sharedDatabaseId));
        Optional<LibraryTab> alreadyReserved = SharedDatabaseUIManager.reserveTab(tabContainer, connectionProperties, libraryTab);
        if (alreadyReserved.isPresent()) {
            dialogService.showWarningDialogAndWait(Localization.lang("Shared database connection"),
                    Localization.lang("You are already connected to a database using entered connection details."));
            tabContainer.showLibraryTab(alreadyReserved.get());
            return;
        }
        tabContainer.addTab(libraryTab, true);
        libraryTab.startDataLoadingTask();
    }

    private void handleSharedDatabaseConnectionSuccess(LibraryTab libraryTab,
                                                       BibDatabaseContext bibDatabaseContext,
                                                       DBMSConnectionProperties connectionProperties,
                                                       boolean shouldRememberPassword,
                                                       boolean shouldAutosave,
                                                       String autosavePath) {
        dialogService.notify(Localization.lang("Connection to %0 server established.", connectionProperties.getType().toString()));
        setPreferences(sharedDatabasePreferences, connectionProperties, shouldRememberPassword, shouldAutosave, autosavePath);
        // Store the connection right away, so it is remembered even if JabRef never reaches a clean quit.
        // A database already stored keeps its identifier, otherwise the list would grow an
        // indistinguishable second entry on every reconnect. Quit and "Save as" reuse it too.
        String sharedDatabaseId = bibDatabaseContext.getDatabase().getSharedDatabaseID()
                                                    .or(() -> sharedDatabasePreferences.findSavedId(connectionProperties))
                                                    .orElseGet(() -> bibDatabaseContext.getDatabase().generateSharedDatabaseID());
        bibDatabaseContext.getDatabase().setSharedDatabaseID(sharedDatabaseId);
        setPreferences(sharedDatabasePreferences.forConnection(sharedDatabaseId), connectionProperties, shouldRememberPassword, shouldAutosave, autosavePath);
        if (!autosavePath.isEmpty() && shouldAutosave) {
            try {
                new SaveDatabaseAction(
                        libraryTab,
                        dialogService,
                        preferences,
                        entryTypesManager,
                        stateManager,
                        journalAbbreviationRepository
                ).saveAs(Path.of(autosavePath));
            } catch (Throwable e) {
                LOGGER.error("Error while saving the database", e);
            }
        }
    }

    private void showConnectionFailure(Exception exception, DBMSConnectionProperties connectionProperties, boolean shouldRememberPassword, boolean shouldAutosave, String autosavePath, Runnable onConnected, Optional<String> sharedDatabaseId) {
        if (exception instanceof DatabaseNotSupportedException) {
            ButtonType openHelp = new ButtonType(Localization.lang("Open help"), ButtonData.OTHER);

            Optional<ButtonType> result = dialogService.showCustomButtonDialogAndWait(AlertType.INFORMATION,
                    Localization.lang("Migration help information"),
                    Localization.lang("Entered database has obsolete structure and is no longer supported.")
                            + "\n" +
                            Localization.lang("Click help to learn about the migration of pre-3.6 databases.")
                            + "\n" +
                            Localization.lang("However, a new database was created alongside the pre-3.6 one."),
                    ButtonType.OK, openHelp);

            result.filter(btn -> btn.equals(openHelp)).ifPresent(_ -> new HelpAction(HelpFile.SQL_DATABASE_MIGRATION, dialogService, nativeDesktop).execute());
            result.filter(ButtonType.OK::equals).ifPresent(_ -> openSharedDatabase(connectionProperties, shouldRememberPassword, shouldAutosave, autosavePath, onConnected, sharedDatabaseId));
            return;
        }
        // [impl->req~shared-database.reconnect-retry~1]
        // The failed loading tab has already closed itself; an error tab with a retry takes its place instead of a dialog.
        // A retry of a remembered database keeps its id; a new connection has none yet.
        LOGGER.error("Could not connect to shared database {}", connectionProperties.getDatabase(), exception);
        SharedDatabaseErrorTab errorTab = new SharedDatabaseErrorTab(sharedDatabaseId.orElse(null), connectionProperties);
        // The tab goes only once the attempt really starts: `openSharedDatabase` can still bail out before that
        errorTab.setRetryAction(tab -> openSharedDatabase(connectionProperties, shouldRememberPassword, shouldAutosave, autosavePath, tab::close, tab.getSharedDatabaseId()));
        errorTab.showError(exception);
        tabContainer.showSharedDatabaseErrorTab(errorTab);
    }

    private void setPreferences(SharedDatabasePreferences prefs, DBMSConnectionProperties connectionProperties, boolean shouldRememberPassword, boolean shouldAutosave, String autosavePath) {
        prefs.setType(DBMSType.POSTGRESQL.toString());
        prefs.setHost(connectionProperties.getHost());
        prefs.setPort(Integer.toString(connectionProperties.getPort()));
        prefs.setName(connectionProperties.getDatabase());
        prefs.setUser(connectionProperties.getUser());
        prefs.setUseSSL(connectionProperties.isUseSSL());
        prefs.setExpertMode(connectionProperties.isUseExpertMode());
        prefs.setJdbcUrl(connectionProperties.getJdbcUrl());

        if (shouldRememberPassword) {
            prefs.setPassword(connectionProperties.getPassword());
        } else {
            prefs.clearPassword();
        }

        prefs.setRememberPassword(shouldRememberPassword);

        prefs.setFolder(autosavePath);
        prefs.setAutosave(shouldAutosave);
    }

    /// Fetches possibly saved data and configures the control elements respectively.
    /// Sets every field, also those the connection has no value for: otherwise switching between saved connections
    /// would keep values of the connection shown before
    private void applyPreferences(SharedDatabasePreferences prefs) {
        applyingSavedConnection = true;
        try {
            host.set(prefs.getHost().orElse(""));
            port.set(prefs.getPort().orElse(Integer.toString(DBMSType.POSTGRESQL.getDefaultPort())));
            database.set(prefs.getName().orElse(""));
            user.set(prefs.getUser().orElse(""));
            useSSL.setValue(prefs.isUseSSL());
            expertMode.set(prefs.isUseExpertMode());
            jdbcUrl.set(prefs.getJdbcUrl().orElse(""));
            rememberPassword.set(prefs.getRememberPassword() && keyringAvailable);
            // Switching to another saved connection must not leave the previous connection's password behind
            password.set("");
            folder.set(prefs.getFolder().orElse(""));
            autosave.set(prefs.getAutosave());
        } finally {
            applyingSavedConnection = false;
        }

        cancelPasswordRead();
        if (rememberPassword.get()) {
            passwordLoading.set(true);
            loadPassword(prefs, passwordRead);
        }
    }

    private void cancelPasswordRead() {
        passwordRead++;
        passwordLoading.set(false);
    }

    /// Some keyrings block or ask the user for permission, so the password is read off the FX thread
    private void loadPassword(SharedDatabasePreferences prefs, long read) {
        BackgroundTask.wrap(prefs::getPassword)
                      .onSuccess(storedPassword -> {
                          // A slow keyring must not fill in the password once the form shows something else
                          if (read == passwordRead) {
                              applyingSavedConnection = true;
                              storedPassword.ifPresent(password::set);
                              applyingSavedConnection = false;
                              passwordLoading.set(false);
                          }
                      })
                      .onFailure(e -> {
                          LOGGER.warn("Could not read the stored shared database password", e);
                          if (read == passwordRead) {
                              passwordLoading.set(false);
                          }
                      })
                      .executeWith(taskExecutor);
    }

    public BooleanProperty passwordLoadingProperty() {
        return passwordLoading;
    }

    // [impl->req~shared-database.saved-connections-offered~1]
    public ObservableList<SavedConnection> getSavedConnections() {
        return FXCollections.unmodifiableObservableList(savedConnections);
    }

    public ObjectProperty<@Nullable SavedConnection> selectedSavedConnectionProperty() {
        return selectedSavedConnection;
    }

    public BooleanBinding hasSavedConnectionsProperty() {
        return hasSavedConnections;
    }

    private void applySavedConnection(SavedConnection savedConnection) {
        // A half-typed URL would keep failing validation and disable "Connect" although the fields are complete
        connectionUrl.set("");
        applyPreferences(sharedDatabasePreferences.forConnection(savedConnection.id()));
    }

    /// Removes the selected connection; does nothing while none is selected
    public void removeSavedConnection() {
        Optional.ofNullable(selectedSavedConnection.get()).ifPresent(this::removeConnection);
    }

    // [impl->req~shared-database.saved-connections-deletable~1]
    private void removeConnection(SavedConnection savedConnection) {
        SharedDatabasePreferences savedPreferences = sharedDatabasePreferences.forConnection(savedConnection.id());
        // Duplicates stored before connections were reused are listed as this one entry, so they go along with it
        List<String> removedIds = savedPreferences.listIdsOfSameDatabase();
        if (isOpen(removedIds)) {
            // Quitting would store the open library's connection again, so the removal would not last
            dialogService.showWarningDialogAndWait(Localization.lang("Saved connections"),
                    Localization.lang("Close the library of this connection before removing it."));
            return;
        }
        // Decided before removing: the settings of a removed node can no longer be read
        boolean removesLastUsedConnection = sharedDatabasePreferences.addressesSameDatabaseAs(savedPreferences);
        boolean passwordCleared = true;
        for (String removedId : removedIds) {
            try {
                passwordCleared &= sharedDatabasePreferences.forConnection(removedId).remove();
            } catch (BackingStoreException e) {
                LOGGER.warn("Could not remove the stored shared database connection {}", removedId, e);
                // The connection stays in the list: hiding an entry that is still stored would offer it again on the next start
                dialogService.showErrorDialogAndWait(Localization.lang("Could not remove the saved connection."), e);
                // Duplicates removed before the failure are gone: the list shows what is still stored
                reloadSavedConnections();
                return;
            }
            // Without this, JabRef would try to reconnect to the removed database on the next start
            preferences.getLastFilesOpenedPreferences().getLastSharedDatabasesOpened().remove(removedId);
        }
        if (keyringAvailable && !passwordCleared) {
            dialogService.notify(Localization.lang("The password of the removed connection is still stored in the credential store."));
        }
        // The default node holds the connection used last, password included, and prefills the dialog
        if (removesLastUsedConnection) {
            try {
                sharedDatabasePreferences.clear();
            } catch (BackingStoreException e) {
                LOGGER.warn("Could not clear the last used shared database connection", e);
            }
        }
        selectedSavedConnection.set(null);
        savedConnections.remove(savedConnection);
        // Otherwise "Connect" would store the removed connection again right away
        clearConnectionFields();
    }

    /// A connection whose reconnect failed is open as well: quitting keeps its error tab's connection for the next
    /// start, and retrying it would store the connection again
    private boolean isOpen(List<String> sharedDatabaseIds) {
        return Stream.concat(
                             tabContainer.getLibraryTabs().stream()
                                         .flatMap(tab -> tab.getBibDatabaseContext().getDatabase().getSharedDatabaseID().stream()),
                             tabContainer.getUnconnectedSharedDatabaseIds().stream())
                     .anyMatch(sharedDatabaseIds::contains);
    }

    private void clearConnectionFields() {
        cancelPasswordRead();
        connectionUrl.set("");
        host.set("");
        port.set(Integer.toString(DBMSType.POSTGRESQL.getDefaultPort()));
        database.set("");
        user.set("");
        password.set("");
        jdbcUrl.set("");
        expertMode.set(false);
        useSSL.set(false);
        rememberPassword.set(false);
        autosave.set(false);
        folder.set("");
    }

    private void reloadSavedConnections() {
        selectedSavedConnection.set(null);
        savedConnections.setAll(sharedDatabasePreferences.listSavedIds().stream().map(this::toSavedConnection).toList());
    }

    private SavedConnection toSavedConnection(String sharedDatabaseId) {
        return new SavedConnection(sharedDatabaseId, sharedDatabasePreferences.forConnection(sharedDatabaseId).getDisplayLabel());
    }

    /// A stored connection as shown in the "Saved connections" list
    @NullMarked
    public record SavedConnection(String id, String label) {
    }

    public void showSaveDbToFileDialog(Window owner) {
        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.BIBTEX_DB)
                .withDefaultExtension(StandardFileType.BIBTEX_DB)
                .withInitialDirectory(preferences.getFilePreferences().getWorkingDirectory())
                .build();
        Optional<Path> exportPath = dialogService.showFileSaveDialog(fileDialogConfiguration, owner);
        exportPath.ifPresent(path -> folder.setValue(path.toString()));
    }

    public StringProperty databaseproperty() {
        return database;
    }

    public StringProperty hostProperty() {
        return host;
    }

    public StringProperty portProperty() {
        return port;
    }

    public StringProperty userProperty() {
        return user;
    }

    public StringProperty passwordProperty() {
        return password;
    }

    public BooleanProperty autosaveProperty() {
        return autosave;
    }

    public BooleanProperty rememberPasswordProperty() {
        return rememberPassword;
    }

    public boolean isKeyringAvailable() {
        return keyringAvailable;
    }

    public StringProperty folderProperty() {
        return folder;
    }

    public BooleanProperty useSSLProperty() {
        return useSSL;
    }

    public ValidationStatus dbValidation() {
        return databaseValidator.getValidationStatus();
    }

    public ValidationStatus hostValidation() {
        return hostValidator.getValidationStatus();
    }

    public ValidationStatus portValidation() {
        return portValidator.getValidationStatus();
    }

    public ValidationStatus userValidation() {
        return userValidator.getValidationStatus();
    }

    public ValidationStatus folderValidation() {
        return folderValidator.getValidationStatus();
    }

    public ValidationStatus formValidation() {
        return formValidator.getValidationStatus();
    }

    public BooleanProperty expertModeProperty() {
        return expertMode;
    }

    public StringProperty jdbcUrlProperty() {
        return jdbcUrl;
    }

    public StringProperty connectionUrlProperty() {
        return connectionUrl;
    }

    public ValidationStatus connectionUrlValidation() {
        return connectionUrlValidator.getValidationStatus();
    }
}
