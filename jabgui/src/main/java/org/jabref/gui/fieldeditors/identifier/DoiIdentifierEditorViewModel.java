package org.jabref.gui.fieldeditors.identifier;

import java.io.IOException;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.autocompleter.SuggestionProvider;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.mergeentries.FetchAndMergeEntry;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.EntryLookupsInProgress;
import org.jabref.logic.formatter.bibtexfields.ShortenDOIFormatter;
import org.jabref.logic.importer.fetcher.CrossRef;
import org.jabref.logic.integrity.FieldCheckers;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.FieldTextMapper;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.identifier.DOI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DoiIdentifierEditorViewModel extends BaseIdentifierEditorViewModel<DOI> {
    private static final Logger LOGGER = LoggerFactory.getLogger(DoiIdentifierEditorViewModel.class);

    private final ShortenDOIFormatter shortenDOIFormatter;

    public DoiIdentifierEditorViewModel(SuggestionProvider<?> suggestionProvider,
                                        FieldCheckers fieldCheckers,
                                        DialogService dialogService,
                                        TaskExecutor taskExecutor,
                                        GuiPreferences preferences,
                                        UndoManager undoManager,
                                        StateManager stateManager,
                                        NativeDesktop nativeDesktop) {
        super(StandardField.DOI, suggestionProvider, fieldCheckers, dialogService, taskExecutor, preferences, undoManager, stateManager, nativeDesktop);
        this.shortenDOIFormatter = new ShortenDOIFormatter();
        configure(true, true, true);
    }

    @Override
    public void lookupIdentifier(BibEntry bibEntry) {
        CrossRef doiFetcher = new CrossRef(preferences.getImporterPreferences());

        BibEntry lookedUpEntry = entry;
        BackgroundTask.wrap(() -> doiFetcher.findIdentifier(lookedUpEntry))
                      .onRunning(() -> EntryLookupsInProgress.DOI.started(lookedUpEntry))
                      .onFinished(() -> EntryLookupsInProgress.DOI.finished(lookedUpEntry))
                      .onSuccess(identifier -> identifier.ifPresentOrElse(
                              doi -> lookedUpEntry.setField(field, doi.asString()),
                              () -> dialogService.notify(Localization.lang("No %0 found", FieldTextMapper.getDisplayName(field))))).onFailure(e -> handleIdentifierFetchingError(e, doiFetcher)).executeWith(taskExecutor);
    }

    @Override
    public void bindToEntry(BibEntry entry) {
        super.bindToEntry(entry);
        identifierLookupInProgress.bind(EntryLookupsInProgress.DOI.inProgress(entry));
    }

    @Override
    public void fetchBibliographyInformation(BibEntry bibEntry) {
        stateManager.getActiveDatabase().ifPresentOrElse(
                databaseContext -> new FetchAndMergeEntry(databaseContext, taskExecutor, preferences, dialogService, undoManager, stateManager, nativeDesktop)
                        .fetchAndMerge(entry, field),
                () -> dialogService.notify(Localization.lang("No library selected"))
        );
    }

    @Override
    public void openExternalLink() {
        identifier.get().map(DOI::asString).ifPresent(doi -> {
            try {
                nativeDesktop.openDoi(doi);
            } catch (IOException e) {
                dialogService.showErrorDialogAndWait(Localization.lang("Unable to open link."), e);
            }
        });
    }

    @Override
    public void shortenID() {
        entry.getField(field).ifPresent(doi -> {
            String shortenedDOI = shortenDOIFormatter.format(doi);
            entry.setField(field, shortenedDOI);
            if (shortenedDOI.equals(doi)) {
                LOGGER.info("DOI is already shortened");
                dialogService.notify(Localization.lang("DOI is already shortened"));
            } else {
                LOGGER.info("Shortened DOI: {} to {}", doi, shortenedDOI);
                dialogService.notify(Localization.lang("Shortened DOI to: %0", shortenedDOI));
            }
        });
    }
}
