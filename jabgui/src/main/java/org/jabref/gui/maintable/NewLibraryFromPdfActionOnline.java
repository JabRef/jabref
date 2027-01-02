package org.jabref.gui.maintable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.importer.ParseException;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.fileformat.pdf.CitationsFromPdf;
import org.jabref.logic.importer.util.GrobidService;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NewLibraryFromPdfActionOnline extends NewLibraryFromPdfAction {
    private static final Logger LOGGER = LoggerFactory.getLogger(NewLibraryFromPdfActionOnline.class);

    private final AiService aiService;

    public NewLibraryFromPdfActionOnline(
            LibraryTabContainer libraryTabContainer,
            StateManager stateManager,
            DialogService dialogService,
            CliPreferences preferences,
            AiService aiService,
            TaskExecutor taskExecutor) {
        super(libraryTabContainer, stateManager, dialogService, preferences, taskExecutor);
        this.aiService = aiService;
    }

    @Override
    protected Callable<ParserResult> getParserResultCallable(Path path) {
        return () -> {
            List<BibEntry> entries;
            try {
                entries = new GrobidService(this.preferences.getGrobidPreferences()).processReferences(path, preferences.getImportFormatPreferences());
            } catch (IOException | ParseException e) {
                if (!preferences.getAiPreferences().getAiFeaturesEnabled()) {
                    throw e;
                }
                LOGGER.warn("Grobid failed to extract references from {}, falling back to LLM", path, e);
                return CitationsFromPdf.extractCitationsUsingLLM(preferences, aiService.getCurrentChatModel(), path);
            }

            if (entries.isEmpty() && preferences.getAiPreferences().getAiFeaturesEnabled()) {
                LOGGER.warn("Grobid returned no references for {}, falling back to LLM", path);
                return CitationsFromPdf.extractCitationsUsingLLM(preferences, aiService.getCurrentChatModel(), path);
            }

            return new ParserResult(entries);
        };
    }
}
