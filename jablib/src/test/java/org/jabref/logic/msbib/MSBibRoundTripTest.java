package org.jabref.logic.msbib;

import java.util.Optional;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Converts an entry to the MSBib XML element and back, as an export followed by an import does
class MSBibRoundTripTest {

    private static BibEntry roundTrip(BibEntry entry) throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document document = factory.newDocumentBuilder().newDocument();
        Element source = MSBibConverter.convert(entry).getEntryDom(document);
        return BibTeXConverter.convert(new MSBibEntry(source));
    }

    @Test
    void mastersThesisKeepsEntryTypeAndThesisType() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.MastersThesis)
                .withField(StandardField.TITLE, "A Thesis")
                .withField(StandardField.TYPE, "Diploma thesis");

        BibEntry result = roundTrip(entry);

        assertEquals(StandardEntryType.MastersThesis, result.getType());
        assertEquals(Optional.of("Diploma thesis"), result.getField(StandardField.TYPE));
    }

    @Test
    void defaultThesisTypeDoesNotBecomeAField() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.MastersThesis)
                .withField(StandardField.TITLE, "A Thesis");

        assertEquals(Optional.empty(), roundTrip(entry).getField(StandardField.TYPE));
    }

    @Test
    void explicitThesisTypeEqualToDefaultIsKept() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.MastersThesis)
                .withField(StandardField.TITLE, "A Thesis")
                .withField(StandardField.TYPE, "Master's thesis");

        assertEquals(Optional.of("Master's thesis"), roundTrip(entry).getField(StandardField.TYPE));
    }

    @Test
    void inCollectionKeepsEntryType() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.InCollection)
                .withField(StandardField.TITLE, "A Chapter");

        assertEquals(StandardEntryType.InCollection, roundTrip(entry).getType());
    }

    @Test
    void booktitleDoesNotBecomeOrganization() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.InCollection)
                .withField(StandardField.TITLE, "A Chapter")
                .withField(StandardField.BOOKTITLE, "A Collection");

        BibEntry result = roundTrip(entry);

        assertEquals(Optional.of("A Collection"), result.getField(StandardField.BOOKTITLE));
        assertEquals(Optional.empty(), result.getField(StandardField.ORGANIZATION));
    }

    @Test
    void articleKeepsNumberIssnAndPages() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.TITLE, "An Article")
                .withField(StandardField.NUMBER, "3")
                .withField(StandardField.ISSN, "1234-5678")
                .withField(StandardField.PAGES, "10--20");

        BibEntry result = roundTrip(entry);

        assertEquals(Optional.of("3"), result.getField(StandardField.NUMBER));
        assertEquals(Optional.of("1234-5678"), result.getField(StandardField.ISSN));
        assertEquals(Optional.of("10--20"), result.getField(StandardField.PAGES));
    }

    @Test
    void bookKeepsIsbnAndIssn() throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.Book)
                .withField(StandardField.TITLE, "A Book")
                .withField(StandardField.ISBN, "978-3-16-148410-0")
                .withField(StandardField.ISSN, "1234-5678");

        BibEntry result = roundTrip(entry);

        assertEquals(Optional.of("978-3-16-148410-0"), result.getField(StandardField.ISBN));
        assertEquals(Optional.of("1234-5678"), result.getField(StandardField.ISSN));
    }

    @ParameterizedTest
    @ValueSource(strings = {"S10--S20", "1--3, 7--9"})
    void pagesThatAreNotASimpleRangeAreKept(String pages) throws ParserConfigurationException {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.TITLE, "An Article")
                .withField(StandardField.PAGES, pages);

        assertEquals(Optional.of(pages), roundTrip(entry).getField(StandardField.PAGES));
    }

    @Test
    void pageNumbersAboveIntegerRange() {
        assertEquals("3000000000--3000000001", new PageNumbers("3000000000-3000000001").toString("--"));
    }
}
