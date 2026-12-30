package org.jabref.gui.preferences.externalstorages;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;

import org.jspecify.annotations.NullMarked;

/// Services a library can be sent to, currently CiteDrive.
@NullMarked
public class ExternalStoragesTab extends AbstractPreferenceTabView<ExternalStoragesTabViewModel> {

    public ExternalStoragesTab(GuiPreferences preferences,
                               DialogService dialogService,
                               TaskExecutor taskExecutor,
                               NativeDesktop nativeDesktop) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.viewModel = new ExternalStoragesTabViewModel(preferences);
        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("External storages");
    }

    private void buildView() {
        setContent(form()
                .section(Localization.lang("CiteDrive"), citeDrive -> citeDrive
                        .checkbox(Localization.lang("Enable CiteDrive"), viewModel.citeDriveEnabledProperty(),
                                enable -> enable.dependents(settings -> settings
                                        .checkbox(Localization.lang("Remember the login between sessions"), viewModel.rememberCiteDriveLoginProperty())
                                        .stringField(Localization.lang("Server address"), viewModel.citeDriveApiBaseUrlProperty(),
                                                field -> field.validate(viewModel.apiBaseUrlValidationStatus()))
                                        .stringField(Localization.lang("Web address"), viewModel.citeDriveAppBaseUrlProperty(),
                                                field -> field.validate(viewModel.appBaseUrlValidationStatus()))
                                        .button(Localization.lang("Reset to default"), IconTheme.JabRefIcons.REFRESH, viewModel::resetCiteDriveAddresses))))
                .build());
    }
}
