package org.jabref.gui.preferences.external;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.StringProperty;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;

import org.jabref.gui.DialogService;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.push.GuiPushToApplication;
import org.jabref.gui.util.ControlHelper;
import org.jabref.gui.util.ViewModelListCellFactory;
import org.jabref.logic.help.HelpFile;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;

import org.controlsfx.control.SearchableComboBox;

public class ExternalTab extends AbstractPreferenceTabView<ExternalTabViewModel> {

    public ExternalTab(GuiPreferences preferences,
                       DialogService dialogService,
                       TaskExecutor taskExecutor,
                       NativeDesktop nativeDesktop) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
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
                        .field(Localization.lang("Application to push entries to"), buildPushToApplicationCombo(),
                                application -> application.attach(ControlHelper.narrowIconButton(IconTheme.JabRefIcons.PREFERENCES,
                                        Localization.lang("Application settings"), viewModel::pushToApplicationSettings)))
                        .stringField(Localization.lang("Cite command"), viewModel.citeCommandProperty(),
                                cite -> cite.validate(viewModel.citeCommandValidationStatus())
                                            .help(StandardActions.HELP_PUSH_TO_APPLICATION, HelpFile.PUSH_TO_APPLICATION)
                                            .attach(ControlHelper.narrowIconButton(IconTheme.JabRefIcons.REFRESH,
                                                    Localization.lang("Reset to default"), viewModel::resetCiteCommandToDefault))))

                .section(Localization.lang("Custom applications"), applications -> applications
                        .checkbox(Localization.lang("Use custom terminal emulator"), viewModel.useCustomTerminalProperty(),
                                terminal -> terminal.dependents(command -> command
                                        .field(Localization.lang("Application"), commandField(viewModel.customTerminalCommandProperty()),
                                                field -> field.validate(viewModel.terminalCommandValidationStatus())
                                                              .grow()
                                                              .browse(() -> viewModel.customTerminalBrowse(this.getContent().getScene().getWindow()))
                                                              .attach(argumentsButton(viewModel.customTerminalCommandProperty(), Localization.lang("Terminal arguments"))))))
                        .checkbox(Localization.lang("Use custom file browser"), viewModel.useCustomFileBrowserProperty(),
                                fileBrowser -> fileBrowser.dependents(command -> command
                                        .field(Localization.lang("Application"), commandField(viewModel.customFileBrowserCommandProperty()),
                                                field -> field.validate(viewModel.fileBrowserCommandValidationStatus())
                                                              .grow()
                                                              .browse(() -> viewModel.customFileBrowserBrowse(this.getContent().getScene().getWindow()))
                                                              .attach(argumentsButton(viewModel.customFileBrowserCommandProperty(), Localization.lang("File browser arguments")))))))

                .build());
    }

    private SearchableComboBox<GuiPushToApplication> buildPushToApplicationCombo() {
        SearchableComboBox<GuiPushToApplication> pushToApplicationCombo = new SearchableComboBox<>();
        new ViewModelListCellFactory<GuiPushToApplication>()
                .withText(GuiPushToApplication::getDisplayName)
                .withIcon(GuiPushToApplication::getApplicationIcon)
                .install(pushToApplicationCombo);
        pushToApplicationCombo.itemsProperty().bind(viewModel.pushToApplicationsListProperty());
        pushToApplicationCombo.valueProperty().bindBidirectional(viewModel.selectedPushToApplication());
        return pushToApplicationCombo;
    }

    /// The executable of a custom application command; its arguments are edited in a dialog of
    /// their own (see [#argumentsButton]). Disabled together with the band of its switch.
    static TextField commandField(StringProperty value) {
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
        return field;
    }

    private static void configurePathEditing(TextField field, String executable) {
        boolean containsTab = executable.contains("\t");
        field.setEditable(!containsTab);
        field.setTooltip(new Tooltip(containsTab
                                     ? Localization.lang("This path contains tab characters. Use Browse to change it.")
                                     : Localization.lang("Application")));
    }

    private Button argumentsButton(StringProperty command, String label) {
        Button button = new Button(Localization.lang("Arguments"));
        button.setAccessibleText(label);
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
}
