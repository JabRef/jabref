package org.jabref.gui.collab.entrychange;

import java.io.IOException;
import java.io.StringWriter;

import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;

import org.jabref.gui.bibtexhighlighter.BibTeXCodeArea;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preview.PreviewViewer;
import org.jabref.logic.bibtex.BibEntryWriter;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.bibtex.FieldWriter;
import org.jabref.logic.exporter.BibWriter;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.os.OS;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;

import com.airhacks.afterburner.injection.Injector;
import io.github.kusoroadeolu.veneer.BibTeXSyntaxHighlighter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PreviewWithSourceTab {

    private static final Logger LOGGER = LoggerFactory.getLogger(PreviewWithSourceTab.class);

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
        codeArea.setDisable(true);

        TabPane tabPanePreviewCode = new TabPane();
        Tab previewTab = new Tab();
        previewTab.setContent(previewViewer);

        if (StringUtil.isNullOrEmpty(label)) {
            previewTab.setText(Localization.lang("Entry preview"));
        } else {
            previewTab.setText(label);
        }

        try {
            codeArea.appendText(getSourceString(entry, bibDatabaseContext.getMode(), preferences.getFieldPreferences(), entryTypesManager));
        } catch (IOException _) {
            LOGGER.error("Error getting Bibtex: {}", entry);
        }
        codeArea.setEditable(false);
        Tab codeTab = new Tab(Localization.lang("%0 source", bibDatabaseContext.getMode().getFormattedName()), codeArea);

        tabPanePreviewCode.getTabs().addAll(previewTab, codeTab);
        return tabPanePreviewCode;
    }

    private String getSourceString(BibEntry entry,
                                   BibDatabaseMode type,
                                   FieldPreferences fieldPreferences,
                                   BibEntryTypesManager entryTypesManager) throws IOException {
        StringWriter writer = new StringWriter();
        BibWriter bibWriter = new BibWriter(writer, OS.NEWLINE);
        FieldWriter fieldWriter = new FieldWriter(fieldPreferences);
        new BibEntryWriter(fieldWriter, entryTypesManager).write(entry, bibWriter, type);
        return writer.toString();
    }
}
