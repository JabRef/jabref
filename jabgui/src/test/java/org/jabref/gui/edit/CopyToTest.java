package org.jabref.gui.edit;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.externalfiles.EntryImportHandlerTracker;
import org.jabref.gui.externalfiles.ImportHandler;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.model.TransferMode;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CopyToTest {

    private final DialogService dialogService = spy(DialogService.class);
    private final StateManager stateManager = mock(StateManager.class);
    private final GuiPreferences preferences = mock(GuiPreferences.class);
    private final ImportHandler importHandler = mock(ImportHandler.class);

    private BibEntry entry;
    private BibEntry entryWithCrossRef;
    private BibEntry referencedEntry;
    private List<BibEntry> selectedEntries;

    private CopyTo copyTo;
    private BibDatabaseContext sourceDatabaseContext;
    private BibDatabaseContext targetDatabaseContext;
    private ObservableList<BibDatabaseContext> openDatabases;

    @BeforeEach
    void setUp() {
        this.entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Beck, Aaron T. and Epstein, Norman and Brown, Gary and Steer, Robert A.")
                .withField(StandardField.TITLE, "An inventory for measuring clinical anxiety: Psychometric properties.")
                .withField(StandardField.YEAR, "1988")
                .withField(StandardField.DOI, "10.1037/0022-006x.56.6.893")
                .withCitationKey("Beck1988");

        this.entryWithCrossRef = new BibEntry(StandardEntryType.InProceedings)
                .withField(StandardField.AUTHOR, "Johnson, Emily and Lee, Michael")
                .withField(StandardField.TITLE, "Advances in Neural Network Architectures")
                .withField(StandardField.CROSSREF, "InternationalConferenceonMachineLearning2023")
                .withCitationKey("Johnson2023");

        this.referencedEntry = new BibEntry(StandardEntryType.InProceedings)
                .withField(StandardField.AUTHOR, "Proceedings of the 40th International Conference on Machine Learning")
                .withField(StandardField.TITLE, "Doe, John and Smith, Alice")
                .withField(StandardField.BOOKTITLE, "Springer")
                .withCitationKey("InternationalConferenceonMachineLearning2023");

        this.selectedEntries = FXCollections.observableArrayList();
        when(stateManager.getSelectedEntries()).thenReturn((ObservableList<BibEntry>) selectedEntries);

        this.sourceDatabaseContext = new BibDatabaseContext(new BibDatabase(List.of(entry, entryWithCrossRef, referencedEntry)));
        this.targetDatabaseContext = new BibDatabaseContext();
        this.openDatabases = FXCollections.observableArrayList(sourceDatabaseContext, targetDatabaseContext);
        when(stateManager.getOpenDatabases()).thenReturn(openDatabases);

        CopyToPreferences copyToPreferences = mock(CopyToPreferences.class);
        when(preferences.getCopyToPreferences()).thenReturn(copyToPreferences);
        when(copyToPreferences.getShouldAskForIncludingCrossReferences()).thenReturn(false);
    }

    @Test
    void executeSkipsTargetRemovedDuringCrossReferenceConfirmation() {
        selectedEntries.add(entryWithCrossRef);
        when(preferences.getCopyToPreferences().getShouldAskForIncludingCrossReferences()).thenReturn(true);
        when(dialogService.showConfirmationDialogWithOptOutAndWait(anyString(), anyString(), anyString(), anyString(), anyString(), any()))
                .thenAnswer(_ -> openDatabases.remove(targetDatabaseContext));
        copyTo = new CopyTo(dialogService, stateManager, preferences.getCopyToPreferences(),
                preferences.getFilePreferences(), importHandler, sourceDatabaseContext, targetDatabaseContext);

        copyTo.execute();

        verifyNoInteractions(importHandler);
    }

    @Test
    void executeCopyEntriesWithoutCrossRef() {
        selectedEntries.add(entry);
        when(stateManager.getSelectedEntries()).thenReturn((ObservableList<BibEntry>) selectedEntries);

        copyTo = new CopyTo(dialogService, stateManager, preferences.getCopyToPreferences(), preferences.getFilePreferences(),
                importHandler, sourceDatabaseContext, targetDatabaseContext);

        ArgumentCaptor<EntryImportHandlerTracker> trackerCaptor = ArgumentCaptor.forClass(EntryImportHandlerTracker.class);
        copyTo.copyEntriesWithoutCrossRef(selectedEntries, targetDatabaseContext);

        verify(importHandler).importEntriesWithDuplicateCheck(eq(new org.jabref.model.TransferInformation(sourceDatabaseContext, TransferMode.COPY)), eq(selectedEntries), trackerCaptor.capture());
    }

    @Test
    void executeCopyEntriesWithCrossRef() {
        selectedEntries.add(entryWithCrossRef);
        when(stateManager.getSelectedEntries()).thenReturn((ObservableList<BibEntry>) selectedEntries);

        copyTo = new CopyTo(dialogService, stateManager, preferences.getCopyToPreferences(),
                preferences.getFilePreferences(), importHandler, sourceDatabaseContext, targetDatabaseContext);

        ArgumentCaptor<EntryImportHandlerTracker> trackerCaptor = ArgumentCaptor.forClass(EntryImportHandlerTracker.class);
        copyTo.copyEntriesWithCrossRef(selectedEntries, targetDatabaseContext);

        List<BibEntry> expectedEntries = new ArrayList<>(selectedEntries);
        expectedEntries.add(referencedEntry);

        verify(importHandler).importEntriesWithDuplicateCheck(eq(new org.jabref.model.TransferInformation(sourceDatabaseContext, TransferMode.COPY)), eq(expectedEntries), trackerCaptor.capture());
    }

    @Test
    void executeGetCrossRefEntry() {
        copyTo = new CopyTo(dialogService, stateManager, preferences.getCopyToPreferences(),
                preferences.getFilePreferences(), importHandler, sourceDatabaseContext, targetDatabaseContext);

        Optional<BibEntry> result = copyTo.getCrossRefEntry(entryWithCrossRef, sourceDatabaseContext);
        assertEquals(Optional.of(referencedEntry), result);
    }

    @Test
    void executeExecuteWithoutCrossRef() {
        selectedEntries.add(entry);
        when(stateManager.getSelectedEntries()).thenReturn((ObservableList<BibEntry>) selectedEntries);
        when(preferences.getCopyToPreferences().getShouldAskForIncludingCrossReferences()).thenReturn(false);

        copyTo = new CopyTo(dialogService, stateManager, preferences.getCopyToPreferences(),
                preferences.getFilePreferences(), importHandler, sourceDatabaseContext, targetDatabaseContext);

        ArgumentCaptor<EntryImportHandlerTracker> trackerCaptor = ArgumentCaptor.forClass(EntryImportHandlerTracker.class);
        copyTo.execute();

        verify(importHandler).importEntriesWithDuplicateCheck(eq(new org.jabref.model.TransferInformation(sourceDatabaseContext, TransferMode.COPY)), eq(selectedEntries), trackerCaptor.capture());
    }

    @Test
    void executeExecuteWithCrossRefAndUserIncludes() {
        selectedEntries.add(entryWithCrossRef);
        when(stateManager.getSelectedEntries()).thenReturn((ObservableList<BibEntry>) selectedEntries);
        when(preferences.getCopyToPreferences().getShouldAskForIncludingCrossReferences()).thenReturn(true);
        when(dialogService.showConfirmationDialogWithOptOutAndWait(anyString(), anyString(), anyString(), anyString(), anyString(), any())).thenReturn(true);

        copyTo = new CopyTo(dialogService, stateManager, preferences.getCopyToPreferences(),
                preferences.getFilePreferences(), importHandler, sourceDatabaseContext, targetDatabaseContext);

        ArgumentCaptor<EntryImportHandlerTracker> trackerCaptor = ArgumentCaptor.forClass(EntryImportHandlerTracker.class);
        copyTo.execute();

        List<BibEntry> expectedEntries = new ArrayList<>(selectedEntries);
        expectedEntries.add(referencedEntry);

        verify(importHandler).importEntriesWithDuplicateCheck(eq(new org.jabref.model.TransferInformation(sourceDatabaseContext, TransferMode.COPY)), eq(expectedEntries), trackerCaptor.capture());
    }

    @Test
    void executeWithCrossRefAndUserExcludes() {
        selectedEntries.add(entryWithCrossRef);
        when(stateManager.getSelectedEntries()).thenReturn((ObservableList<BibEntry>) selectedEntries);
        when(preferences.getCopyToPreferences().getShouldAskForIncludingCrossReferences()).thenReturn(true);
        when(dialogService.showConfirmationDialogWithOptOutAndWait(anyString(), anyString(), anyString(), anyString(), anyString(), any())).thenReturn(false);

        copyTo = new CopyTo(dialogService, stateManager, preferences.getCopyToPreferences(),
                preferences.getFilePreferences(), importHandler, sourceDatabaseContext, targetDatabaseContext);

        ArgumentCaptor<EntryImportHandlerTracker> trackerCaptor = ArgumentCaptor.forClass(EntryImportHandlerTracker.class);
        copyTo.execute();

        verify(importHandler).importEntriesWithDuplicateCheck(eq(new org.jabref.model.TransferInformation(sourceDatabaseContext, TransferMode.COPY)), eq(selectedEntries), trackerCaptor.capture());
    }
}
