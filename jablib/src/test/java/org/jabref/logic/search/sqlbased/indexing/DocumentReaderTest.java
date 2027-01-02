package org.jabref.logic.search.sqlbased.indexing;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.jabref.model.search.LinkedFilesConstants;

import org.apache.lucene.document.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentReaderTest {

    private static Stream<Arguments> getLinesToMerge() {
        return Stream.of(
                Arguments.of("Sentences end with periods.", "Sentences end\nwith periods."),
                Arguments.of("Text is usually wrapped with hyphens.", "Text is us-\nually wrapp-\ned with hyphens."),
                Arguments.of("Longer texts often have both.", "Longer te-\nxts often\nhave both."),
                Arguments.of("No lines to break here", "No lines to break here")
        );
    }

    @ParameterizedTest
    @MethodSource("getLinesToMerge")
    void mergeLinesTest(String expected, String linesToMerge) {
        String result = DocumentReader.mergeLines(linesToMerge);
        assertEquals(expected, result);
    }

    @Test
    void scannedPdfHasNoExtractableContent() {
        DocumentReader reader = new DocumentReader();
        List<Document> pages = reader.readPdfContents(
                "scanned-image-only.pdf",
                Path.of("src/test/resources/pdfs/scanned-image-only.pdf")
        );

        assertFalse(pages.isEmpty());

        for (Document page : pages) {
            assertNull(page.getField(LinkedFilesConstants.CONTENT.toString()));
        }
    }

    @Test
    void readTxtFilePopulatesDocumentFields(@TempDir Path tempDir) throws IOException {
        Path txtFile = tempDir.resolve("notes.txt");
        String content = "Sample plain text note with MixedCase term.";
        Files.writeString(txtFile, content, StandardCharsets.UTF_8);

        DocumentReader reader = new DocumentReader();
        List<Document> docs = reader.readTextContents("notes.txt", txtFile);

        assertEquals(1, docs.size());
        Document doc = docs.getFirst();
        assertEquals("notes.txt", doc.get(LinkedFilesConstants.PATH.toString()));
        assertEquals("1", doc.get(LinkedFilesConstants.PAGE_NUMBER.toString()));
        assertNotNull(doc.get(LinkedFilesConstants.MODIFIED.toString()));
        assertEquals(content, doc.get(LinkedFilesConstants.CONTENT.toString()));
        assertNotNull(doc.getField(LinkedFilesConstants.CONTENT_CASE_SENSITIVE.toString()));
    }

    @Test
    void readOrgFilePopulatesDocumentFields(@TempDir Path tempDir) throws IOException {
        Path orgFile = tempDir.resolve("notes.org");
        String content = "* Heading\nNotes referencing OrgModeKeyword.";
        Files.writeString(orgFile, content, StandardCharsets.UTF_8);

        DocumentReader reader = new DocumentReader();
        List<Document> docs = reader.readTextContents("notes.org", orgFile);

        assertEquals(1, docs.size());
        Document doc = docs.getFirst();
        assertEquals("notes.org", doc.get(LinkedFilesConstants.PATH.toString()));
        assertEquals("1", doc.get(LinkedFilesConstants.PAGE_NUMBER.toString()));
        assertNotNull(doc.get(LinkedFilesConstants.MODIFIED.toString()));
        assertEquals(content, doc.get(LinkedFilesConstants.CONTENT.toString()));
        assertNotNull(doc.getField(LinkedFilesConstants.CONTENT_CASE_SENSITIVE.toString()));
    }

    @Test
    void readTextFileReplacesMalformedUtf8Bytes(@TempDir Path tempDir) throws IOException {
        Path txtFile = tempDir.resolve("invalid-utf8.txt");
        Files.write(txtFile, new byte[] {'o', 'k', ' ', (byte) 0xFF, (byte) 0xFE, ' ', 'e', 'n', 'd'});

        DocumentReader reader = new DocumentReader();
        List<Document> docs = reader.readTextContents("invalid-utf8.txt", txtFile);

        assertEquals(1, docs.size());
        assertEquals("ok \uFFFD\uFFFD end", docs.getFirst().get(LinkedFilesConstants.CONTENT.toString()));
    }

    @Test
    void readEmptyTextFileOmitsContentField(@TempDir Path tempDir) throws IOException {
        Path txtFile = tempDir.resolve("empty.txt");
        Files.writeString(txtFile, "   \n", StandardCharsets.UTF_8);

        DocumentReader reader = new DocumentReader();
        List<Document> docs = reader.readTextContents("empty.txt", txtFile);

        assertEquals(1, docs.size());
        Document doc = docs.getFirst();
        assertEquals("empty.txt", doc.get(LinkedFilesConstants.PATH.toString()));
        assertEquals("1", doc.get(LinkedFilesConstants.PAGE_NUMBER.toString()));
        assertNotNull(doc.get(LinkedFilesConstants.MODIFIED.toString()));
        assertNull(doc.getField(LinkedFilesConstants.CONTENT.toString()));
    }

    @Test
    void readOversizedTextFileIsSkipped(@TempDir Path tempDir) throws IOException {
        Path largeFile = tempDir.resolve("large.txt");
        try (RandomAccessFile file = new RandomAccessFile(largeFile.toFile(), "rw")) {
            file.setLength(10L * 1024 * 1024 + 1);
        }

        DocumentReader reader = new DocumentReader();
        List<Document> docs = reader.readTextContents("large.txt", largeFile);

        assertTrue(docs.isEmpty());
    }
}
