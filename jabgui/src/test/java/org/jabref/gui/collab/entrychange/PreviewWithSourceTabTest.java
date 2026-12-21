/*
 * > [!IMPORTANT]
 * > This project does not accept fully AI-generated pull requests. AI tools may only be used for assistance. You must understand and take responsibility for every change you submit.
 * >
 * > Read and follow:
 * > • [AGENTS.md](./AGENTS.md)
 * > • [CONTRIBUTING.md](./CONTRIBUTING.md)
 */
package org.jabref.gui.collab.entrychange;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import javafx.scene.Scene;
import javafx.scene.control.TabPane;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;

import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preview.PreviewViewer;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.preview.TextBasedPreviewLayout;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import jfx.incubator.scene.control.richtext.CodeArea;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class PreviewWithSourceTabTest {
    @Test
    void highlightsBibTeXFieldsInReadOnlySourceTab() {
        JavaFxExtension.invokeAndWait(() -> {
            GuiPreferences preferences = mock(GuiPreferences.class, RETURNS_DEEP_STUBS);
            when(preferences.getFieldPreferences()).thenReturn(FieldPreferences.getDefault());
            doReturn(mock(TextBasedPreviewLayout.class)).when(preferences.getPreviewPreferences()).getSelectedPreviewLayout();
            BibEntry entry = new BibEntry(StandardEntryType.Article, "review")
                    .withField(StandardField.TITLE, "Backup review")
                    .withChanged(true);
            TabPane tabs = new PreviewWithSourceTab().getPreviewWithSourceTab(
                    entry, new BibDatabaseContext(), preferences, new BibEntryTypesManager(), mock(PreviewViewer.class));
            tabs.getTabs().getFirst().setContent(new StackPane());
            tabs.getSelectionModel().selectLast();
            CodeArea area = assertInstanceOf(CodeArea.class, tabs.getTabs().getLast().getContent());
            StackPane root = new StackPane(tabs);
            Scene scene = new Scene(root, 500, 300);
            String stylesheet = ".bibtex-code-area .bibtex-field { -fx-fill: #284567; }";
            scene.getStylesheets().add("data:text/css;base64," + Base64.getEncoder().encodeToString(stylesheet.getBytes(StandardCharsets.UTF_8)));
            root.applyCss();
            root.layout();

            assertFalse(area.isEditable());
            assertEquals(List.of("title"), area.lookupAll("*").stream()
                                               .filter(Text.class::isInstance)
                                               .map(Text.class::cast)
                                               .filter(text -> Color.web("#284567").equals(text.getFill()))
                                               .map(Text::getText)
                                               .toList());
        });
    }
}
