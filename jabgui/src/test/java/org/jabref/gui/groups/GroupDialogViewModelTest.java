package org.jabref.gui.groups;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import javafx.collections.FXCollections;
import javafx.scene.control.ButtonType;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.FilePreferences;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.AbstractGroup;
import org.jabref.model.groups.AutomaticDateGroup;
import org.jabref.model.groups.AutomaticPersonsGroup;
import org.jabref.model.groups.DateGranularity;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.SearchGroup;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.util.DummyFileUpdateMonitor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GroupDialogViewModelTest {

    private GroupDialogViewModel viewModel;
    private Path temporaryFolder;
    private BibDatabaseContext bibDatabaseContext;
    private final MetaData metaData = mock(MetaData.class);
    private final StateManager stateManager = mock(StateManager.class);
    private final GroupsPreferences groupsPreferences = mock(GroupsPreferences.class);
    private final DialogService dialogService = mock(DialogService.class);
    private final AbstractGroup group = mock(AbstractGroup.class);
    private final GuiPreferences preferences = mock(GuiPreferences.class);

    @BeforeEach
    void setUp(@TempDir Path temporaryFolder) {
        this.temporaryFolder = temporaryFolder;
        bibDatabaseContext = new BibDatabaseContext(new BibDatabase(), metaData);

        when(group.getName()).thenReturn("Group");

        when(preferences.getBibEntryPreferences()).thenReturn(mock(BibEntryPreferences.class));
        when(preferences.getBibEntryPreferences().getKeywordSeparator()).thenReturn(',');
        when(preferences.getFilePreferences()).thenReturn(mock(FilePreferences.class));
        when(preferences.getFilePreferences().getUserAndHost()).thenReturn("MockedUser-mockedhost");
        when(preferences.getGroupsPreferences()).thenReturn(groupsPreferences);
        when(groupsPreferences.getDefaultHierarchicalContext()).thenReturn(GroupHierarchyType.INDEPENDENT);
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.emptyObservableList());

        viewModel = new GroupDialogViewModel(dialogService, bibDatabaseContext, preferences, group, null, new DummyFileUpdateMonitor(), stateManager);
    }

    @Test
    void validateExistingAbsolutePath() throws IOException {
        Path anAuxFile = temporaryFolder.resolve("auxfile.aux").toAbsolutePath();

        Files.createFile(anAuxFile);
        when(metaData.getLatexFileDirectory(any(String.class))).thenReturn(Optional.of(temporaryFolder));

        viewModel.texGroupFilePathProperty().setValue(anAuxFile.toString());
        assertTrue(viewModel.texGroupFilePathValidationStatus().isValid());
    }

    @Test
    void validateNonExistingAbsolutePath() {
        Path notAnAuxFile = temporaryFolder.resolve("notanauxfile.aux").toAbsolutePath();
        viewModel.texGroupFilePathProperty().setValue(notAnAuxFile.toString());
        assertFalse(viewModel.texGroupFilePathValidationStatus().isValid());
    }

    @Test
    void validateExistingRelativePath() throws IOException {
        Path anAuxFile = Path.of("auxfile.aux");

        // The file needs to exist
        Files.createFile(temporaryFolder.resolve(anAuxFile));
        when(metaData.getLatexFileDirectory(any(String.class))).thenReturn(Optional.of(temporaryFolder));

        viewModel.texGroupFilePathProperty().setValue(anAuxFile.toString());
        assertTrue(viewModel.texGroupFilePathValidationStatus().isValid());
    }

    @Test
    void hierarchicalContextFromGroup() {
        GroupHierarchyType groupHierarchyType = GroupHierarchyType.INCLUDING;
        when(group.getHierarchicalContext()).thenReturn(groupHierarchyType);
        viewModel = new GroupDialogViewModel(dialogService, bibDatabaseContext, preferences, group, null, new DummyFileUpdateMonitor(), stateManager);

        assertEquals(groupHierarchyType, viewModel.groupHierarchySelectedProperty().getValue());
    }

    @Test
    void defaultHierarchicalContext() {
        GroupHierarchyType defaultHierarchicalContext = GroupHierarchyType.REFINING;
        when(preferences.getGroupsPreferences().getDefaultHierarchicalContext()).thenReturn(defaultHierarchicalContext);
        viewModel = new GroupDialogViewModel(dialogService, bibDatabaseContext, preferences, null, null, new DummyFileUpdateMonitor(), stateManager);

        assertEquals(defaultHierarchicalContext, viewModel.groupHierarchySelectedProperty().getValue());
    }

    @Test
    void includeSelectedEntriesDefaultsToPreferenceWhenEntriesAreSelected() {
        BibEntry entry = new BibEntry();
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList(entry));
        when(groupsPreferences.shouldAutoIncludeSelectedEntries()).thenReturn(true);

        viewModel = new GroupDialogViewModel(dialogService, bibDatabaseContext, preferences, null, null, new DummyFileUpdateMonitor(), stateManager);

        assertTrue(viewModel.explicitIncludeSelectedProperty().get());
        assertTrue(viewModel.selectedEntriesAvailableProperty().get());
    }

    @Test
    void includeSelectedEntriesIsDisabledWhenEditingAGroup() {
        BibEntry entry = new BibEntry();
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList(entry));
        when(groupsPreferences.shouldAutoIncludeSelectedEntries()).thenReturn(true);

        viewModel = new GroupDialogViewModel(dialogService, bibDatabaseContext, preferences, group, null, new DummyFileUpdateMonitor(), stateManager);

        assertTrue(viewModel.editingGroupProperty().get());
        assertFalse(viewModel.explicitIncludeSelectedProperty().get());
    }

    @Test
    void explicitGroupCanIncludeSelectedEntries() {
        BibEntry firstEntry = new BibEntry();
        BibEntry secondEntry = new BibEntry();
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList(firstEntry, secondEntry));

        viewModel = new GroupDialogViewModel(dialogService, bibDatabaseContext, preferences, null, null, new DummyFileUpdateMonitor(), stateManager);
        viewModel.nameProperty().set("Selected entries group");
        viewModel.explicitIncludeSelectedProperty().set(true);

        AbstractGroup resultingGroup = viewModel.resultConverter(ButtonType.OK);

        assertInstanceOf(ExplicitGroup.class, resultingGroup);
        assertTrue(resultingGroup.containsAll(List.of(firstEntry, secondEntry)));
    }

    // [utest->req~groups.search-save.single-query~1]
    @Test
    void savingSearchGroupReturnsItsDefinitionWithoutQueryingTheLibrary() {
        viewModel = new GroupDialogViewModel(dialogService, bibDatabaseContext, preferences, null, null, new DummyFileUpdateMonitor(), stateManager);
        viewModel.nameProperty().set("Recent");
        viewModel.typeExplicitProperty().set(false);
        viewModel.typeSearchProperty().set(true);
        viewModel.searchGroupSearchTermProperty().set("year=2025");

        SearchGroup savedGroup = assertInstanceOf(SearchGroup.class, viewModel.resultConverter(ButtonType.OK));
        assertEquals("year=2025", savedGroup.getSearchExpression());
        verify(stateManager, never()).getSearchContext(any());
    }

    @Test
    void changingAnExistingGroupToADateGroupUsesTheDateDefaults() {
        AbstractGroup personsGroup = new AutomaticPersonsGroup("Group", GroupHierarchyType.INDEPENDENT, StandardField.AUTHOR);
        viewModel = new GroupDialogViewModel(dialogService, bibDatabaseContext, preferences, personsGroup, null, new DummyFileUpdateMonitor(), stateManager);
        viewModel.typeAutoProperty().set(false);
        viewModel.dateRadioButtonSelectedProperty().set(true);

        assertEquals(new AutomaticDateGroup("Group", GroupHierarchyType.INDEPENDENT, StandardField.DATE, DateGranularity.YEAR),
                viewModel.resultConverter(ButtonType.OK));
    }
}
