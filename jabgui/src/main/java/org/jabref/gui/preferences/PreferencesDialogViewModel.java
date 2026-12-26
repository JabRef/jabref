package org.jabref.gui.preferences;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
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
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.ai.AiTab;
import org.jabref.gui.preferences.appearance.AppearanceTab;
import org.jabref.gui.preferences.autocompletion.AutoCompletionTab;
import org.jabref.gui.preferences.citationkeypattern.CitationKeyPatternTab;
import org.jabref.gui.preferences.customentrytypes.CustomEntryTypesTab;
import org.jabref.gui.preferences.customexporter.CustomExporterTab;
import org.jabref.gui.preferences.customimporter.CustomImporterTab;
import org.jabref.gui.preferences.entry.EntryTab;
import org.jabref.gui.preferences.entryeditor.EntryEditorTab;
import org.jabref.gui.preferences.export.ExportTab;
import org.jabref.gui.preferences.external.ExternalTab;
import org.jabref.gui.preferences.externalfiletypes.ExternalFileTypesTab;
import org.jabref.gui.preferences.externalstorages.ExternalStoragesTab;
import org.jabref.gui.preferences.git.GitTab;
import org.jabref.gui.preferences.groups.GroupsTab;
import org.jabref.gui.preferences.journals.JournalAbbreviationsTab;
import org.jabref.gui.preferences.keybindings.KeyBindingsTab;
import org.jabref.gui.preferences.libraries.LibrariesTab;
import org.jabref.gui.preferences.linkedfiles.LinkedFilesTab;
import org.jabref.gui.preferences.nameformatter.NameFormatterTab;
import org.jabref.gui.preferences.network.NetworkTab;
import org.jabref.gui.preferences.ocr.OcrTab;
import org.jabref.gui.preferences.openoffice.OpenOfficeTab;
import org.jabref.gui.preferences.preview.PreviewTab;
import org.jabref.gui.preferences.protectedterms.ProtectedTermsTab;
import org.jabref.gui.preferences.table.TableTab;
import org.jabref.gui.preferences.websearch.WebSearchTab;
import org.jabref.gui.preferences.xmp.XmpPrivacyTab;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.http.server.manager.HttpServerManager;
import org.jabref.languageserver.controller.LanguageServerController;
import org.jabref.logic.JabRefException;
import org.jabref.logic.UiMessageHandler;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.citedrive.OAuthSessionRegistry;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.os.OS;
import org.jabref.logic.preferences.CliPreferences.CredentialSave;
import org.jabref.logic.preferences.CliPreferences.CredentialSaveException;
import org.jabref.logic.protectedterms.ProtectedTermsLoader;
import org.jabref.logic.remote.server.RemoteListenerServerManager;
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
    private final SequencedMap<PreferencesGroup, List<PreferencesTab>> groupedTabs = new LinkedHashMap<>();

    public PreferencesDialogViewModel(GuiPreferences preferences,
                                      DialogService dialogService,
                                      TaskExecutor taskExecutor,
                                      NativeDesktop nativeDesktop,
                                      AiService aiService,
                                      BibEntryTypesManager entryTypesManager,
                                      JournalAbbreviationRepository abbreviationRepository,
                                      ProtectedTermsLoader protectedTermsLoader,
                                      StateManager stateManager,
                                      HttpServerManager httpServerManager,
                                      LanguageServerController languageServerController,
                                      UiMessageHandler uiMessageHandler,
                                      OAuthSessionRegistry oAuthSessionRegistry,
                                      RemoteListenerServerManager remoteListenerServerManager) {
        this.dialogService = dialogService;
        this.preferences = preferences;
        this.taskExecutor = taskExecutor;
        this.entryTypesManager = entryTypesManager;

        // Dialog-scoped working copy of the AI preferences: the AI tab edits it and flushes it to
        // the live preferences on save; the web search tab observes its master switch meanwhile.
        AiPreferences workingAiPreferences = AiPreferences.copyOf(preferences.getAiPreferences());

        // The order of the side pane: the groups as listed here, each with its tabs in this order.
        group(PreferencesGroup.GENERAL,
                new AppearanceTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new KeyBindingsTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new NetworkTab(preferences, dialogService, taskExecutor, nativeDesktop,
                        keyringAvailable.getReadOnlyProperty(),
                        httpServerManager,
                        languageServerController,
                        uiMessageHandler,
                        oAuthSessionRegistry,
                        remoteListenerServerManager,
                        stateManager));
        group(PreferencesGroup.ENTRIES,
                new LibrariesTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new EntryTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new CustomEntryTypesTab(preferences, dialogService, taskExecutor, nativeDesktop, stateManager),
                new CitationKeyPatternTab(preferences, dialogService, taskExecutor, nativeDesktop, entryTypesManager),
                new NameFormatterTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new ProtectedTermsTab(preferences, dialogService, taskExecutor, nativeDesktop, protectedTermsLoader),
                new JournalAbbreviationsTab(preferences, dialogService, taskExecutor, nativeDesktop, abbreviationRepository),
                new AiTab(preferences, dialogService, taskExecutor, nativeDesktop, aiService, workingAiPreferences));
        group(PreferencesGroup.MAIN_WINDOW,
                new TableTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new EntryEditorTab(preferences, dialogService, taskExecutor, nativeDesktop, stateManager),
                new PreviewTab(preferences, dialogService, taskExecutor, nativeDesktop, stateManager, abbreviationRepository, entryTypesManager),
                new GroupsTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new AutoCompletionTab(preferences, dialogService, taskExecutor, nativeDesktop));
        group(PreferencesGroup.FILES,
                new LinkedFilesTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new ExternalFileTypesTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new ExternalTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new XmpPrivacyTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new OcrTab(preferences, dialogService, taskExecutor, nativeDesktop));
        group(PreferencesGroup.IMPORT_AND_EXPORT,
                new ExportTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new CustomImporterTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new CustomExporterTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new WebSearchTab(preferences, dialogService, taskExecutor, nativeDesktop, workingAiPreferences, keyringAvailable.getReadOnlyProperty()),
                new OpenOfficeTab(preferences, dialogService, taskExecutor, nativeDesktop, abbreviationRepository));
        group(PreferencesGroup.SYNC_AND_STORAGE,
                new GitTab(preferences, dialogService, taskExecutor, nativeDesktop, keyringAvailable.getReadOnlyProperty()),
                new ExternalStoragesTab(preferences, dialogService, taskExecutor, nativeDesktop));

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

    private void group(PreferencesGroup group, PreferencesTab... tabs) {
        preferenceTabs.addAll(tabs);
        groupedTabs.put(group, List.of(tabs));
    }

    /// The groups of the side pane in their order, each with its tabs in their order.
    public SequencedMap<PreferencesGroup, List<PreferencesTab>> getGroupedTabs() {
        return Collections.unmodifiableSequencedMap(groupedTabs);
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
