package org.jabref.gui.maintable;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.importer.ParseException;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.util.GrobidPreferences;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NewLibraryFromPdfActionOnlineTest {

    private @Nullable HttpServer httpServer;

    @AfterEach
    void tearDown() {
        if (httpServer != null) {
            httpServer.stop(0);
            httpServer = null;
        }
    }

    @Test
    void malformedGrobidResponseFallsBackToLlmWhenAiEnabled(@TempDir Path tempDir) throws Exception {
        String grobidUrl = startMalformedGrobidServer();
        Path pdfFile = tempDir.resolve("references.pdf");
        writePdf(pdfFile, List.of("References", "J. Doe, \"Example Title\", 2024."));

        CliPreferences preferences = mockPreferences(grobidUrl, true);

        ChatModel mockChatModel = mock(ChatModel.class);
        ChatResponse chatResponse = mock(ChatResponse.class);
        AiMessage aiMessage = mock(AiMessage.class);
        String bibtex = """
                @article{Doe2024,
                  author = {Doe, J.},
                  title = {Example Title},
                  year = {2024}
                }
                """;
        when(aiMessage.text()).thenReturn(bibtex);
        when(chatResponse.aiMessage()).thenReturn(aiMessage);
        when(mockChatModel.chat(anyList())).thenReturn(chatResponse);

        AiService aiService = mock(AiService.class);
        when(aiService.getCurrentChatModel()).thenReturn(mockChatModel);

        NewLibraryFromPdfActionOnline action = new NewLibraryFromPdfActionOnline(
                mock(LibraryTabContainer.class),
                mock(StateManager.class),
                mock(DialogService.class),
                preferences,
                aiService,
                mock(TaskExecutor.class));

        ParserResult result = action.getParserResultCallable(pdfFile).call();

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("Doe2024")
                .withField(StandardField.AUTHOR, "Doe, J.")
                .withField(StandardField.TITLE, "Example Title")
                .withField(StandardField.YEAR, "2024");

        assertFalse(result.isInvalid());
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void malformedGrobidResponseThrowsParseExceptionWhenAiDisabled(@TempDir Path tempDir) throws IOException {
        String grobidUrl = startMalformedGrobidServer();
        Path pdfFile = tempDir.resolve("references.pdf");
        writePdf(pdfFile, List.of("References", "J. Doe, \"Example Title\", 2024."));

        CliPreferences preferences = mockPreferences(grobidUrl, false);
        AiService aiService = mock(AiService.class);

        NewLibraryFromPdfActionOnline action = new NewLibraryFromPdfActionOnline(
                mock(LibraryTabContainer.class),
                mock(StateManager.class),
                mock(DialogService.class),
                preferences,
                aiService,
                mock(TaskExecutor.class));

        assertThrows(ParseException.class, () -> action.getParserResultCallable(pdfFile).call());
        verifyNoInteractions(aiService);
    }

    private String startMalformedGrobidServer() throws IOException {
        byte[] malformedResponse = "@preamble{\"unterminated".getBytes(StandardCharsets.UTF_8);
        httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/api/processReferences", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/x-bibtex");
            exchange.sendResponseHeaders(200, malformedResponse.length);
            exchange.getResponseBody().write(malformedResponse);
            exchange.close();
        });
        httpServer.start();
        return "http://127.0.0.1:" + httpServer.getAddress().getPort();
    }

    private static CliPreferences mockPreferences(String grobidUrl, boolean aiEnabled) {
        CliPreferences preferences = mock(CliPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(preferences.getGrobidPreferences()).thenReturn(new GrobidPreferences(true, true, grobidUrl));
        when(preferences.getAiPreferences().getAiFeaturesEnabled()).thenReturn(aiEnabled);
        when(preferences.getAiPreferences().getCitationParsingSystemMessageTemplate()).thenReturn("system");
        return preferences;
    }

    private static void writePdf(Path file, List<String> lines) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                contentStream.beginText();
                contentStream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                contentStream.setLeading(14);
                contentStream.newLineAtOffset(25, 750);
                for (String line : lines) {
                    contentStream.showText(line);
                    contentStream.newLine();
                }
                contentStream.endText();
            }
            document.save(file.toFile());
        }
    }
}
