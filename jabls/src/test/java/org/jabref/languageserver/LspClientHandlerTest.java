package org.jabref.languageserver;

import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.remote.server.RemoteMessageHandler;
import org.jabref.model.entry.BibEntryTypesManager;

import com.google.gson.JsonArray;
import org.eclipse.lsp4j.DocumentLink;
import org.eclipse.lsp4j.services.TextDocumentService;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@NullMarked
class LspClientHandlerTest {

    private final RemoteMessageHandler messageHandler = mock(RemoteMessageHandler.class);
    private final CliPreferences cliPreferences = mock(CliPreferences.class);
    private final JournalAbbreviationRepository abbreviationRepository = mock(JournalAbbreviationRepository.class);
    private final BibEntryTypesManager bibEntryTypesManager = mock(BibEntryTypesManager.class);

    @Test
    void runningInGUICallsRemoteMessageHandler() {
        TextDocumentService documentService = setUpTextDocumentService(false);
        DocumentLink link = setUpDocumentLink();

        documentService.documentLinkResolve(link);

        String[] matchingArray = new String[2];
        matchingArray[0] = "--jumpToKey";
        matchingArray[1] = "Smith2020";
        verify(messageHandler).handleCommandLineArguments(matchingArray);
    }

    @Test
    void runningStandaloneNeverCallsRemoteMessageHandler() {
        TextDocumentService documentService = setUpTextDocumentService(true);
        DocumentLink link = setUpDocumentLink();

        documentService.documentLinkResolve(link);

        verifyNoInteractions(messageHandler);
    }

    private DocumentLink setUpDocumentLink() {
        DocumentLink link = new DocumentLink();
        JsonArray data = new JsonArray();
        data.add("--jumpToKey");
        data.add("Smith2020");
        link.setData(data);
        return link;
    }

    private TextDocumentService setUpTextDocumentService(boolean standalone) {
        LspClientHandler clientHandler = new LspClientHandler(messageHandler, cliPreferences, abbreviationRepository, bibEntryTypesManager, standalone);
        return clientHandler.getTextDocumentService();
    }
}
