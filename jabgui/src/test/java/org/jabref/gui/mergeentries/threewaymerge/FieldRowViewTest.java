package org.jabref.gui.mergeentries.threewaymerge;

import java.util.List;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.stage.Stage;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.fieldeditors.GroupsEditor;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffHighlighter.BasicDiffMethod;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffTextArea;
import org.jabref.gui.mergeentries.threewaymerge.fieldsmerger.FieldMergerFactory;
import org.jabref.gui.mergeentries.threewaymerge.toolbar.ThreeWayMergeToolbar.DiffView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.Keyword;
import org.jabref.model.entry.field.StandardField;

import com.airhacks.afterburner.injection.Injector;
import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
class FieldRowViewTest extends JavaFxTest {

    private final BibEntry leftEntry = new BibEntry().withField(StandardField.GROUPS, "Alpha, Beta");
    private final BibEntry rightEntry = new BibEntry().withField(StandardField.GROUPS, "Zulu, Gamma");
    private FieldRowView groupsRow;
    private FieldRowView titleRow;
    private ScrollPane titleScrollPane;

    @Override
    public void start(Stage stage) {
        Injector.setModelOrService(DialogService.class, mock(DialogService.class));
        Injector.setModelOrService(ClipBoardManager.class, mock(ClipBoardManager.class));
        Injector.setModelOrService(KeyBindingRepository.class, new KeyBindingRepository());
        Injector.setModelOrService(JournalAbbreviationRepository.class, mock(JournalAbbreviationRepository.class));

        GuiPreferences preferences = mock(GuiPreferences.class, RETURNS_DEEP_STUBS);
        when(preferences.getBibEntryPreferences().getKeywordSeparator()).thenReturn(',');
        StateManager stateManager = mock(StateManager.class);
        when(stateManager.activeTabProperty()).thenReturn(OptionalObjectProperty.empty());

        groupsRow = new FieldRowView(StandardField.GROUPS, leftEntry, rightEntry, new BibEntry(), new FieldMergerFactory(','), preferences, mock(NativeDesktop.class), stateManager, 0);

        BibEntry leftTitle = new BibEntry().withField(StandardField.TITLE, "same old\nalpha done");
        BibEntry rightTitle = new BibEntry().withField(StandardField.TITLE, "same new\nomega done");
        titleRow = new FieldRowView(StandardField.TITLE, leftTitle, rightTitle, new BibEntry(), new FieldMergerFactory(','), preferences, mock(NativeDesktop.class), stateManager, 0);
        HBox titleCells = new HBox(titleRow.getLeftValueCell(), titleRow.getRightValueCell(), titleRow.getMergedValueCell());
        titleScrollPane = new ScrollPane(titleCells);
        titleScrollPane.setFitToWidth(true);
        titleScrollPane.setPrefViewportHeight(160);

        stage.setScene(new Scene(new VBox(groupsRow.getMergedValueCell(), titleScrollPane), 640, 240));
        stage.show();
    }

    @AfterAll
    static void tearDown() {
        Injector.forgetAll();
    }

    @Test
    void selectingLeftValueShowsLeftGroups() {
        interact(groupsRow::selectLeftValue);

        assertEquals(List.of(new Keyword("Alpha"), new Keyword("Beta")), mergedGroups());
    }

    @Test
    void selectingRightValueShowsRightGroupsInTheirOrder() {
        interact(groupsRow::selectLeftValue);
        awaitEvents();

        interact(groupsRow::selectRightValue);
        awaitEvents();

        assertEquals(List.of(new Keyword("Zulu"), new Keyword("Gamma")), mergedGroups());
        assertEquals("Zulu, Gamma", groupsRow.getMergedValue());
    }

    @Test
    void removingGroupUpdatesMergedValue() {
        interact(groupsRow::selectLeftValue);

        interact(() -> mergedGroupsEditor().getViewModel().groupListProperty().remove(new Keyword("Beta")));

        assertEquals("Alpha", groupsRow.getMergedValue());
    }

    @Test
    void switchesBetweenSplitAndUnifiedDiffsAcrossParagraphs() {
        interact(() -> {
            DiffTextArea left = titleRow.getLeftValueCell().getDiffTextArea();
            DiffTextArea right = titleRow.getRightValueCell().getDiffTextArea();

            titleRow.showDiff(new ShowDiffConfig(DiffView.SPLIT, BasicDiffMethod.WORDS));
            assertEquals("same old\nalpha done", left.getText());
            assertEquals("same new\nomega done", right.getText());
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_1, true), left.getStyleAttributeMap(TextPos.ofLeading(0, 5), false));
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_1, true), left.getStyleAttributeMap(TextPos.ofLeading(1, 0), false));
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_2, true), right.getStyleAttributeMap(TextPos.ofLeading(1, 0), false));

            titleRow.showDiff(new ShowDiffConfig(DiffView.UNIFIED, BasicDiffMethod.WORDS));
            assertEquals("same old\nalphanew\nomega done", right.getText());
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_1, true), right.getStyleAttributeMap(TextPos.ofLeading(1, 0), false));
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_3, true), right.getStyleAttributeMap(TextPos.ofLeading(1, 5), false));
            assertEquals(StyleAttributeMap.EMPTY, right.getStyleAttributeMap(TextPos.ofLeading(2, 6), false));

            titleRow.hideDiff();
            assertEquals("same new\nomega done", right.getText());
            assertEquals(StyleAttributeMap.EMPTY, right.getStyleAttributeMap(TextPos.ofLeading(1, 0), false));
        });
    }

    @ParameterizedTest
    @EnumSource(DiffView.class)
    void editsMergedFieldAndScrollsFromEitherControl(DiffView diffView) {
        interact(() -> {
            titleRow.showDiff(new ShowDiffConfig(diffView, BasicDiffMethod.WORDS));
            titleRow.selectLeftValue();
            RichTextArea editor = mergedTitleEditor();
            assertEquals("same old", editor.getPlainText(0));
            editor.replaceText(TextPos.ZERO, editor.getDocumentEnd(), "edited\n" + "another line\n".repeat(40));
            assertEquals("edited\n" + "another line\n".repeat(40), titleRow.getMergedValue());
        });
        awaitEvents();
        interact(() -> {
            RichTextArea editor = mergedTitleEditor();
            scrollFromText(editor);
            scrollFromText(titleRow.getRightValueCell().getDiffTextArea());

            editor.undo();
            assertEquals("same old\nalpha done", titleRow.getMergedValue());
        });
    }

    private RichTextArea mergedTitleEditor() {
        return (RichTextArea) titleRow.getMergedValueCell().getChildren().getFirst();
    }

    private void scrollFromText(RichTextArea area) {
        titleScrollPane.setVvalue(0);
        area.moveDocumentStart();
        titleScrollPane.getScene().getRoot().layout();
        Node text = area.lookupAll("*").stream()
                        .filter(node -> node instanceof Text rendered && !rendered.getText().isBlank())
                        .findFirst().orElseThrow();
        text.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, 10, 10, 10, 10, false, false, false, false,
                false, false, 0, -80, 0, -80, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, new PickResult(text, 10, 10)));
        assertTrue(titleScrollPane.getVvalue() > 0);
    }

    private GroupsEditor mergedGroupsEditor() {
        return (GroupsEditor) groupsRow.getMergedValueCell().getChildren().getFirst();
    }

    private List<Keyword> mergedGroups() {
        return List.copyOf(mergedGroupsEditor().getViewModel().groupListProperty());
    }
}
