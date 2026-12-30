package org.jabref.logic.msbib;

import java.util.List;
import java.util.stream.IntStream;

import javax.xml.parsers.ParserConfigurationException;

import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.w3c.dom.NodeList;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
class MSBibDatabaseTest {

    @Test
    void exportKeepsOrderOfEntries() throws ParserConfigurationException {
        List<String> titles = IntStream.range(0, 20).mapToObj(number -> "Title " + number).toList();
        List<BibEntry> entries = titles.stream()
                                       .map(title -> new BibEntry(StandardEntryType.Book).withField(StandardField.TITLE, title))
                                       .toList();

        NodeList exportedTitles = new MSBibDatabase(new BibDatabase(entries), entries)
                .getDomForExport()
                .getElementsByTagNameNS(MSBibDatabase.NAMESPACE, "Title");

        assertEquals(titles, IntStream.range(0, exportedTitles.getLength())
                                      .mapToObj(index -> exportedTitles.item(index).getTextContent())
                                      .toList());
    }
}
