package org.jabref.gui.preferences.git;

import javafx.beans.property.ReadOnlyBooleanProperty;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preferences.forms.PasswordFieldEditor;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;

import com.dlsc.gemsfx.EnhancedPasswordField;
import org.jspecify.annotations.NullMarked;

@NullMarked
public class GitTab extends AbstractPreferenceTabView<GitTabViewModel> {
    private static final String GITHUB_PAT_DOCS_URL =
            "https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens";

    public GitTab(GuiPreferences preferences,
                  DialogService dialogService,
                  TaskExecutor taskExecutor,
                  NativeDesktop nativeDesktop,
                  ReadOnlyBooleanProperty keyringAvailable) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.viewModel = new GitTabViewModel(preferences, keyringAvailable);
        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("Git");
    }

    private void buildView() {
        EnhancedPasswordField pat = PasswordFieldEditor.create(viewModel.patProperty()).withRevealButton().withClearButton().field();

        setContent(form()
                .section(Localization.lang("Authentication"), authentication -> authentication
                        .stringField(Localization.lang("Username"), viewModel.usernameProperty())
                        .field(Localization.lang("PAT"), pat,
                                field -> field.tooltip(Localization.lang("Personal Access Token"))
                                              .help(GITHUB_PAT_DOCS_URL))
                        .checkbox(Localization.lang("Persist PAT between sessions"), viewModel.persistPatProperty(),
                                persist -> persist.disableWhen(viewModel.passwordPersistAvailable().not(),
                                        Localization.lang("Credential store not available."))))

                .section(Localization.lang("Automatic synchronization"), automatic -> automatic
                        .stringField(Localization.lang("Pull interval (minutes)"), viewModel.pullIntervalInMinutesProperty(),
                                field -> field.validate(viewModel.pullIntervalValidationStatus())))

                .build());
    }
}
