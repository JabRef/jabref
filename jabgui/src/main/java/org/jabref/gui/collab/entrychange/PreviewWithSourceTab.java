package org.jabref.gui.collab.entrychange;

import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;

import org.jabref.gui.bibtexhighlighter.BibTeXCodeArea;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preview.PreviewViewer;
import org.jabref.logic.bibtex.BibEntryWriter;
import org.jabref.logic.bibtex.FieldWriter;
import org.jabref.logic.exporter.BibWriter;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.Keyword;
import org.jabref.model.entry.KeywordList;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.util.Range;

import com.airhacks.afterburner.injection.Injector;
import io.github.kusoroadeolu.veneer.BibTeXSyntaxHighlighter;
import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PreviewWithSourceTab {

    private static final Logger LOGGER = LoggerFactory.getLogger(PreviewWithSourceTab.class);

    private Optional<GroupHighlight> groupHighlight = Optional.empty();

    void highlightGroupChanges(BibEntry other, String style) {
        groupHighlight = Optional.of(new GroupHighlight(other.getField(StandardField.GROUPS).orElse(""), style));
    }

    public TabPane getPreviewWithSourceTab(BibEntry entry,
                                           BibDatabaseContext bibDatabaseContext,
                                           GuiPreferences preferences,
                                           BibEntryTypesManager entryTypesManager,
                                           PreviewViewer previewViewer) {
        return getPreviewWithSourceTab(entry, bibDatabaseContext, preferences, entryTypesManager, previewViewer, "");
    }

    public TabPane getPreviewWithSourceTab(BibEntry entry,
                                           BibDatabaseContext bibDatabaseContext,
                                           GuiPreferences preferences,
                                           BibEntryTypesManager entryTypesManager,
                                           PreviewViewer previewViewer,
                                           String label) {
        previewViewer.setLayout(preferences.getPreviewPreferences().getSelectedPreviewLayout());
        previewViewer.setEntry(entry);

        BibTeXCodeArea codeArea = new BibTeXCodeArea(
                Injector.instantiateModelOrService(BibTeXSyntaxHighlighter.class));
        codeArea.setId("bibtex-code-area");
        codeArea.getStyleClass().addAll("source-preview-code-area", "padding-4");
        codeArea.setWrapText(true);
        codeArea.setDisable(groupHighlight.isEmpty());
        if (groupHighlight.isPresent()) {
            codeArea.getStyleClass().add("diff-text-area");
        }

        TabPane tabPanePreviewCode = new TabPane();
        Tab previewTab = new Tab();
        previewTab.setContent(previewViewer);

        if (StringUtil.isNullOrEmpty(label)) {
            previewTab.setText(Localization.lang("Entry preview"));
        } else {
            previewTab.setText(label);
        }

        try {
            StringWriter writer = new StringWriter();
            BibEntryWriter entryWriter = new BibEntryWriter(new FieldWriter(preferences.getFieldPreferences()), entryTypesManager);
            // Reformat compared entries so the writer records exact field positions.
            entryWriter.write(entry, new BibWriter(writer, "\n"), bibDatabaseContext.getMode(), groupHighlight.isPresent());
            codeArea.appendText(writer.toString());
            groupHighlight.ifPresent(highlight -> Optional.ofNullable(entryWriter.getFieldPositions().get(StandardField.GROUPS))
                                                          .ifPresent(range -> codeArea.setExtraHighlights(highlight.ranges(writer.toString(), range, bibDatabaseContext.getKeywordSeparator(preferences.getBibEntryPreferences().getKeywordSeparator())), "addition".equals(highlight.style()) ? "text-highlight-3" : "text-highlight-1")));
        } catch (IOException _) {
            LOGGER.error("Error getting Bibtex: {}", entry);
        }
        codeArea.setEditable(false);
        Tab codeTab = new Tab(Localization.lang("%0 source", bibDatabaseContext.getMode().getFormattedName()), codeArea);

        tabPanePreviewCode.getTabs().addAll(previewTab, codeTab);
        return tabPanePreviewCode;
    }

    @NullMarked
    record GroupHighlight(String otherGroups, String style) {
        List<Range> ranges(String source, Range range, char separator) {
            List<Range> highlights = new ArrayList<>();
            var other = KeywordList.parse(otherGroups, separator);
            String text = source.substring(range.start(), range.end());
            if (!text.startsWith("{") || !text.endsWith("}")) {
                return highlights;
            }
            int start = 1;
            for (int i = start; i < text.length(); i++) {
                if (text.charAt(i) == Keyword.DEFAULT_ESCAPE_SYMBOL) {
                    i++;
                } else if (text.charAt(i) == separator || i == text.length() - 1) {
                    String token = text.substring(start, i);
                    if (KeywordList.parse(token, separator).stream().anyMatch(keyword -> !other.contains(keyword))) {
                        int offset = range.start() + start + token.length() - token.stripLeading().length();
                        highlights.add(new Range(offset, offset + token.strip().length()));
                    }
                    start = i + 1;
                }
            }
            return highlights;
        }
    }
}
