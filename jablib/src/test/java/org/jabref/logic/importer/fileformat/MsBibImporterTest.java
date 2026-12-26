package org.jabref.logic.importer.fileformat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.jabref.logic.importer.Importer;
import org.jabref.logic.msbib.MSBibDatabase;
import org.jabref.model.entry.BibEntry;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class MsBibImporterTest {

    Importer importer = new MsBibImporter();

    @Test
    final void isNotRecognizedFormat() throws IOException, URISyntaxException {
        List<String> notAccepted = Arrays.asList("CopacImporterTest1.txt", "IsiImporterTest1.isi",
                "IsiImporterTestInspec.isi", "emptyFile.xml", "IsiImporterTestWOS.isi");
        for (String s : notAccepted) {
            Path file = Path.of(MsBibImporter.class.getResource(s).toURI());
            assertFalse(importer.isRecognizedFormat(file));
        }
    }

    @Test
    final void importEntriesEmpty() throws IOException, URISyntaxException {
        Path file = Path.of(MsBibImporter.class.getResource("EmptyMsBib_Test.xml").toURI());
        List<BibEntry> entries = importer.importDatabase(file).getDatabase().getEntries();
        assertEquals(List.of(), entries);
    }

    @Test
    final void importEntriesNotRecognizedFormat() throws IOException, URISyntaxException {
        Path file = Path.of(MsBibImporter.class.getResource("CopacImporterTest1.txt").toURI());
        List<BibEntry> entries = importer.importDatabase(file).getDatabase().getEntries();
        assertEquals(0, entries.size());
    }

    @Test
    final void getCommandLineId() {
        assertEquals("msbib", importer.getId());
    }

    @Test
    final void importEntriesFromXmlRejectsDoctypeDeclaration() {
        String xmlWithDoctype = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE Sources [
                    <!ENTITY title "BlockedTitle">
                ]>
                <b:Sources xmlns:b="http://schemas.openxmlformats.org/officeDocument/2006/bibliography">
                    <b:Source>
                        <b:Tag>key1</b:Tag>
                        <b:SourceType>Book</b:SourceType>
                        <b:Title>&title;</b:Title>
                    </b:Source>
                </b:Sources>
                """;
        MSBibDatabase database = new MSBibDatabase();
        List<BibEntry> entries = database.importEntriesFromXml(new BufferedReader(new StringReader(xmlWithDoctype)));
        assertEquals(List.of(), entries);
    }
}
