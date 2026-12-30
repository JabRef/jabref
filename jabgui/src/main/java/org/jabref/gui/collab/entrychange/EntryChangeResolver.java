package org.jabref.gui.collab.entrychange;

import java.util.Optional;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.DatabaseChangeResolver;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.mergeentries.threewaymerge.EntriesMergeResult;
import org.jabref.gui.mergeentries.threewaymerge.MergeEntriesDialog;
import org.jabref.gui.mergeentries.threewaymerge.ShowDiffConfig;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffHighlighter.BasicDiffMethod;
import org.jabref.gui.mergeentries.threewaymerge.toolbar.ThreeWayMergeToolbar;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;

public final class EntryChangeResolver extends DatabaseChangeResolver {
    private final EntryChange entryChange;
    private final BibDatabaseContext databaseContext;

    private final GuiPreferences preferences;
    private final NativeDesktop nativeDesktop;
    private final StateManager stateManager;

    public EntryChangeResolver(EntryChange entryChange, DialogService dialogService, BibDatabaseContext databaseContext, GuiPreferences preferences, StateManager stateManager, NativeDesktop nativeDesktop) {
        super(dialogService);
        this.entryChange = entryChange;
        this.databaseContext = databaseContext;
        this.preferences = preferences;
        this.nativeDesktop = nativeDesktop;
        this.stateManager = stateManager;
    }

    @Override
    public Optional<DatabaseChange> askUserToResolveChange() {
        // The merge is based on what the dialog shows, not on what was scanned
        BibEntry oldEntrySnapshot = new BibEntry(entryChange.getOldEntry());
        MergeEntriesDialog mergeEntriesDialog = new MergeEntriesDialog(entryChange.getOldEntry(), entryChange.getNewEntry(), preferences, stateManager, nativeDesktop);
        mergeEntriesDialog.setLeftHeaderText(Localization.lang("In JabRef"));
        mergeEntriesDialog.setRightHeaderText(Localization.lang("On disk"));
        mergeEntriesDialog.configureDiff(new ShowDiffConfig(ThreeWayMergeToolbar.DiffView.SPLIT, BasicDiffMethod.WORDS));

        return dialogService.showCustomDialogAndWait(mergeEntriesDialog)
                            .map(result -> mapMergeResultToExternalChange(oldEntrySnapshot, result));
    }

    private EntryChange mapMergeResultToExternalChange(BibEntry oldEntrySnapshot, EntriesMergeResult entriesMergeResult) {
        BibEntry mergedEntry = entriesMergeResult.mergedEntry();
        BibEntry diskEntry = entryChange.getNewEntry();
        return new EntryChange(
                entryChange.getOldEntry(),
                oldEntrySnapshot,
                mergedEntry.equals(diskEntry) ? diskEntry : mergedEntry,
                databaseContext,
                null
        );
    }
}
