package org.jabref.gui.preferences.external;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.StringProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import org.jabref.gui.actions.ActionFactory;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.help.HelpAction;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.push.GuiPushToApplication;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.gui.util.ControlHelper;
import org.jabref.gui.util.ViewModelListCellFactory;
import org.jabref.logic.help.HelpFile;
import org.jabref.logic.l10n.Localization;

import org.controlsfx.control.SearchableComboBox;

public class ExternalTab extends AbstractPreferenceTabView<ExternalTabViewModel> {

    // Kept as fields so validation can be attached after the grids are assembled.
    private TextField citeCommand;
    private TextField customTerminalCommand;
    private TextField customFileBrowserCommand;

    public ExternalTab() {
        this.viewModel = new ExternalTabViewModel(
                dialogService,
                preferences.getExternalApplicationsPreferences(),
                preferences.getPushToApplicationPreferences(),
                preferences.getFilePreferences());
        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("External programs");
    }

    private void buildView() {
        setContent(form()

                .section(Localization.lang("Sending of emails"), emails -> emails
                        .stringField(Localization.lang("Subject for sending an email with references"), viewModel.eMailReferenceSubjectProperty())
                        .stringField(Localization.lang("Email address for sending to Kindle"), viewModel.kindleEmailProperty())
                        .checkbox(Localization.lang("Automatically open folders of attached files"), viewModel.autoOpenAttachedFoldersProperty()))

                .section(Localization.lang("Push applications"), push -> push
                        .custom(buildPushGrid(), grid -> grid
                                .validate(viewModel.citeCommandValidationStatus(), citeCommand)))

                .section(Localization.lang("Custom applications"), applications -> applications
                        .custom(buildCustomApplicationsGrid(), grid -> grid
                                .validate(viewModel.terminalCommandValidationStatus(), customTerminalCommand)
                                .validate(viewModel.fileBrowserCommandValidationStatus(), customFileBrowserCommand)))

                .build());
    }

    private Node buildPushGrid() {
        SearchableComboBox<GuiPushToApplication> pushToApplicationCombo = new SearchableComboBox<>();
        new ViewModelListCellFactory<GuiPushToApplication>()
                .withText(GuiPushToApplication::getDisplayName)
                .withIcon(GuiPushToApplication::getApplicationIcon)
                .install(pushToApplicationCombo);
        pushToApplicationCombo.setPrefWidth(200.0);
        pushToApplicationCombo.itemsProperty().bind(viewModel.pushToApplicationsListProperty());
        pushToApplicationCombo.valueProperty().bindBidirectional(viewModel.selectedPushToApplication());

        Button applicationSettings = ControlHelper.narrowIconButton(IconTheme.JabRefIcons.PREFERENCES, Localization.lang("Application settings"), viewModel::pushToApplicationSettings);

        citeCommand = new TextField();
        citeCommand.setPrefWidth(300.0);
        citeCommand.textProperty().bindBidirectional(viewModel.citeCommandProperty());

        Button citeHelp = new Button();
        citeHelp.getStyleClass().addAll(StyleClasses.NARROW_ICON_BUTTON);
        citeHelp.setPrefSize(20.0, 20.0);
        new ActionFactory().configureIconButton(
                StandardActions.HELP_PUSH_TO_APPLICATION,
                new HelpAction(HelpFile.PUSH_TO_APPLICATION, dialogService, nativeDesktop),
                citeHelp);
        Button resetCite = ControlHelper.narrowIconButton(IconTheme.JabRefIcons.REFRESH, Localization.lang("Reset to default"), viewModel::resetCiteCommandToDefault);

        GridPane grid = new GridPane();
        grid.setHgap(4.0);
        grid.setVgap(4.0);
        grid.setAlignment(Pos.CENTER_LEFT);
        grid.add(new Label(Localization.lang("Application to push entries to")), 0, 0);
        grid.add(pushToApplicationCombo, 1, 0);
        grid.add(applicationSettings, 2, 0);
        grid.add(new Label(Localization.lang("Cite command")), 0, 1);
        grid.add(citeCommand, 1, 1);
        grid.add(citeHelp, 2, 1);
        grid.add(resetCite, 3, 1);
        return grid;
    }

    private Node buildCustomApplicationsGrid() {
        CheckBox useCustomTerminal = new CheckBox(Localization.lang("Use custom terminal emulator"));
        useCustomTerminal.selectedProperty().bindBidirectional(viewModel.useCustomTerminalProperty());
        customTerminalCommand = commandField(viewModel.customTerminalCommandProperty(), useCustomTerminal);
        Button terminalBrowse = browseButton(useCustomTerminal, () -> viewModel.customTerminalBrowse(this.getContent().getScene().getWindow()));
        Button terminalArguments = argumentsButton(viewModel.customTerminalCommandProperty(), useCustomTerminal, Localization.lang("Terminal arguments"));

        CheckBox useCustomFileBrowser = new CheckBox(Localization.lang("Use custom file browser"));
        useCustomFileBrowser.selectedProperty().bindBidirectional(viewModel.useCustomFileBrowserProperty());
        customFileBrowserCommand = commandField(viewModel.customFileBrowserCommandProperty(), useCustomFileBrowser);
        Button fileBrowserBrowse = browseButton(useCustomFileBrowser, () -> viewModel.customFileBrowserBrowse(this.getContent().getScene().getWindow()));
        Button fileBrowserArguments = argumentsButton(viewModel.customFileBrowserCommandProperty(), useCustomFileBrowser, Localization.lang("File browser arguments"));

        GridPane grid = new GridPane();
        grid.setHgap(4.0);
        grid.setVgap(4.0);
        grid.setAlignment(Pos.CENTER_LEFT);
        ColumnConstraints checkColumn = new ColumnConstraints();
        checkColumn.setMinWidth(50.0);
        checkColumn.setPrefWidth(200.0);
        ColumnConstraints commandColumn = new ColumnConstraints();
        commandColumn.setHgrow(Priority.ALWAYS);
        commandColumn.setMinWidth(100.0);
        grid.getColumnConstraints().addAll(checkColumn, commandColumn, new ColumnConstraints(), new ColumnConstraints());
        grid.add(useCustomTerminal, 0, 0);
        grid.add(customTerminalCommand, 1, 0);
        grid.add(terminalBrowse, 2, 0);
        grid.add(terminalArguments, 3, 0);
        grid.add(useCustomFileBrowser, 0, 1);
        grid.add(customFileBrowserCommand, 1, 1);
        grid.add(fileBrowserBrowse, 2, 1);
        grid.add(fileBrowserArguments, 3, 1);
        return grid;
    }

    static TextField commandField(StringProperty value, CheckBox enabler) {
        TextField field = new TextField(ExternalTabViewModel.getExecutable(value.get()));
        BooleanProperty updatingField = new SimpleBooleanProperty();
        value.addListener((_, _, command) -> {
            String executable = ExternalTabViewModel.getExecutable(command);
            updatingField.set(true);
            try {
                if (!executable.equals(field.getText())) {
                    field.setText(executable);
                }
                configurePathEditing(field, executable);
            } finally {
                updatingField.set(false);
            }
        });
        field.textProperty().addListener((_, _, executable) -> {
            if (!updatingField.get()) {
                value.set(ExternalTabViewModel.replaceExecutable(value.get(), executable));
            }
        });
        configurePathEditing(field, ExternalTabViewModel.getExecutable(value.get()));
        field.setAccessibleText(enabler.getText());
        field.disableProperty().bind(enabler.selectedProperty().not());
        return field;
    }

    private static void configurePathEditing(TextField field, String executable) {
        boolean containsTab = executable.contains("\t");
        field.setEditable(!containsTab);
        field.setTooltip(new Tooltip(containsTab
                                     ? Localization.lang("This path contains tab characters. Use Browse to change it.")
                                     : Localization.lang("Application")));
    }

    private Button argumentsButton(StringProperty command, CheckBox enabler, String label) {
        Button button = new Button(Localization.lang("Arguments"));
        button.setAccessibleText(label);
        button.disableProperty().bind(enabler.selectedProperty().not());
        button.setOnAction(_ -> {
            TextArea arguments = new TextArea(ExternalTabViewModel.getArguments(command.get()));
            arguments.setPrefRowCount(5);
            Label instructions = new Label(Localization.lang("Enter one argument per line. Use %DIR% for the library directory."));
            instructions.setWrapText(true);
            DialogPane pane = new DialogPane();
            pane.setContent(new VBox(10, instructions, arguments));
            ButtonType clear = new ButtonType(Localization.lang("Clear"), ButtonBar.ButtonData.OTHER);
            dialogService.showCustomDialogAndWait(label, pane, ButtonType.OK, clear, ButtonType.CANCEL)
                         .ifPresent(result -> {
                             if (result == ButtonType.OK) {
                                 command.set(ExternalTabViewModel.replaceArguments(command.get(), arguments.getText()));
                             } else if (result == clear) {
                                 command.set(ExternalTabViewModel.getExecutable(command.get()));
                             }
                         });
        });
        return button;
    }

    private Button browseButton(CheckBox enabler, Runnable action) {
        Button button = ControlHelper.narrowIconButton(IconTheme.JabRefIcons.OPEN, Localization.lang("Browse"), action);
        button.disableProperty().bind(enabler.selectedProperty().not());
        return button;
    }
}
