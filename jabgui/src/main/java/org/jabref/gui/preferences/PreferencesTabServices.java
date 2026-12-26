package org.jabref.gui.preferences;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.logic.util.TaskExecutor;

import org.jspecify.annotations.NullMarked;

/// The services every preferences tab uses, handed to [AbstractPreferenceTabView] by
/// [PreferencesDialogViewModel], which creates the tabs. A service only some tabs use is passed to
/// those tabs' constructors on its own.
@NullMarked
public record PreferencesTabServices(GuiPreferences preferences,
                                     DialogService dialogService,
                                     TaskExecutor taskExecutor,
                                     NativeDesktop nativeDesktop) {
}
