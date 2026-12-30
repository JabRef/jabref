package org.jabref.http.server.services;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.jabref.http.SrvStateManager;
import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.chatting.util.ChatModelFactory;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.preferences.StoredAiAgent;
import org.jabref.logic.ai.preferences.StoredLlmProvider;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.fileformat.BibtexImporter;
import org.jabref.logic.importer.plaincitation.PlainCitationParserChoice;
import org.jabref.logic.importer.plaincitation.PlainCitationParserFactory;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.util.DummyFileUpdateMonitor;

import com.google.common.html.HtmlEscapers;
import jakarta.ws.rs.NotFoundException;
import org.jspecify.annotations.NonNull;

public class ServerUtils {

    /// Returns ids of all libraries the state manager currently considers
    /// open. Used by every resource that operates across the open
    /// collection (libraries listing, batch query, ...).
    public static List<String> openLibraryIds(SrvStateManager srvStateManager) {
        return srvStateManager.getOpenDatabases().stream()
                              .map(BibDatabaseContext::getLibraryId)
                              .flatMap(Optional::stream)
                              .toList();
    }

    /// Returns the on-disk path of the library with the given id, looking it up in the
    /// state manager's open databases (the same source as [#getBibDatabaseContext]).
    ///
    /// @throws NotFoundException if no library with the given id is found
    public static @NonNull Path getLibraryPath(String id, SrvStateManager srvStateManager) {
        return srvStateManager.getOpenDatabases()
                              .stream()
                              .filter(context -> context.getLibraryId().filter(id::equals).isPresent())
                              .map(BibDatabaseContext::getDatabasePath)
                              .flatMap(Optional::stream)
                              .findAny()
                              .orElseThrow(NotFoundException::new);
    }

    /// Returns the [BibDatabaseContext] for the given library id.
    ///
    /// Looks up the context from the state manager's open databases. In stand-alone server
    /// mode those are parsed once at startup and held for the lifetime of the process; in
    /// GUI mode they are the user's open library tabs. Either way, the returned context is
    /// the *same* object the state manager registered a [org.jabref.logic.search.SearchContext]
    /// for, so callers can pass it straight to [SrvStateManager#getSearchContext].
    ///
    /// @param id - also "demo" for the bundled Chocolate.bib demo library, and "current" for the active GUI database
    /// @throws NotFoundException if no library with the given id is found
    public static @NonNull BibDatabaseContext getBibDatabaseContext(String id, SrvStateManager srvStateManager, ImportFormatPreferences importFormatPreferences) throws IOException {
        if ("demo".equals(id)) {
            BibtexImporter bibtexImporter = new BibtexImporter(importFormatPreferences, new DummyFileUpdateMonitor());
            try (InputStream chocolateBibInputStream = BibDatabase.class.getResourceAsStream("/Chocolate.bib")) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(chocolateBibInputStream, StandardCharsets.UTF_8));
                return bibtexImporter.importDatabase(reader).getDatabaseContext();
            }
        }
        if ("current".equals(id)) {
            return srvStateManager.getActiveDatabase().orElseThrow(NotFoundException::new);
        }
        return srvStateManager.getOpenDatabases().stream()
                              .filter(context -> context.getLibraryId().filter(id::equals).isPresent())
                              .findFirst()
                              .orElseThrow(() -> new NotFoundException("No library with id " + HtmlEscapers.htmlEscaper().escape(id) + " found"));
    }

    /// Parses a single plain-text bibliography reference into a [BibEntry] using the
    /// plain-citation parser the user selected in preferences (including the LLM parser).
    ///
    /// Shared by the `entries` and `citations` resources so the parser wiring stays in one place.
    public static Optional<BibEntry> parsePlainCitation(CliPreferences preferences, String citationText) throws FetcherException {
        PlainCitationParserChoice choice = preferences.getImporterPreferences().getDefaultPlainCitationParser();
        if (choice == PlainCitationParserChoice.LLM) {
            AiPreferences aiPreferences = preferences.getAiPreferences();
            StoredAiAgent agent = aiPreferences.getDefaultAgent()
                                               .orElseThrow(() -> new FetcherException(Localization.lang("No AI agent configured")));
            StoredLlmProvider provider = aiPreferences.getProvider(agent.providerId())
                                                      .orElseThrow(() -> new FetcherException(Localization.lang("No AI agent configured")));
            ChatModel chatModel = ChatModelFactory.create(
                    provider,
                    agent,
                    aiPreferences.getApiKeyForProvider(provider.id()),
                    aiPreferences.getTokenEstimatorKind()
            );
            return PlainCitationParserFactory.getLlmPlainCitationParser(
                                                     preferences.getImportFormatPreferences(),
                                                     aiPreferences,
                                                     chatModel)
                                             .parsePlainCitation(citationText);
        }
        return PlainCitationParserFactory.getPlainCitationParser(
                choice,
                preferences.getCitationKeyPatternPreferences(),
                preferences.getGrobidPreferences(),
                preferences.getImportFormatPreferences()).parsePlainCitation(citationText);
    }
}
