package org.jabref.gui.preferences;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;

import javafx.beans.property.ReadOnlyBooleanProperty;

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
import org.jabref.http.server.manager.HttpServerManager;
import org.jabref.languageserver.controller.LanguageServerController;
import org.jabref.logic.UiMessageHandler;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.citedrive.OAuthSessionRegistry;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.protectedterms.ProtectedTermsLoader;
import org.jabref.logic.remote.server.RemoteListenerServerManager;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntryTypesManager;

import org.jspecify.annotations.NullMarked;

/// Creates the tabs of the preferences dialog, grouped as the side pane lists them, and hands each
/// tab the services it needs. [PreferencesDialogViewModel] thus deals only with loading, storing,
/// importing and exporting the tabs' settings.
@NullMarked
final class PreferencesTabFactory {

    private final GuiPreferences preferences;
    private final DialogService dialogService;
    private final TaskExecutor taskExecutor;
    private final NativeDesktop nativeDesktop;
    private final AiService aiService;
    private final BibEntryTypesManager entryTypesManager;
    private final JournalAbbreviationRepository abbreviationRepository;
    private final ProtectedTermsLoader protectedTermsLoader;
    private final StateManager stateManager;
    private final HttpServerManager httpServerManager;
    private final LanguageServerController languageServerController;
    private final UiMessageHandler uiMessageHandler;
    private final OAuthSessionRegistry oAuthSessionRegistry;
    private final RemoteListenerServerManager remoteListenerServerManager;

    PreferencesTabFactory(GuiPreferences preferences,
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
        this.preferences = preferences;
        this.dialogService = dialogService;
        this.taskExecutor = taskExecutor;
        this.nativeDesktop = nativeDesktop;
        this.aiService = aiService;
        this.entryTypesManager = entryTypesManager;
        this.abbreviationRepository = abbreviationRepository;
        this.protectedTermsLoader = protectedTermsLoader;
        this.stateManager = stateManager;
        this.httpServerManager = httpServerManager;
        this.languageServerController = languageServerController;
        this.uiMessageHandler = uiMessageHandler;
        this.oAuthSessionRegistry = oAuthSessionRegistry;
        this.remoteListenerServerManager = remoteListenerServerManager;
    }

    /// Creates the tabs of one dialog. `workingAiPreferences` is the dialog's working copy of the AI
    /// preferences, which the AI and web search tabs share; `keyringAvailable` tells the tabs that
    /// store credentials whether they can.
    ///
    /// @return the groups in the order of the side pane, each with its tabs in their order
    SequencedMap<PreferencesGroup, List<PreferencesTab>> createTabs(AiPreferences workingAiPreferences, ReadOnlyBooleanProperty keyringAvailable) {
        SequencedMap<PreferencesGroup, List<PreferencesTab>> groupedTabs = new LinkedHashMap<>();
        // The order of the side pane: the groups as listed here, each with its tabs in this order.
        group(groupedTabs, PreferencesGroup.GENERAL,
                new AppearanceTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new KeyBindingsTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new NetworkTab(preferences, dialogService, taskExecutor, nativeDesktop,
                        keyringAvailable,
                        httpServerManager,
                        languageServerController,
                        uiMessageHandler,
                        oAuthSessionRegistry,
                        remoteListenerServerManager,
                        stateManager));
        group(groupedTabs, PreferencesGroup.ENTRIES,
                new LibrariesTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new EntryTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new CustomEntryTypesTab(preferences, dialogService, taskExecutor, nativeDesktop, stateManager),
                new CitationKeyPatternTab(preferences, dialogService, taskExecutor, nativeDesktop, entryTypesManager),
                new NameFormatterTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new ProtectedTermsTab(preferences, dialogService, taskExecutor, nativeDesktop, protectedTermsLoader),
                new JournalAbbreviationsTab(preferences, dialogService, taskExecutor, nativeDesktop, abbreviationRepository),
                new AiTab(preferences, dialogService, taskExecutor, nativeDesktop, aiService, workingAiPreferences));
        group(groupedTabs, PreferencesGroup.MAIN_WINDOW,
                new TableTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new EntryEditorTab(preferences, dialogService, taskExecutor, nativeDesktop, stateManager),
                new PreviewTab(preferences, dialogService, taskExecutor, nativeDesktop, stateManager, abbreviationRepository, entryTypesManager),
                new GroupsTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new AutoCompletionTab(preferences, dialogService, taskExecutor, nativeDesktop));
        group(groupedTabs, PreferencesGroup.FILES,
                new LinkedFilesTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new ExternalFileTypesTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new ExternalTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new XmpPrivacyTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new OcrTab(preferences, dialogService, taskExecutor, nativeDesktop));
        group(groupedTabs, PreferencesGroup.IMPORT_AND_EXPORT,
                new ExportTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new CustomImporterTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new CustomExporterTab(preferences, dialogService, taskExecutor, nativeDesktop),
                new WebSearchTab(preferences, dialogService, taskExecutor, nativeDesktop, workingAiPreferences, keyringAvailable),
                new OpenOfficeTab(preferences, dialogService, taskExecutor, nativeDesktop, abbreviationRepository));
        group(groupedTabs, PreferencesGroup.SYNC_AND_STORAGE,
                new GitTab(preferences, dialogService, taskExecutor, nativeDesktop, keyringAvailable),
                new ExternalStoragesTab(preferences, dialogService, taskExecutor, nativeDesktop));
        return Collections.unmodifiableSequencedMap(groupedTabs);
    }

    private static void group(SequencedMap<PreferencesGroup, List<PreferencesTab>> groupedTabs, PreferencesGroup group, PreferencesTab... tabs) {
        groupedTabs.put(group, List.of(tabs));
    }
}
