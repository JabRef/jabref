package org.jabref.logic.msbib;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import javax.xml.parsers.ParserConfigurationException;

import org.jabref.logic.importer.fileformat.MsBibImporter;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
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

    @Test
    void exportWritesNamePartsInSchemaOrder() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.Book).withField(StandardField.AUTHOR, "King, Jr., Martin Luther");

        assertEquals(List.of("b:Last=King, Jr.", "b:First=Martin", "b:Middle=Luther"), getChildren(entry, "Person"));
    }

    @Test
    void exportWritesOrganizationAsCorporateAuthor() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.Book).withField(StandardField.AUTHOR, "{JabRef Developers}");

        assertEquals(List.of("b:Corporate=JabRef Developers"), getChildren(entry, "Author", 1));
    }

    @Test
    void exportWritesOrganizationAsPersonForEditor() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.Book).withField(StandardField.EDITOR, "{JabRef Developers}");

        assertEquals(List.of("b:NameList=JabRef Developers"), getChildren(entry, "Editor"));
        assertEquals(List.of("b:Last=JabRef Developers"), getChildren(entry, "Person"));
    }

    @Test
    void namesSurviveExportAndImport() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.Book)
                .withField(StandardField.AUTHOR, "{JabRef Developers}")
                .withField(StandardField.EDITOR, "{World Health Organization}")
                .withField(StandardField.TRANSLATOR, "King, Jr., Martin Luther and García Márquez, Gabriel");

        Element source = (Element) new MSBibDatabase(new BibDatabase(), List.of(entry))
                .getDomForExport()
                .getElementsByTagNameNS(MSBibDatabase.NAMESPACE, "Source")
                .item(0);

        assertEquals(entry, BibTeXConverter.convert(new MSBibEntry(source)));
    }

    /// BibTeX cannot distinguish a person having only a last name of several words from an organization
    @Test
    void singlePersonWithMultiWordLastNameOnlyIsExportedAsCorporateAuthor() throws ParserConfigurationException, IOException {
        BibEntry entry = importAuthors("<b:Person><b:Last>García Márquez</b:Last></b:Person>");

        assertEquals(Optional.of("{García Márquez}"), entry.getField(StandardField.AUTHOR));
        assertEquals(List.of("b:Corporate=García Márquez"), getChildren(entry, "Author", 1));
    }

    @Test
    void multiWordLastNameOnlyInListIsExportedAsPerson() throws ParserConfigurationException, IOException {
        BibEntry entry = importAuthors("""
                <b:Person><b:Last>García Márquez</b:Last></b:Person>
                <b:Person><b:Last>Smith</b:Last><b:First>John</b:First></b:Person>
                """);

        assertEquals(Optional.of("{García Márquez} and Smith, John"), entry.getField(StandardField.AUTHOR));
        assertEquals(List.of("b:Last=García Márquez"), getChildren(entry, "Person", 0));
        assertEquals(List.of("b:Last=Smith", "b:First=John"), getChildren(entry, "Person", 1));
    }

    @Test
    void exportConvertsLatexInNames() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.Book).withField(StandardField.AUTHOR, "Garc{\\'i}a M{\\'a}rquez, Jos{\\'e}");

        assertEquals(List.of("b:Last=García Márquez", "b:First=José"), getChildren(entry, "Person"));
    }

    private BibEntry importAuthors(String persons) throws IOException {
        String xml = """
                <b:Sources xmlns:b="http://schemas.openxmlformats.org/officeDocument/2006/bibliography">
                  <b:Source><b:SourceType>Book</b:SourceType>
                    <b:Author><b:Author><b:NameList>%s</b:NameList></b:Author></b:Author>
                  </b:Source>
                </b:Sources>
                """.formatted(persons);
        return new MsBibImporter().importDatabase(new BufferedReader(Reader.of(xml))).getDatabase().getEntries().getFirst();
    }

    private List<String> getChildren(BibEntry entry, String elementName) throws ParserConfigurationException {
        return getChildren(entry, elementName, 0);
    }

    /// @param index position among all elements with that name; an `Author` element contains another one for the authors themselves
    private List<String> getChildren(BibEntry entry, String elementName, int index) throws ParserConfigurationException {
        NodeList children = new MSBibDatabase(new BibDatabase(), List.of(entry))
                .getDomForExport()
                .getElementsByTagNameNS(MSBibDatabase.NAMESPACE, elementName)
                .item(index)
                .getChildNodes();
        return IntStream.range(0, children.getLength())
                        .mapToObj(children::item)
                        .map((Node child) -> child.getNodeName() + "=" + child.getTextContent())
                        .toList();
    }
}
