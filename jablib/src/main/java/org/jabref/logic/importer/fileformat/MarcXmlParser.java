package org.jabref.logic.importer.fileformat;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.time.DateTimeException;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.jabref.logic.importer.AuthorListParser;
import org.jabref.logic.importer.ParseException;
import org.jabref.logic.importer.Parser;
import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.URLUtil;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.entry.AuthorList;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.Date;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.identifier.ISBN;
import org.jabref.model.entry.types.StandardEntryType;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/// A parser for the MARC21-XML standard, used by DNB and BVB
///
/// See [Feldbeschreibung der Titeldaten bei der Deutschen Nationalbibliothek](https://www.dnb.de/DE/Professionell/Metadatendienste/Exportformate/MARC21/marc21_node.html)
///
/// For further information see:
///
/// - https://www.bib-bvb.de/web/kkb-online/rda-felderverzeichnis-des-b3kat-aseq
/// - https://www.loc.gov/marc/bibliographic/ for detailed documentation
/// - for modifications in B3Kat https://www.bib-bvb.de/documents/10792/9f51a033-5ca1-42e2-b2d3-a75e7f1512d4
/// - https://www.dnb.de/DE/Professionell/Metadatendienste/Exportformate/MARC21/marc21_node.html
/// - https://www.dnb.de/SharedDocs/Downloads/DE/Professionell/Standardisierung/AGV/marc21VereinbarungDatentauschTeil1.pdf?__blob=publicationFile&v=2
/// - about multiple books in a series https://www.dnb.de/SharedDocs/Downloads/DE/Professionell/Standardisierung/marc21FormatumstiegAbbildungBegrenzterWerke2008.pdf?__blob=publicationFile&v=2>
// [impl->req~import.marc21-xml~1]
public class MarcXmlParser implements Parser {
    private static final Logger LOGGER = LoggerFactory.getLogger(MarcXmlParser.class);
    private static final String DISALLOW_DOCTYPE_DECLARATION = "http://apache.org/xml/features/disallow-doctype-decl";

    @Override
    public List<BibEntry> parseEntries(InputStream inputStream) throws ParseException {
        try {
            DocumentBuilder documentBuilder = createDocumentBuilder();
            Document content = documentBuilder.parse(inputStream);
            return this.parseEntries(content);
        } catch (ParserConfigurationException | SAXException | IOException exception) {
            throw new ParseException(exception);
        }
    }

    private static DocumentBuilder createDocumentBuilder() throws ParserConfigurationException {
        DocumentBuilderFactory documentBuilderFactory = DocumentBuilderFactory.newInstance();
        documentBuilderFactory.setFeature(DISALLOW_DOCTYPE_DECLARATION, true);
        return documentBuilderFactory.newDocumentBuilder();
    }

    private List<BibEntry> parseEntries(Document content) {
        List<BibEntry> result = new LinkedList<>();
        Element root = content.getDocumentElement();
        Element srwrecords = getChild("records", root);
        if (srwrecords == null) {
            // no records found, so return the empty list
            return result;
        }
        List<Element> records = getChildren("record", srwrecords);
        for (Element element : records) {
            Element recordDataElement = getChild("recordData", element);
            if (recordDataElement == null) {
                continue;
            }

            Element marcRecord = getChild("record", recordDataElement);
            if (marcRecord == null) {
                Element recordSchemaElement = getChild("recordSchema", element);
                String actualSchema = recordSchemaElement != null ? recordSchemaElement.getTextContent() : "unknown";
                LOGGER.warn("Skipping record with unsupported recordSchema '{}' (expected MARC21-xml)", actualSchema);
                continue;
            }

            result.add(parseEntry(marcRecord));
        }
        return result;
    }

    private BibEntry parseEntry(Element element) {
        BibEntry bibEntry = new BibEntry(BibEntry.DEFAULT_TYPE);

        List<Element> datafields = getChildren("datafield", element);
        Optional<Character> hostItemBibliographicLevel = getHostItemBibliographicLevel(datafields);

        for (Element datafield : datafields) {
            String tag = datafield.getAttribute("tag");
            LOGGER.debug("tag: {}", tag);

            if ("020".equals(tag)) {
                putIsbn(bibEntry, datafield);
            } else if ("022".equals(tag)) {
                putIssn(bibEntry, datafield);
            } else if ("024".equals(tag)) {
                putOtherStandardIdentifier(bibEntry, datafield);
            } else if ("100".equals(tag) || "700".equals(tag) || "710".equals(tag)) {
                putPersonalName(bibEntry, datafield); // Author, Editor, Publisher
            } else if ("111".equals(tag)) {
                // FixMe: Conference Information also in Subtitle (245) & Author (710)
                putConferenceDetail(bibEntry, datafield);
            } else if ("245".equals(tag)) {
                putTitle(bibEntry, datafield);
            } else if ("250".equals(tag)) {
                putEdition(bibEntry, datafield);
            } else if ("264".equals(tag)) {
                putPublication(bibEntry, datafield);
            } else if ("300".equals(tag)) {
                putPhysicalDescription(bibEntry, datafield);
            } else if ("490".equals(tag) || "830".equals(tag)) {
                putSeries(bibEntry, datafield);
            } else if ("502".equals(tag)) {
                putThesisDescription(bibEntry, datafield); // Master's thesis, PhD thesis, Thesis
            } else if ("520".equals(tag)) {
                putSummary(bibEntry, datafield);
            } else if ("653".equals(tag)) {
                putKeywords(bibEntry, datafield);
            } else if ("773".equals(tag)) {
                putHostItem(bibEntry, datafield, hostItemBibliographicLevel);
            } else if ("856".equals(tag)) {
                putElectronicLocation(bibEntry, datafield);
            } else if ("966".equals(tag)) {
                putDoi(bibEntry, datafield);
            } else if (tag.length() == 3 && tag.chars().allMatch(Character::isDigit)
                    && tag.compareTo("546") >= 0 && tag.compareTo("599") <= 0) {
                // Notes
                // FixMe: Some notes seem to have tags lower than 546
                putNotes(bibEntry, datafield);
            } else {
                LOGGER.debug("Unparsed tag: {}", tag);
            }
        }
        return bibEntry;
    }

    private void putIsbn(BibEntry bibEntry, Element datafield) {
        getSubfield("a", datafield).filter(Predicate.not(String::isEmpty)).ifPresentOrElse(
                isbn -> putIsbn(bibEntry, isbn),
                () -> LOGGER.debug("Empty ISBN received"));
    }

    private void putIsbn(BibEntry bibEntry, String isbn) {
        Optional<ISBN> parsedIsbn = ISBN.parse(isbn);
        if (parsedIsbn.isEmpty()) {
            LOGGER.debug("Malformed ISBN received: {}", isbn);
            return;
        }

        ISBN validIsbn = parsedIsbn.get();
        Optional<ISBN> existingIsbn = bibEntry.getField(StandardField.ISBN).flatMap(ISBN::parse);
        if (existingIsbn.isEmpty() || (validIsbn.isIsbn13() && existingIsbn.get().isIsbn10())) {
            bibEntry.setField(StandardField.ISBN, validIsbn.asString());
        }
    }

    private void putIssn(BibEntry bibEntry, Element datafield) {
        getNonBlankSubfield("a", datafield).ifPresent(issn -> bibEntry.setField(StandardField.ISSN, issn));
    }

    private void putOtherStandardIdentifier(BibEntry bibEntry, Element datafield) {
        boolean isDoi = getSubfield("2", datafield).filter("doi"::equalsIgnoreCase).isPresent();
        if (isDoi) {
            getNonBlankSubfield("a", datafield).ifPresent(identifier -> bibEntry.setField(StandardField.DOI, identifier));
        }
    }

    private void putPersonalName(BibEntry bibEntry, Element datafield) {
        getNonBlankSubfield("a", datafield).ifPresent(author ->
                getNonBlankSubfield("4", datafield).ifPresent(relation ->
                        putPersonalName(bibEntry, datafield, author, relation)));
    }

    private void putPersonalName(BibEntry bibEntry, Element datafield, String author, String relation) {
        AuthorList name = new AuthorListParser().parse(author);
        getPersonField(relation).ifPresent(field -> {
            String ind1 = datafield.getAttribute("ind1");
            String brackedName;
            if (field == StandardField.PUBLISHER && StringUtil.isNotBlank(ind1) && "2".equals(ind1)) {
                // ind == 2 -> Corporate publisher
                brackedName = "{" + name.getAsFirstLastNamesWithAnd() + "}";
            } else {
                brackedName = name.getAsLastFirstNamesWithAnd(false);
            }

            bibEntry.setField(field, bibEntry.getField(field)
                                            .map(existingNames -> existingNames + " and " + brackedName)
                                            .orElse(brackedName));
        });
    }

    /// Maps the relator code of a personal name (MARC subfield `4`) to the field the name belongs to
    private static Optional<StandardField> getPersonField(String relation) {
        return switch (relation) {
            case "aut" ->
                    Optional.of(StandardField.AUTHOR);
            case "edt" ->
                    Optional.of(StandardField.EDITOR);
            case "pbl" ->
                    Optional.of(StandardField.PUBLISHER);
            default ->
                    Optional.empty();
        };
    }

    private void putConferenceDetail(BibEntry bibEntry, Element datafield) {
        bibEntry.setType(StandardEntryType.Proceedings);
        getNonBlankSubfield("a", datafield).ifPresent(conference -> bibEntry.setField(StandardField.EVENTTITLE, conference));
    }

    private void putTitle(BibEntry bibEntry, Element datafield) {
        getNonBlankSubfield("a", datafield).ifPresent(title -> bibEntry.setField(StandardField.TITLE, title));
        getNonBlankSubfield("b", datafield).ifPresent(subtitle -> bibEntry.setField(StandardField.SUBTITLE, subtitle));
        getNonBlankSubfield("c", datafield).ifPresent(responsibility -> bibEntry.setField(StandardField.TITLEADDON, responsibility));
        getNonBlankSubfield("n", datafield).ifPresent(number -> bibEntry.setField(StandardField.NUMBER, number));
        getNonBlankSubfield("p", datafield).ifPresent(part -> bibEntry.setField(StandardField.PART, part));
    }

    private void putEdition(BibEntry bibEntry, Element datafield) {
        // e.g. '1st ed. 2020', optionally followed by an addendum such as 'revised by N.N.'
        getSubfield("a", datafield).filter(Predicate.not(String::isEmpty)).ifPresent(edition ->
                bibEntry.setField(StandardField.EDITION, getNonBlankSubfield("b", datafield)
                        .map(editionAddendum -> edition + ", " + editionAddendum)
                        .orElse(edition)));
    }

    private void putPublication(BibEntry bibEntry, Element datafield) {
        String ind2 = datafield.getAttribute("ind2");
        if (StringUtil.isNotBlank(ind2) && "1".equals(ind2)) { // Publisher
            getNonBlankSubfield("a", datafield).ifPresent(place -> bibEntry.setField(StandardField.ADDRESS, place));
            getNonBlankSubfield("b", datafield).ifPresent(name -> bibEntry.setField(StandardField.PUBLISHER, "{" + name + "}"));
            getNonBlankSubfield("c", datafield).ifPresent(date -> {
                String strippedDate = StringUtil.stripBrackets(date).trim();
                if (strippedDate.endsWith(".")) {
                    strippedDate = strippedDate.substring(0, strippedDate.length() - 1);
                }
                try {
                    Date.parse(strippedDate).ifPresent(bibEntry::setDate);
                } catch (DateTimeException _) {
                    // cannot read date value, just copy it in plain text
                    LOGGER.info("Cannot parse date '{}'", strippedDate);
                    bibEntry.setField(StandardField.DATE, StringUtil.stripBrackets(strippedDate));
                }
            });
        }
    }

    private void putPhysicalDescription(BibEntry bibEntry, Element datafield) {
        getNonBlankSubfield("a", datafield)
                .filter(pagetotal -> pagetotal.contains("pages") || pagetotal.contains("p.") || pagetotal.contains("S") || pagetotal.contains("Seiten"))
                .map(pagetotal -> pagetotal.replaceAll(".*?(\\d+)(?:\\s*Seiten|\\s*S|\\s*pages|\\s*p).*", "$1"))
                .ifPresent(pagetotal -> bibEntry.setField(StandardField.PAGETOTAL, pagetotal));
    }

    private void putSeries(BibEntry bibEntry, Element datafield) {
        // tag 490 - Series
        // tag 830 - Series Added Entry

        getNonBlankSubfield("a", datafield).ifPresent(name -> bibEntry.setField(StandardField.SERIES, name));
        getNonBlankSubfield("v", datafield).ifPresent(volume -> bibEntry.setField(StandardField.VOLUME, volume));
        getNonBlankSubfield("x", datafield).ifPresent(issn -> bibEntry.setField(StandardField.ISSN, issn));
    }

    private void putThesisDescription(BibEntry bibEntry, Element datafield) {
        bibEntry.setType(StandardEntryType.MastersThesis);
        getNonBlankSubfield("c", datafield).ifPresent(school -> bibEntry.setField(StandardField.SCHOOL, school));

        if (getSubfield("b", datafield).filter("Dissertation"::equals).isPresent()) {
            bibEntry.setType(StandardEntryType.PhdThesis);
        }
    }

    private void putSummary(BibEntry bibEntry, Element datafield) {
        getNonBlankSubfield("a", datafield).ifPresent(summary ->
                bibEntry.getField(StandardField.ABSTRACT).ifPresentOrElse(
                        abstractValue -> bibEntry.setField(StandardField.ABSTRACT, abstractValue.concat(summary)),
                        () -> bibEntry.setField(StandardField.ABSTRACT, summary)));
    }

    private void putKeywords(BibEntry bibEntry, Element datafield) {
        getNonBlankSubfield("a", datafield).ifPresent(keyword ->
                bibEntry.getField(StandardField.KEYWORDS).ifPresentOrElse(
                        keywords -> bibEntry.setField(StandardField.KEYWORDS, keywords + ", " + keyword),
                        () -> bibEntry.setField(StandardField.KEYWORDS, keyword)));
    }

    private void putHostItem(BibEntry bibEntry, Element datafield, Optional<Character> hostItemBibliographicLevel) {
        Optional<String> hostTitle = getNonBlankSubfield("t", datafield);
        Optional<String> hostIssn = getNonBlankSubfield("x", datafield);
        // An ISSN still identifies a serial host when a source omits the bibliographic level.
        boolean serialHost = hostItemBibliographicLevel.filter(level -> level == 's').isPresent()
                || (hostItemBibliographicLevel.isEmpty() && hostIssn.isPresent());
        if (serialHost) {
            bibEntry.setType(StandardEntryType.Article);
            hostTitle.ifPresent(title -> bibEntry.setField(StandardField.JOURNAL, title));
            if (bibEntry.getField(StandardField.ISSN).isEmpty()) {
                hostIssn.ifPresent(issn -> bibEntry.setField(StandardField.ISSN, issn));
            }
        } else if (hostItemBibliographicLevel.filter(level -> level == 'm').isPresent()) {
            hostTitle.ifPresent(title -> bibEntry.setField(StandardField.BOOKTITLE, title));
        }

        List<String> issues = getSubfields("g", datafield);

        for (String issue : issues) {
            String[] parts = issue.split(":");
            if (parts.length == 2) {
                String key = parts[0].trim();
                String value = parts[1].trim();

                if (StringUtil.isNotBlank(value)) {
                    switch (key) {
                        case "number" ->
                                bibEntry.setField(StandardField.NUMBER, value);
                        case "year" ->
                                bibEntry.setField(StandardField.YEAR, value);
                        case "pages" ->
                                bibEntry.setField(StandardField.PAGES, value);
                        case "volume" ->
                                bibEntry.setField(StandardField.VOLUME, value);
                        case "day" ->
                                bibEntry.setField(StandardField.DAY, value);
                        case "month" ->
                                bibEntry.setField(StandardField.MONTH, value);
                    }
                }
            }
        }
    }

    private Optional<Character> getHostItemBibliographicLevel(List<Element> datafields) {
        return datafields.stream()
                         .filter(datafield -> "773".equals(datafield.getAttribute("tag")))
                         .flatMap(datafield -> getNonBlankSubfield("7", datafield).stream())
                         .filter(controlSubfield -> controlSubfield.length() > 3)
                         .map(controlSubfield -> controlSubfield.charAt(3))
                         .findFirst();
    }

    private void putDoi(BibEntry bibEntry, Element datafield) {
        if ("e".equals(datafield.getAttribute("ind1"))) { // DOI
            getNonBlankSubfield("u", datafield).ifPresent(resource ->
                    handleVolltext(bibEntry, isVolltext(datafield), resource, StandardField.DOI));
        }
    }

    private void putElectronicLocation(BibEntry bibEntry, Element datafield) {
        if (isVolltext(datafield)) {
            getNonBlankSubfield("u", datafield).ifPresent(resource ->
                    handleVolltext(bibEntry, true, resource, StandardField.URL));
        }
    }

    private boolean isVolltext(Element datafield) {
        return getSubfield("3", datafield).filter("Volltext"::equals).isPresent();
    }

    private static void handleVolltext(BibEntry bibEntry, boolean isVolltext, String resource, Field fallBackField) {
        if (isVolltext) {
            try {
                LinkedFile linkedFile = new LinkedFile("", URLUtil.create(resource), StandardFileType.PDF.getName());
                bibEntry.setFiles(List.of(linkedFile));
            } catch (MalformedURLException | IllegalArgumentException _) {
                LOGGER.info("Malformed URL: {}", resource);
            }
        } else {
            bibEntry.setField(fallBackField, resource);
        }
    }

    private void putNotes(BibEntry bibEntry, Element datafield) {
        String notesJoined = Stream.of("a", "0", "h", "S", "c", "f", "i", "k", "l", "z", "3", "5")
                                   .flatMap(code -> getNonBlankSubfield(code, datafield).stream())
                                   .collect(Collectors.joining("\n\n"));

        if (bibEntry.getField(StandardField.NOTE).isPresent()) {
            bibEntry.setField(StandardField.NOTE, bibEntry.getField(StandardField.NOTE).get().concat(notesJoined));
        } else {
            bibEntry.setField(StandardField.NOTE, notesJoined);
        }
    }

    private Optional<String> getSubfield(String code, Element datafield) {
        return getChildren("subfield", datafield).stream()
                                                 .filter(subfield -> subfield.getAttribute("code").equals(code))
                                                 .findFirst()
                                                 .map(Node::getTextContent);
    }

    private Optional<String> getNonBlankSubfield(String code, Element datafield) {
        return getSubfield(code, datafield).filter(StringUtil::isNotBlank);
    }

    private List<String> getSubfields(String a, Element datafield) {
        List<Element> subfields = getChildren("subfield", datafield);

        return subfields.stream().filter(field -> field.getAttribute("code").equals(a)).map(Node::getTextContent).toList();
    }

    private static String localName(String tagName) {
        int colonIndex = tagName.indexOf(':');
        return colonIndex == -1 ? tagName : tagName.substring(colonIndex + 1);
    }

    private @Nullable Element getChild(String name, @Nullable Element e) {
        if (e == null) {
            return null;
        }
        NodeList children = e.getChildNodes();

        int j = children.getLength();
        for (int i = 0; i < j; i++) {
            Node test = children.item(i);
            if (test.getNodeType() == Node.ELEMENT_NODE) {
                Element entry = (Element) test;
                if (localName(entry.getTagName()).equals(name)) {
                    return entry;
                }
            }
        }
        return null;
    }

    private List<Element> getChildren(String name, Element e) {
        List<Element> result = new LinkedList<>();
        NodeList children = e.getChildNodes();

        int j = children.getLength();
        for (int i = 0; i < j; i++) {
            Node test = children.item(i);
            if (test.getNodeType() == Node.ELEMENT_NODE) {
                Element entry = (Element) test;
                if (localName(entry.getTagName()).equals(name)) {
                    result.add(entry);
                }
            }
        }

        return result;
    }
}
