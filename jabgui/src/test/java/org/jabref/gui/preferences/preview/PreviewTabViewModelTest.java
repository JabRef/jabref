package org.jabref.gui.preferences.preview;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javafx.beans.property.ListProperty;
import javafx.collections.ObservableList;
import javafx.scene.control.ListView;
import javafx.scene.control.MultipleSelectionModel;
import javafx.scene.control.SelectionMode;
import javafx.scene.input.Dragboard;

import org.jabref.gui.DialogService;
import org.jabref.gui.DragAndDropDataFormats;
import org.jabref.gui.StateManager;
import org.jabref.gui.preview.PreviewPreferences;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.gui.util.CustomLocalDragboard;
import org.jabref.logic.citationstyle.CSLStyleLoader;
import org.jabref.logic.citationstyle.CSLStyleUtils;
import org.jabref.logic.citationstyle.CitationStyle;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.layout.LayoutFormatterPreferences;
import org.jabref.logic.layout.format.NameFormatterPreferences;
import org.jabref.logic.preview.BstPreviewLayout;
import org.jabref.logic.preview.CitationStylePreviewLayout;
import org.jabref.logic.preview.CustomizedPreviewStyle;
import org.jabref.logic.preview.PreviewLayout;
import org.jabref.logic.preview.TextBasedPreviewLayout;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntryTypesManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PreviewTabViewModelTest extends JavaFxTest {

    private static final CitationStyle IEEE = CSLStyleUtils.createCitationStyleFromFile(CSLStyleLoader.DEFAULT_STYLE).orElseThrow();

    private DialogService dialogService;
    private LayoutFormatterPreferences layoutFormatterPreferences;
    private StateManager stateManager;
    private JournalAbbreviationRepository abbreviationRepository;
    private TaskExecutor taskExecutor;
    private BibEntryTypesManager bibEntryTypesManager;

    private final String ID1 = "id1";
    private final String ID2 = "id2";
    private final String ID3 = "id3";
    private final String NAME1 = "name1";
    private final String NAME2 = "name2";
    private final String NAME3 = "name3";
    private final String TEXT1 = "<b>text1</b>";
    private final String TEXT2 = "<b>text2</b>";
    private final String TEXT3 = "<b>text3</b>";

    @BeforeEach
    void setUp() {
        dialogService = Mockito.mock(DialogService.class);
        layoutFormatterPreferences = Mockito.mock(LayoutFormatterPreferences.class);
        when(layoutFormatterPreferences.getNameFormatterPreferences()).thenReturn(NameFormatterPreferences.getDefault());
        stateManager = Mockito.mock(StateManager.class);
        when(stateManager.getLocalDragboard()).thenReturn(new CustomLocalDragboard());
        abbreviationRepository = Mockito.mock(JournalAbbreviationRepository.class);
        taskExecutor = Mockito.mock(TaskExecutor.class);
        bibEntryTypesManager = Mockito.mock(BibEntryTypesManager.class);
    }

    private CitationStylePreviewLayout ieeeLayout() {
        return new CitationStylePreviewLayout(IEEE, bibEntryTypesManager);
    }

    private PreviewTabViewModel viewModelWith(PreviewPreferences previewPreferences) {
        return new PreviewTabViewModel(dialogService, previewPreferences, layoutFormatterPreferences,
                taskExecutor, stateManager, abbreviationRepository, bibEntryTypesManager);
    }

    private MultipleSelectionModel<PreviewLayout> selectionModelWith(ObservableList<PreviewLayout> items) {
        return new ListView<>(items).getSelectionModel();
    }

    private PreviewTabViewModel setUpViewModel() {
        PreviewPreferences previewPreferences = new PreviewPreferences(
                List.of(), 0, List.of(), false, false, 0, List.of(), false);
        PreviewTabViewModel viewModel = viewModelWith(previewPreferences);
        viewModel.setValues();
        return viewModel;
    }

    @Test
    void setValuesLoadsCustomizedStylesIntoCustomizedList() {
        PreviewPreferences previewPreferences = new PreviewPreferences(
                List.of(),
                0,
                // populate customizedListProperty
                List.of(
                        new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                        new CustomizedPreviewStyle(ID2, NAME2, TEXT2),
                        new CustomizedPreviewStyle(ID3, NAME3, TEXT3)),
                false,
                false,
                0,
                List.of(),
                false
        );
        PreviewTabViewModel viewModel = viewModelWith(previewPreferences);
        viewModel.setValues();

        // check contents of customizedListProperty
        ListProperty<PreviewLayout> customizedListProperty = viewModel.customizedListProperty();
        assertEquals(3, viewModel.customizedListProperty().size());
        assertInstanceOf(TextBasedPreviewLayout.class, customizedListProperty.getValue().getFirst());
        TextBasedPreviewLayout customizedPreviewStyle = (TextBasedPreviewLayout) customizedListProperty.getValue().getFirst();
        assertEquals(ID1, customizedPreviewStyle.getId());
        customizedPreviewStyle = (TextBasedPreviewLayout) customizedListProperty.getValue().get(1);
        assertEquals(NAME2, customizedPreviewStyle.getName());
        customizedPreviewStyle = (TextBasedPreviewLayout) customizedListProperty.getValue().get(2);
        assertEquals(TEXT3, customizedPreviewStyle.getText());
    }

    @Test
    void setValuesLoadsChosenStylesIntoChosenList() {
        PreviewPreferences previewPreferences = new PreviewPreferences(
                // populate chosenListProperty
                List.of(ieeeLayout()),
                0,
                List.of(),
                false,
                false,
                0,
                List.of(),
                false
        );
        PreviewTabViewModel viewModel = viewModelWith(previewPreferences);
        viewModel.setValues();

        ListProperty<PreviewLayout> chosenListProperty = viewModel.chosenListProperty();
        assertEquals(1, chosenListProperty.size());
        assertInstanceOf(CitationStylePreviewLayout.class, chosenListProperty.getValue().getFirst());
        CitationStylePreviewLayout citationStylePreviewLayout1 = (CitationStylePreviewLayout) chosenListProperty.getValue().getFirst();
        assertSame(IEEE, citationStylePreviewLayout1.citationStyle());
    }

    @Test
    void storeSettingsPersistsAllCustomizedStyles() {
        PreviewPreferences previewPreferences = new PreviewPreferences(
                List.of(), 0, List.of(), false, false, 0, List.of(), false);
        PreviewTabViewModel viewModel = viewModelWith(previewPreferences);
        viewModel.setValues();

        TextBasedPreviewLayout style1 = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle("id1", "name1", "<b>text1</b>"),
                layoutFormatterPreferences, abbreviationRepository);
        TextBasedPreviewLayout style2 = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle("id2", "name2", "<b>text2</b>"),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(style1);
        viewModel.chosenListProperty().add(style2);

        viewModel.storeSettings();

        List<CustomizedPreviewStyle> stored = previewPreferences.getCustomizedPreviewStyles();
        assertEquals(2, stored.size());
        assertEquals("id1", stored.getFirst().id());
        assertEquals("name1", stored.getFirst().name());
        assertEquals("<b>text1</b>", stored.getFirst().text());
        assertEquals("id2", stored.get(1).id());
        assertEquals("name2", stored.get(1).name());
        assertEquals("<b>text2</b>", stored.get(1).text());
    }

    @Test
    void renameAndEditUnderSameId() {
        PreviewPreferences previewPreferences = new PreviewPreferences(
                List.of(),
                0,
                List.of(new CustomizedPreviewStyle("id1", "name", "<b>originalText</b>")),
                false,
                false,
                0,
                List.of(),
                false
        );
        PreviewTabViewModel viewModel = viewModelWith(previewPreferences);
        viewModel.setValues();
        assertInstanceOf(TextBasedPreviewLayout.class, viewModel.customizedListProperty().getFirst());
        TextBasedPreviewLayout style = (TextBasedPreviewLayout) viewModel.customizedListProperty().getFirst();

        style.setName("renamed");
        style.setText("<b>editedText</b>");

        viewModel.storeSettings();

        List<CustomizedPreviewStyle> stored = previewPreferences.getCustomizedPreviewStyles();
        assertEquals(1, stored.size());
        assertEquals("id1", stored.getFirst().id());
        assertEquals("renamed", stored.getFirst().name());
        assertEquals("<b>editedText</b>", stored.getFirst().text());
    }

    @Test
    void storeSettingsEmptyChosenListDefaultsToExistingCustomizedStyle() {
        PreviewPreferences previewPreferences = new PreviewPreferences(
                List.of(),
                0,
                List.of(new CustomizedPreviewStyle("id1", "existingName", "<b>text1</b>")),
                false,
                false,
                0,
                List.of(),
                false
        );
        PreviewTabViewModel viewModel = viewModelWith(previewPreferences);
        viewModel.setValues();

        TextBasedPreviewLayout style = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle("id1", "existingName", "<b>text</b>"),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(style);
        // chosenListProperty deliberately left empty, code defaults to looking at customized list

        viewModel.storeSettings();

        ListProperty<PreviewLayout> chosenListProperty = viewModel.chosenListProperty();
        assertEquals(1, chosenListProperty.size());
        assertInstanceOf(TextBasedPreviewLayout.class, viewModel.chosenListProperty().getFirst());
        TextBasedPreviewLayout customLayout = (TextBasedPreviewLayout) chosenListProperty.getFirst();

        assertEquals("id1", customLayout.getId());
        assertEquals("existingName", customLayout.getName());
        assertEquals("<b>text1</b>", customLayout.getText());
    }

    @Test
    void storeSettingsEmptyListsCreatesDefault() {
        PreviewTabViewModel viewModel = setUpViewModel();

        viewModel.storeSettings();

        assertEquals(1, viewModel.chosenListProperty().size());
        PreviewLayout defaultPreviewLayout = viewModel.chosenListProperty().getFirst();
        assertInstanceOf(TextBasedPreviewLayout.class, defaultPreviewLayout);
        TextBasedPreviewLayout textBasedPreviewLayout = (TextBasedPreviewLayout) defaultPreviewLayout;
        assertEquals(CustomizedPreviewStyle.createDefault(), textBasedPreviewLayout.toStyle());
    }

    @Test
    void addToChosenMovesStyleFromSourceListToChosenList() {
        // set up view model
        PreviewTabViewModel viewModel = setUpViewModel();

        // adds layout to CSL List
        CitationStylePreviewLayout cslLayout = ieeeLayout();
        viewModel.cslListProperty().add(cslLayout);

        // simulate user 'selecting' CSL list
        MultipleSelectionModel<PreviewLayout> selectionModel = selectionModelWith(viewModel.cslListProperty());
        selectionModel.select(cslLayout);
        viewModel.availableSelectionModelProperty().setValue(selectionModel);

        // simulate moving layout to 'selected' chosen list
        viewModel.addToChosen();

        // movement validation
        assertFalse(viewModel.cslListProperty().contains(cslLayout));
        assertEquals(cslLayout, viewModel.chosenListProperty().getFirst());
        assertEquals(1, viewModel.chosenListProperty().size());

        // data validation
        PreviewLayout previewLayout = viewModel.chosenListProperty().getFirst();
        assertInstanceOf(CitationStylePreviewLayout.class, previewLayout);
        CitationStylePreviewLayout citationStylePreviewLayout = (CitationStylePreviewLayout) previewLayout;
        assertSame(IEEE, citationStylePreviewLayout.citationStyle());
    }

    @Test
    void removeFromChosenMoveTextBasedLayoutToCustomizedList() {
        // set up view model
        PreviewTabViewModel viewModel = setUpViewModel();

        // adds layout to chosen List
        TextBasedPreviewLayout textBasedPreviewLayout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.chosenListProperty().add(textBasedPreviewLayout);

        // adds layout to CSL List
        CitationStylePreviewLayout cslLayout = ieeeLayout();
        viewModel.chosenListProperty().add(cslLayout);

        // simulate user 'selecting' from Chosen list
        MultipleSelectionModel<PreviewLayout> selectionModel = selectionModelWith(viewModel.chosenListProperty());
        selectionModel.select(textBasedPreviewLayout);
        viewModel.chosenSelectionModelProperty().setValue(selectionModel);

        // simulate moving layout from 'selected' chosen list to csl/customized list
        viewModel.removeFromChosen();

        // simulate user 'selecting' CSL list
        selectionModel = selectionModelWith(viewModel.chosenListProperty());
        selectionModel.select(cslLayout);
        viewModel.chosenSelectionModelProperty().setValue(selectionModel);

        // simulate moving layout from 'selected' chosen list to csl/customized list
        viewModel.removeFromChosen();

        assertFalse(viewModel.chosenListProperty().contains(textBasedPreviewLayout));
        assertFalse(viewModel.chosenListProperty().contains(cslLayout));
        assertTrue(viewModel.customizedListProperty().contains(textBasedPreviewLayout));
        assertTrue(viewModel.cslListProperty().contains(cslLayout));
    }

    @Test
    void dragDroppedFromCslOntoCustomizedListIsIgnored() {
        PreviewTabViewModel viewModel = setUpViewModel();
        CitationStylePreviewLayout cslLayout = ieeeLayout();
        viewModel.cslListProperty().add(cslLayout);
        MultipleSelectionModel<PreviewLayout> selectionModel = selectionModelWith(viewModel.cslListProperty());
        selectionModel.select(cslLayout);
        viewModel.availableSelectionModelProperty().setValue(selectionModel);

        Dragboard dragboard = Mockito.mock(Dragboard.class);
        when(dragboard.hasContent(DragAndDropDataFormats.PREVIEWLAYOUTS)).thenReturn(true);
        viewModel.dragDetected(viewModel.cslListProperty(), viewModel.availableSelectionModelProperty(), List.of(cslLayout), dragboard);
        boolean success = viewModel.dragDropped(viewModel.customizedListProperty(), dragboard);

        assertFalse(success);
        assertEquals(List.of(cslLayout), viewModel.cslListProperty());
        assertTrue(viewModel.customizedListProperty().isEmpty());
    }

    @Test
    void dragDroppedFromChosenOnlyAcceptedByListOfItsType(@TempDir Path tempDir) throws IOException {
        PreviewTabViewModel viewModel = setUpViewModel();
        BstPreviewLayout bstLayout = new BstPreviewLayout(Files.writeString(tempDir.resolve("style.bst"), "READ"));
        viewModel.chosenListProperty().add(bstLayout);
        MultipleSelectionModel<PreviewLayout> selectionModel = selectionModelWith(viewModel.chosenListProperty());
        selectionModel.select(bstLayout);
        viewModel.chosenSelectionModelProperty().setValue(selectionModel);

        Dragboard dragboard = Mockito.mock(Dragboard.class);
        when(dragboard.hasContent(DragAndDropDataFormats.PREVIEWLAYOUTS)).thenReturn(true);
        viewModel.dragDetected(viewModel.chosenListProperty(), viewModel.chosenSelectionModelProperty(), List.of(bstLayout), dragboard);

        assertFalse(viewModel.dragDropped(viewModel.cslListProperty(), dragboard));
        assertFalse(viewModel.dragDropped(viewModel.customizedListProperty(), dragboard));
        assertEquals(List.of(bstLayout), viewModel.chosenListProperty());

        assertTrue(viewModel.dragDropped(viewModel.bstListProperty(), dragboard));
        assertEquals(List.of(bstLayout), viewModel.bstListProperty());
        assertTrue(viewModel.chosenListProperty().isEmpty());
        assertTrue(viewModel.cslListProperty().isEmpty());
    }

    @Test
    void dragDroppedMovesLayoutFromCslToChosen() {
        // set up view model
        PreviewTabViewModel viewModel = setUpViewModel();

        // adds layout to CSL List
        CitationStylePreviewLayout cslLayout = ieeeLayout();
        viewModel.cslListProperty().add(cslLayout);

        // simulate user 'selecting' Csl list
        MultipleSelectionModel<PreviewLayout> selectionModel = selectionModelWith(viewModel.cslListProperty());
        selectionModel.select(cslLayout);
        viewModel.availableSelectionModelProperty().setValue(selectionModel);

        // simulate drag and drop layout from csl list to 'selected' chosen list
        Dragboard dragboard = Mockito.mock(Dragboard.class);
        when(dragboard.hasContent(DragAndDropDataFormats.PREVIEWLAYOUTS)).thenReturn(true);
        viewModel.dragDetected(viewModel.cslListProperty(), viewModel.availableSelectionModelProperty(), List.of(cslLayout), dragboard);
        boolean success = viewModel.dragDropped(viewModel.chosenListProperty(), dragboard);

        assertTrue(success);
        assertFalse(viewModel.cslListProperty().contains(cslLayout));
        assertEquals(cslLayout, viewModel.chosenListProperty().getFirst());
    }

    @Test
    void dragDroppedIntoSameCustomizedListIsIgnored() {
        // set up view model
        PreviewTabViewModel viewModel = setUpViewModel();

        // adds layout to customized List
        TextBasedPreviewLayout textBasedPreviewLayout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(textBasedPreviewLayout);

        // simulate user 'selecting' from Customized list
        MultipleSelectionModel<PreviewLayout> selectionModel = selectionModelWith(viewModel.customizedListProperty());
        selectionModel.select(textBasedPreviewLayout);
        viewModel.availableSelectionModelProperty().setValue(selectionModel);

        // simulate drag & drop layout from Customized list to itself. Prevents redundant action of add/drag to same list
        Dragboard dragboard = Mockito.mock(Dragboard.class);
        when(dragboard.hasContent(DragAndDropDataFormats.PREVIEWLAYOUTS)).thenReturn(true);
        viewModel.dragDetected(viewModel.customizedListProperty(), viewModel.availableSelectionModelProperty(), List.of(textBasedPreviewLayout), dragboard);
        boolean success = viewModel.dragDropped(viewModel.customizedListProperty(), dragboard);

        assertFalse(success);
        assertTrue(viewModel.customizedListProperty().contains(textBasedPreviewLayout));
        assertEquals(1, viewModel.customizedListProperty().size());
    }

    @Test
    void dragDroppedIntoSameCSLListIsIgnored() {
        // set up view model
        PreviewTabViewModel viewModel = setUpViewModel();

        // adds layout to CSL List
        CitationStylePreviewLayout cslLayout = ieeeLayout();
        viewModel.cslListProperty().add(cslLayout);

        // simulate user 'selecting' CSL list
        MultipleSelectionModel<PreviewLayout> selectionModel = selectionModelWith(viewModel.cslListProperty());
        selectionModel.select(cslLayout);
        viewModel.availableSelectionModelProperty().setValue(selectionModel);

        // simulate drag & drop layout from csl list to itself. Prevents redundant action of add/drag to same list
        Dragboard dragboard = Mockito.mock(Dragboard.class);
        when(dragboard.hasContent(DragAndDropDataFormats.PREVIEWLAYOUTS)).thenReturn(true);
        viewModel.dragDetected(viewModel.cslListProperty(), viewModel.availableSelectionModelProperty(), List.of(cslLayout), dragboard);
        boolean success = viewModel.dragDropped(viewModel.cslListProperty(), dragboard);

        assertFalse(success);
        assertTrue(viewModel.cslListProperty().contains(cslLayout));
        assertEquals(1, viewModel.cslListProperty().size());
    }

    @Test
    void resetDefaultLayoutRestoresDefaultTemplateText() {
        PreviewTabViewModel viewModel = setUpViewModel();

        TextBasedPreviewLayout textBasedPreviewLayout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.setPreviewLayout(textBasedPreviewLayout);
        viewModel.resetDefaultLayout();     // resets the given layout to default

        assertEquals(TextBasedPreviewLayout.DEFAULT.replace("__NEWLINE__", "\n"), textBasedPreviewLayout.getText());
        assertEquals(textBasedPreviewLayout, viewModel.selectedLayoutProperty().getValue());
    }

    @Test
    void addCustomizedStyleCreatesAndSelectsNewDefaultStyle() {
        PreviewTabViewModel viewModel = setUpViewModel();
        assertEquals(0, viewModel.customizedListProperty().size());

        viewModel.addCustomizedStyle(); // Adds a newly generated custom style to customized list

        assertEquals(1, viewModel.customizedListProperty().size());
        PreviewLayout layout = viewModel.customizedListProperty().getLast();
        assertInstanceOf(TextBasedPreviewLayout.class, layout);
        assertEquals(TextBasedPreviewLayout.DEFAULT.replace("__NEWLINE__", "\n"), layout.getText());
        assertEquals(layout, viewModel.selectedLayoutProperty().getValue());
    }

    @Test
    void addCustomizedStyleWithoutNameNumbersDefaultNames() {
        PreviewTabViewModel viewModel = setUpViewModel();

        viewModel.addCustomizedStyle();
        viewModel.addCustomizedStyle();

        assertEquals(List.of(Localization.lang("Customized preview style"), Localization.lang("Customized preview style %0", "1")),
                viewModel.customizedListProperty().stream().map(PreviewLayout::getDisplayName).toList());
    }

    @Test
    void addCustomizedStyleRejectsNameTakenIgnoringCase() {
        PreviewTabViewModel viewModel = setUpViewModel();
        viewModel.newCustomizedStyleNameProperty().setValue("My Style");
        viewModel.addCustomizedStyle();

        viewModel.newCustomizedStyleNameProperty().setValue("my style");
        viewModel.addCustomizedStyle();

        assertEquals(1, viewModel.customizedListProperty().size());
        verify(dialogService).showWarningDialogAndWait(Localization.lang("Error"), Localization.lang("A style with this name already exists."));
    }

    @Test
    void renameStyleDoesNotClashWithOwnName() {
        PreviewTabViewModel viewModel = setUpViewModel();
        TextBasedPreviewLayout layout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(layout);

        viewModel.renameStyle("Name1", layout);

        assertEquals("Name1", layout.getDisplayName());
        verify(dialogService, never()).showWarningDialogAndWait(Localization.lang("Error"), Localization.lang("A style with this name already exists."));
    }

    @Test
    void renameStyleToBlankKeepsOwnDefaultName() {
        PreviewTabViewModel viewModel = setUpViewModel();
        String defaultName = Localization.lang("Customized preview style");
        TextBasedPreviewLayout layout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, defaultName, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(layout);

        viewModel.renameStyle(" ", layout);

        assertEquals(defaultName, layout.getDisplayName());
    }

    @Test
    void removeStyleRemovesSelectedTextBasedStyle() {
        PreviewTabViewModel viewModel = setUpViewModel();

        // add new custom layout
        TextBasedPreviewLayout textBasedPreviewLayout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(textBasedPreviewLayout);

        // select newly added layout
        MultipleSelectionModel<PreviewLayout> selectionModel = selectionModelWith(viewModel.customizedListProperty());
        selectionModel.select(textBasedPreviewLayout);
        viewModel.availableSelectionModelProperty().setValue(selectionModel);
        assertEquals(1, viewModel.customizedListProperty().size());

        viewModel.removeStyle(textBasedPreviewLayout);

        assertEquals(0, viewModel.customizedListProperty().size());
        assertFalse(viewModel.customizedListProperty().contains(textBasedPreviewLayout));
    }

    @Test
    void removeStyleIgnoresNonTextBasedSelection() {
        PreviewTabViewModel viewModel = setUpViewModel();

        // adds layout to CSL List
        CitationStylePreviewLayout cslLayout = ieeeLayout();
        viewModel.cslListProperty().add(cslLayout);
        assertTrue(viewModel.cslListProperty().contains(cslLayout));

        // select csl layout
        MultipleSelectionModel<PreviewLayout> selectionModel = selectionModelWith(viewModel.cslListProperty());
        selectionModel.select(cslLayout);
        viewModel.availableSelectionModelProperty().setValue(selectionModel);

        viewModel.removeStyle(cslLayout);  // not removed, style is not a custom layout (TextBasedPreviewLayout)

        assertTrue(viewModel.cslListProperty().contains(cslLayout));
        assertEquals(cslLayout, viewModel.availableSelectionModelProperty().getValue().getSelectedItem());
    }

    @Test
    void removeStyleInputRemovesSelectedTextBasedStyle() {
        PreviewTabViewModel viewModel = setUpViewModel();

        // add new custom layout
        TextBasedPreviewLayout textBasedPreviewLayout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(textBasedPreviewLayout);
        assertEquals(1, viewModel.customizedListProperty().size());

        viewModel.removeStyle(textBasedPreviewLayout);

        assertEquals(0, viewModel.customizedListProperty().size());
        assertFalse(viewModel.customizedListProperty().contains(textBasedPreviewLayout));
    }

    @Test
    void renameStyleSuccess() {
        PreviewTabViewModel viewModel = setUpViewModel();

        // add new custom layout
        TextBasedPreviewLayout textBasedPreviewLayout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(textBasedPreviewLayout);
        viewModel.setPreviewLayout(textBasedPreviewLayout);

        viewModel.renameStyle(NAME2, textBasedPreviewLayout);

        assertEquals(ID1, textBasedPreviewLayout.getId());
        assertEquals(NAME2, textBasedPreviewLayout.getDisplayName());
        assertEquals(TEXT1, textBasedPreviewLayout.getText());
    }

    @Test
    void renameStyleFailsOnDuplicateNameInCustomizedList() {
        PreviewTabViewModel viewModel = setUpViewModel();

        // add new custom layout
        TextBasedPreviewLayout existing = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        TextBasedPreviewLayout textBasedPreviewLayout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID2, NAME2, TEXT2),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().addAll(existing, textBasedPreviewLayout);
        viewModel.setPreviewLayout(textBasedPreviewLayout);

        viewModel.renameStyle(NAME1, textBasedPreviewLayout);   // can't rename to existing name

        assertEquals(ID2, textBasedPreviewLayout.getId());
        assertEquals(NAME2, textBasedPreviewLayout.getDisplayName());
        assertEquals(TEXT2, textBasedPreviewLayout.getText());
    }

    @Test
    void renameStyleFailsOnDuplicateNameInChosenList() {
        PreviewTabViewModel viewModel = setUpViewModel();

        TextBasedPreviewLayout chosenLayout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.chosenListProperty().add(chosenLayout);

        TextBasedPreviewLayout layoutBeingRenamed = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID2, NAME2, TEXT2),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(layoutBeingRenamed);
        viewModel.setPreviewLayout(layoutBeingRenamed);

        viewModel.renameStyle(NAME1, layoutBeingRenamed);

        assertEquals(ID2, layoutBeingRenamed.getId());
        assertEquals(NAME2, layoutBeingRenamed.getDisplayName());
        assertEquals(TEXT2, layoutBeingRenamed.getText());
    }

    @Test
    void renameStyleFailsOnDuplicateNameInCslList() {
        PreviewTabViewModel viewModel = setUpViewModel();

        // adds layout to CSL List
        CitationStylePreviewLayout cslLayout = ieeeLayout();
        viewModel.cslListProperty().add(cslLayout);
        assertTrue(viewModel.cslListProperty().contains(cslLayout));

        TextBasedPreviewLayout layoutBeingRenamed = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID2, NAME2, TEXT2),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(layoutBeingRenamed);
        viewModel.setPreviewLayout(layoutBeingRenamed);

        viewModel.renameStyle(IEEE.getTitle(), layoutBeingRenamed);

        assertEquals(ID2, layoutBeingRenamed.getId());
        assertEquals(NAME2, layoutBeingRenamed.getDisplayName());
        assertEquals(TEXT2, layoutBeingRenamed.getText());
    }

    @Test
    void renameStyleToBlankNameUsesNextDefaultName() {
        PreviewTabViewModel viewModel = setUpViewModel();

        TextBasedPreviewLayout textBasedPreviewLayout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1),
                layoutFormatterPreferences, abbreviationRepository);
        viewModel.customizedListProperty().add(textBasedPreviewLayout);
        viewModel.setPreviewLayout(textBasedPreviewLayout);

        viewModel.renameStyle("   ", textBasedPreviewLayout);

        assertEquals(ID1, textBasedPreviewLayout.getId());
        assertEquals(Localization.lang("Customized preview style"), textBasedPreviewLayout.getDisplayName());
        assertEquals(TEXT1, textBasedPreviewLayout.getText());
    }

    @Test
    void setValuesSkipsBstLayoutAlreadyChosen(@TempDir Path tempDir) throws IOException {
        Path bstPath = Files.writeString(tempDir.resolve("style.bst"), "READ");
        PreviewPreferences previewPreferences = new PreviewPreferences(
                List.of(new BstPreviewLayout(bstPath)), 0, List.of(), false, false, 0, List.of(bstPath), false);
        PreviewTabViewModel viewModel = viewModelWith(previewPreferences);
        viewModel.setValues();

        assertEquals(1, viewModel.chosenListProperty().size());
        assertTrue(viewModel.bstListProperty().isEmpty());
    }

    @Test
    void setValuesListsUnchosenBstLayoutInBstList(@TempDir Path tempDir) throws IOException {
        Path bstPath = Files.writeString(tempDir.resolve("style.bst"), "READ");
        PreviewPreferences previewPreferences = new PreviewPreferences(
                List.of(), 0, List.of(), false, false, 0, List.of(bstPath), false);
        PreviewTabViewModel viewModel = viewModelWith(previewPreferences);

        viewModel.setValues();

        assertEquals(0, viewModel.chosenListProperty().size());
        assertEquals(List.of(bstPath), viewModel.bstListProperty().stream()
                                                .map(layout -> ((BstPreviewLayout) layout).getFilePath())
                                                .toList());
        assertTrue(viewModel.cslListProperty().isEmpty());
        assertTrue(viewModel.customizedListProperty().isEmpty());
    }

    @Test
    void addBstStyleAddsToBstListAndSelectsIt(@TempDir Path tempDir) throws IOException {
        Path bstPath = Files.writeString(tempDir.resolve("style.bst"), "READ");
        PreviewTabViewModel viewModel = setUpViewModel();
        viewModel.availableSelectionModelProperty().setValue(selectionModelWith(viewModel.bstListProperty()));

        viewModel.addBstStyle(bstPath);

        PreviewLayout added = viewModel.bstListProperty().getFirst();
        assertInstanceOf(BstPreviewLayout.class, added);
        assertSame(added, viewModel.availableSelectionModelProperty().getValue().getSelectedItem());
        assertSame(viewModel.bstListProperty(), viewModel.destinationFor(added));
        assertTrue(viewModel.chosenListProperty().isEmpty());
        assertTrue(viewModel.cslListProperty().isEmpty());
        assertTrue(viewModel.customizedListProperty().isEmpty());
    }

    @Test
    void removeStyleRemovesBstStyleAndItsPath(@TempDir Path tempDir) throws IOException {
        Path bstPath = Files.writeString(tempDir.resolve("style.bst"), "READ");
        PreviewPreferences previewPreferences = new PreviewPreferences(
                List.of(), 0, List.of(), false, false, 0, new ArrayList<>(List.of(bstPath)), false);
        PreviewTabViewModel viewModel = viewModelWith(previewPreferences);
        viewModel.setValues();

        viewModel.removeStyle(viewModel.bstListProperty().getFirst());
        viewModel.storeSettings();

        assertTrue(viewModel.bstListProperty().isEmpty());
        assertTrue(previewPreferences.getBstPreviewLayoutPaths().isEmpty());
    }

    @Test
    void removeFromChosenReturnsEachLayoutToTheListOfItsType(@TempDir Path tempDir) throws IOException {
        PreviewTabViewModel viewModel = setUpViewModel();
        CitationStylePreviewLayout cslLayout = ieeeLayout();
        TextBasedPreviewLayout textLayout = TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(ID1, NAME1, TEXT1), layoutFormatterPreferences, abbreviationRepository);
        BstPreviewLayout bstLayout = new BstPreviewLayout(Files.writeString(tempDir.resolve("style.bst"), "READ"));
        viewModel.chosenListProperty().addAll(cslLayout, textLayout, bstLayout);
        MultipleSelectionModel<PreviewLayout> selectionModel = selectionModelWith(viewModel.chosenListProperty());
        selectionModel.setSelectionMode(SelectionMode.MULTIPLE);
        selectionModel.selectAll();
        viewModel.chosenSelectionModelProperty().setValue(selectionModel);

        viewModel.removeFromChosen();

        assertEquals(List.of(cslLayout), viewModel.cslListProperty());
        assertEquals(List.of(textLayout), viewModel.customizedListProperty());
        assertEquals(List.of(bstLayout), viewModel.bstListProperty());
    }
}
