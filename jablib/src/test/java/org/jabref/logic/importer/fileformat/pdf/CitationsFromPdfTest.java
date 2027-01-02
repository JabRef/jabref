package org.jabref.logic.importer.fileformat.pdf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;

import javafx.beans.property.SimpleObjectProperty;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.util.GrobidPreferences;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.preferences.DOIPreferences;
import org.jabref.logic.xmp.XmpPreferences;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CitationsFromPdfTest {

    @Test
    void withOverriddenGrobidUrlKeepsOtherPreferencesAndEnablesGrobid() {
        ImportFormatPreferences original = new ImportFormatPreferences(
                BibEntryPreferences.getDefault(),
                new CitationKeyPatternPreferences(
                        false, false, false, false,
                        CitationKeyPatternPreferences.KeySuffix.SECOND_WITH_A,
                        "", "",
                        CitationKeyPatternPreferences.DEFAULT_UNWANTED_CHARACTERS,
                        GlobalCitationKeyPatterns.fromPattern("[auth][year]"),
                        new SimpleObjectProperty<>(',')),
                FieldPreferences.getDefault(),
                XmpPreferences.getDefault(),
                DOIPreferences.getDefault(),
                new GrobidPreferences(false, false, "http://original.example:8070"),
                FilePreferences.getDefault());

        ImportFormatPreferences overridden = CitationsFromPdf.withOverriddenGrobidUrl(original, "http://override.example:8070");

        assertEquals("http://override.example:8070", overridden.grobidPreferences().getGrobidURL());
        assertFalse(overridden.grobidPreferences().isGrobidUseAsked());
        assertEquals(original.bibEntryPreferences(), overridden.bibEntryPreferences());
        assertEquals(original.citationKeyPatternPreferences(), overridden.citationKeyPatternPreferences());
        assertEquals(original.fieldPreferences(), overridden.fieldPreferences());
        assertEquals(original.xmpPreferences(), overridden.xmpPreferences());
        assertEquals(original.doiPreferences(), overridden.doiPreferences());
        assertEquals(original.filePreferences(), overridden.filePreferences());
    }

    @Test
    void extractCitationsUsingLlmReturnsParserResultWithEntries(@TempDir Path tempDir) throws IOException {
        Path pdfFile = tempDir.resolve("references.pdf");
        writePdf(pdfFile, List.of("References", "J. Doe, \"Example Title\", 2024."));

        CliPreferences preferences = mock(CliPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(preferences.getAiPreferences().getCitationParsingSystemMessageTemplate()).thenReturn("system");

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

        ParserResult result = CitationsFromPdf.extractCitationsUsingLLM(preferences, mockChatModel, pdfFile);

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("Doe2024")
                .withField(StandardField.AUTHOR, "Doe, J.")
                .withField(StandardField.TITLE, "Example Title")
                .withField(StandardField.YEAR, "2024");

        assertFalse(result.isInvalid());
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void extractCitationsUsingLlmReturnsInvalidParserResultWhenChatModelThrows(@TempDir Path tempDir) throws IOException {
        Path pdfFile = tempDir.resolve("references.pdf");
        writePdf(pdfFile, List.of("References", "J. Doe, \"Example Title\", 2024."));

        CliPreferences preferences = mock(CliPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(preferences.getAiPreferences().getCitationParsingSystemMessageTemplate()).thenReturn("system");

        ChatModel mockChatModel = mock(ChatModel.class);
        when(mockChatModel.chat(anyList())).thenThrow(new UncheckedIOException("LLM failure", new IOException("Connection refused")));

        ParserResult result = CitationsFromPdf.extractCitationsUsingLLM(preferences, mockChatModel, pdfFile);

        assertTrue(result.isInvalid());
        assertEquals("LLM failure Caused by: Connection refused", result.getErrorMessage());
        assertEquals(List.of(), result.getDatabase().getEntries());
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
