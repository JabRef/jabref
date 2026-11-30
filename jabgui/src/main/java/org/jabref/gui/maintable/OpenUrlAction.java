package org.jabref.gui.maintable;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Optional;

import javafx.beans.binding.BooleanExpression;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.ActionHelper;
import org.jabref.gui.actions.SimpleCommand;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.importer.util.IdentifierParser;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;

public class OpenUrlAction extends SimpleCommand {

    private final DialogService dialogService;
    private final StateManager stateManager;
    private final GuiPreferences preferences;
    private final NativeDesktop nativeDesktop;

    public OpenUrlAction(DialogService dialogService, StateManager stateManager, GuiPreferences preferences, NativeDesktop nativeDesktop) {
        this.dialogService = dialogService;
        this.stateManager = stateManager;
        this.preferences = preferences;
        this.nativeDesktop = nativeDesktop;

        BooleanExpression fieldIsSet = ActionHelper.isAnyFieldSetForSelectedEntry(
                List.of(StandardField.URL, StandardField.DOI, StandardField.URI, StandardField.EPRINT, StandardField.ISBN),
                stateManager);
        // [impl->req~ux.disabled-vs-hidden~1]
        this.executable.bind(ActionHelper.needsEntriesSelected(1, stateManager).and(fieldIsSet));
    }

    @Override
    public void execute() {
        stateManager.getActiveDatabase().ifPresent(databaseContext -> {
            final List<BibEntry> entries = stateManager.getSelectedEntries();

            if (entries.size() != 1) {
                dialogService.notify(Localization.lang("This operation requires exactly one item to be selected."));
                return;
            }

            BibEntry entry = entries.getFirst();

            // ToDo: Create dialog or menu to chose which one to open
            // URL - DOI - DOI - EPRINT
            Optional<String> link = entry.getField(StandardField.EPRINT);
            Field field = StandardField.EPRINT;
            if (entry.hasField(StandardField.URI)) {
                link = entry.getField(StandardField.URI);
                field = StandardField.URI;
            }
            if (entry.hasField(StandardField.ISBN)) {
                link = entry.getField(StandardField.ISBN);
                field = StandardField.ISBN;
            }
            if (entry.hasField(StandardField.DOI)) {
                link = entry.getField(StandardField.DOI);
                field = StandardField.DOI;
            }
            if (entry.hasField(StandardField.URL)) {
                link = entry.getField(StandardField.URL);
                field = StandardField.URL;
            }

            Field fieldToOpen = field;
            link.ifPresent(_ -> open(databaseContext, entry, fieldToOpen));
        });
    }

    /// Opens the field of the entry: identifiers with the services set in the preferences, files with their viewer, URLs in the browser.
    public void open(BibDatabaseContext databaseContext, BibEntry entry, Field field) {
        if ((StandardField.DOI == field) || (StandardField.ISBN == field) || (StandardField.EPRINT == field)) {
            new IdentifierParser(entry).parseLink(field, preferences.getDOIPreferences(), preferences.getISBNPreferences())
                                       .ifPresentOrElse(this::openInBrowser, () -> showInvalidIdentifier(entry, field));
            return;
        }
        entry.getField(field).ifPresent(link -> {
            try {
                nativeDesktop.openExternalViewer(databaseContext, link, field);
            } catch (IOException e) {
                dialogService.showErrorDialogAndWait(Localization.lang("Unable to open link."), e);
            }
        });
    }

    private void openInBrowser(URI link) {
        try {
            nativeDesktop.openBrowser(link);
        } catch (IOException e) {
            dialogService.showErrorDialogAndWait(Localization.lang("Unable to open link."), e);
        }
    }

    private void showInvalidIdentifier(BibEntry entry, Field field) {
        String value = entry.getField(field).orElse("");
        if (StandardField.EPRINT != field) {
            dialogService.showErrorDialogAndWait(Localization.lang("Unable to open link."), Localization.lang("Invalid identifier: '%0'.", value));
        } else if (entry.getField(StandardField.EPRINTTYPE).isEmpty() && entry.getField(StandardField.ARCHIVEPREFIX).isEmpty()) {
            dialogService.showErrorDialogAndWait(Localization.lang("Unable to open linked eprint. Please set the eprinttype field"));
        } else {
            dialogService.showErrorDialogAndWait(Localization.lang("Unable to open linked eprint. Please verify that the eprint field has a valid '%0' id", value));
        }
    }
}
