package org.jabref.gui.preferences;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.prefs.BackingStoreException;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyListWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.stage.Window;

import org.jabref.gui.AbstractViewModel;
import org.jabref.gui.DialogService;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.logic.JabRefException;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.os.OS;
import org.jabref.logic.preferences.CliPreferences.CredentialSave;
import org.jabref.logic.preferences.CliPreferences.CredentialSaveException;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntryTypesManager;

import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PreferencesDialogViewModel extends AbstractViewModel {

    private static final Logger LOGGER = LoggerFactory.getLogger(PreferencesDialogViewModel.class);

    /// Memory-stick mode is deliberately not part of any tab: it belongs to the portable-preferences
    /// concern (import/export/reset) and is therefore a footer toggle of the dialog itself,
    /// loaded in [#setValues()] and stored in [#storeAllSettings()] alongside the tabs.
    private final SimpleBooleanProperty memoryStickProperty = new SimpleBooleanProperty();
    private final ReadOnlyBooleanWrapper saving = new ReadOnlyBooleanWrapper();
    private final ReadOnlyBooleanWrapper checkingKeyring = new ReadOnlyBooleanWrapper(true);
    private final ReadOnlyBooleanWrapper keyringAvailable = new ReadOnlyBooleanWrapper();

    private final DialogService dialogService;
    private final GuiPreferences preferences;
    private final TaskExecutor taskExecutor;
    private final BibEntryTypesManager entryTypesManager;
    private final ObservableList<PreferencesTab> preferenceTabs = FXCollections.observableArrayList();
    private final SequencedMap<PreferencesGroup, List<PreferencesTab>> groupedTabs;

    public PreferencesDialogViewModel(GuiPreferences preferences,
                                      DialogService dialogService,
                                      TaskExecutor taskExecutor,
                                      BibEntryTypesManager entryTypesManager,
                                      PreferencesTabFactory tabFactory) {
        this.dialogService = dialogService;
        this.preferences = preferences;
        this.taskExecutor = taskExecutor;
        this.entryTypesManager = entryTypesManager;

        // Dialog-scoped working copy of the AI preferences: the AI tab edits it and flushes it to
        // the live preferences on save; the web search tab observes its master switch meanwhile.
        AiPreferences workingAiPreferences = AiPreferences.copyOf(preferences.getAiPreferences());

        groupedTabs = tabFactory.createTabs(workingAiPreferences, keyringAvailable.getReadOnlyProperty());
        groupedTabs.values().forEach(preferenceTabs::addAll);

        BackgroundTask.wrap(OS::isKeyringAvailable)
                      .onSuccess(available -> {
                          keyringAvailable.set(available);
                          checkingKeyring.set(false);
                      })
                      .onFailure(ex -> {
                          LOGGER.warn("Could not check keyring availability", ex);
                          checkingKeyring.set(false);
                      })
                      .executeWith(taskExecutor);
    }

    /// The groups of the side pane in their order, each with its tabs in their order.
    public SequencedMap<PreferencesGroup, List<PreferencesTab>> getGroupedTabs() {
        return groupedTabs;
    }

    public ObservableList<PreferencesTab> getPreferenceTabs() {
        return new ReadOnlyListWrapper<>(preferenceTabs);
    }

    public boolean importPreferences(Window owner) {
        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.XML)
                .withDefaultExtension(StandardFileType.XML)
                .withInitialDirectory(preferences.getInternalPreferences().getLastPreferencesExportPath()).build();

        Optional<Path> importFileOpt = dialogService.showFileOpenDialog(fileDialogConfiguration, owner);
        if (importFileOpt.isPresent()) {
            try {
                preferences.importPreferences(importFileOpt.get());
                setValues();

                return true;
            } catch (JabRefException ex) {
                LOGGER.error("Error while importing preferences", ex);
                dialogService.showErrorDialogAndWait(Localization.lang("Import preferences"), ex);
            }
        }

        return false;
    }

    public void exportPreferences(Window owner) {
        if (checkingKeyring.get()) {
            return;
        }
        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.XML)
                .withDefaultExtension(StandardFileType.XML)
                .withInitialDirectory(preferences.getInternalPreferences().getLastPreferencesExportPath())
                .build();

        dialogService.showFileSaveDialog(fileDialogConfiguration, owner)
                     .ifPresent(exportFile -> storeAllSettings(() -> {
                         try {
                             preferences.exportPreferences(exportFile);
                             preferences.getInternalPreferences().setLastPreferencesExportPath(exportFile);
                         } catch (JabRefException ex) {
                             LOGGER.warn(ex.getMessage(), ex);
                             dialogService.showErrorDialogAndWait(Localization.lang("Export preferences"), ex);
                         }
                     }));
    }

    public void showPreferences() {
        dialogService.showCustomDialogAndWait(new PreferencesFilterDialog(new PreferencesFilter(preferences)));
    }

    /// returns true if the preferences have been reset
    public boolean resetPreferences() {
        boolean resetPreferencesConfirmed = dialogService.showConfirmationDialogAndWait(
                Localization.lang("Reset preferences"),
                Localization.lang("Are you sure you want to reset all settings to default values?"),
                Localization.lang("Reset preferences"),
                Localization.lang("Cancel"));
        if (resetPreferencesConfirmed) {
            try {
                preferences.clear();
                setValues();

                return true;
            } catch (BackingStoreException ex) {
                LOGGER.error("Error while resetting preferences", ex);
                dialogService.showErrorDialogAndWait(Localization.lang("Reset preferences"), ex);
            }
        }

        return false;
    }

    /// Checks if all tabs are valid
    private boolean validSettings() {
        for (PreferencesTab tab : preferenceTabs) {
            if (!tab.validateSettings()) {
                return false;
            }
        }
        return true;
    }

    public ReadOnlyBooleanProperty savingProperty() {
        return saving.getReadOnlyProperty();
    }

    public ReadOnlyBooleanProperty checkingKeyringProperty() {
        return checkingKeyring.getReadOnlyProperty();
    }

    /// Starts a save from the JavaFX thread once settings have passed validation and the keyring check has finished.
    /// A credential failure leaves the dialog open for retry after saving ordinary preferences.
    /// Credential changes that already succeeded remain applied.
    ///
    /// @param onSaved the callback to run on the JavaFX thread after all settings have been saved and flushed
    public void storeAllSettings(Runnable onSaved) {
        if (saving.get() || checkingKeyring.get() || !validSettings()) {
            return;
        }

        List<CredentialUpdate> credentialSaves = preferenceTabs.stream()
                                                               .flatMap(tab -> tab.prepareCredentialSave().stream()
                                                                                  .map(save -> new CredentialUpdate(tab.getTabName(), save)))
                                                               .toList();
        saving.set(true);
        saveNextCredential(credentialSaves.iterator(), new ArrayList<>(), onSaved);
    }

    @NullMarked
    private record CredentialUpdate(String tabName, CredentialSave save) {
    }

    /// Applies each credential update on JavaFX before starting the next keyring operation.
    private void saveNextCredential(Iterator<CredentialUpdate> saves, List<String> credentialWarnings, Runnable onSaved) {
        if (!saves.hasNext()) {
            storeTabsAndFlush(() -> {
                if (credentialWarnings.isEmpty()) {
                    dialogService.notify(Localization.lang("Preferences recorded."));
                    onSaved.run();
                } else {
                    dialogService.notify(String.join("\n", credentialWarnings));
                }
            });
            return;
        }

        saveCredential(saves.next(), saves, credentialWarnings, onSaved);
    }

    private void saveCredential(CredentialUpdate update, Iterator<CredentialUpdate> saves, List<String> credentialWarnings, Runnable onSaved) {
        BackgroundTask.wrap(update.save()::writeKeyring)
                      .onSuccess(commit -> {
                          try {
                              commit.apply().ifPresentOrElse(
                                      retry -> saveCredential(new CredentialUpdate(update.tabName(), retry), saves, credentialWarnings, onSaved),
                                      () -> saveNextCredential(saves, credentialWarnings, onSaved));
                          } catch (RuntimeException ex) {
                              saving.set(false);
                              throw ex;
                          }
                      })
                      .onFailure(ex -> {
                          LOGGER.warn("Could not update saved credentials for {}", update.tabName(), ex);
                          if (ex instanceof CredentialSaveException credentialFailure) {
                              credentialFailure.applySessionUpdate();
                              credentialWarnings.add(Localization.lang("%0: Could not update saved credentials. The changes are available for this session.", update.tabName()));
                          } else {
                              credentialWarnings.add(Localization.lang("%0: Could not update saved credentials.", update.tabName()));
                          }
                          saveNextCredential(saves, credentialWarnings, onSaved);
                      })
                      .executeWith(taskExecutor);
    }

    private void storeTabsAndFlush(Runnable onSaved) {
        List<String> restartWarnings = new ArrayList<>();
        try {
            preferences.getInternalPreferences().setMemoryStickMode(memoryStickProperty.get());
            for (PreferencesTab tab : preferenceTabs) {
                tab.storeSettings();
                restartWarnings.addAll(tab.getRestartWarnings());
            }
            BackgroundTask.wrap(preferences.prepareFlush())
                          .onSuccess(_ -> {
                              try {
                                  finishSave(restartWarnings);
                              } finally {
                                  saving.set(false);
                              }
                              onSaved.run();
                          })
                          .onFailure(ex -> {
                              saving.set(false);
                              dialogService.showErrorDialogAndWait(Localization.lang("Save"), ex);
                          })
                          .executeWith(taskExecutor);
        } catch (RuntimeException ex) {
            saving.set(false);
            throw ex;
        }
    }

    private void finishSave(List<String> restartWarnings) {
        if (!restartWarnings.isEmpty()) {
            dialogService.showWarningDialogAndWait(Localization.lang("Restart required"),
                    String.join(",\n", restartWarnings)
                            + "\n\n"
                            + Localization.lang("You must restart JabRef for this to come into effect."));
        }

        // [impl->req~ux.external-library-changes.updated-entry-types~1]
        // Open libraries and their change monitors hold the shared instance, thus it is updated instead of replaced
        entryTypesManager.replaceCustomOrModifiedTypes(preferences.getCustomEntryTypesRepository());
    }

    /// Inserts the preference values into the Properties of the ViewModel
    public void setValues() {
        memoryStickProperty.setValue(preferences.getInternalPreferences().isMemoryStickMode());

        for (PreferencesTab preferencesTab : preferenceTabs) {
            preferencesTab.setValues();
        }
    }

    public BooleanProperty getMemoryStickProperty() {
        return memoryStickProperty;
    }
}
