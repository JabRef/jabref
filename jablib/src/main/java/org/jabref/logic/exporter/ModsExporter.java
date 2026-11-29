package org.jabref.logic.exporter;

import java.io.IOException;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringWriter;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.Author;
import org.jabref.model.entry.AuthorList;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.IEEETranEntryType;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// TemplateExporter for exporting in MODS XML format.
class ModsExporter extends Exporter {

    private static final String MODS_NAMESPACE_URI = "http://www.loc.gov/mods/v3";
    private static final String MINUS = "-";
    private static final String DOUBLE_MINUS = "--";
    private static final String MODS_SCHEMA_LOCATION = "http://www.loc.gov/standards/mods/v3/mods-3-6.xsd";
    private static final Pattern REPEATED_HORIZONTAL_WHITESPACE = Pattern.compile("\\h{2,}");
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+");
    // https://www.loc.gov/marc/relators/relaterm.html
    private static final Map<Field, String> PERSON_NAME_ROLES = Map.ofEntries(
            Map.entry(StandardField.AFTERWORD, "waw"),
            Map.entry(StandardField.ANNOTATOR, "ann"),
            Map.entry(StandardField.ASSIGNEE, "asg"),
            Map.entry(StandardField.AUTHOR, "aut"),
            Map.entry(StandardField.COMMENTATOR, "cwt"),
            Map.entry(new UnknownField("composer"), "cmp"),
            Map.entry(new UnknownField("contributor"), "ctb"),
            Map.entry(StandardField.EDITOR, "edt"),
            Map.entry(StandardField.FOREWORD, "wfw"),
            Map.entry(StandardField.HOLDER, "pth"),
            Map.entry(new UnknownField("illustrator"), "ill"),
            Map.entry(StandardField.INTRODUCTION, "win"),
            Map.entry(new UnknownField("thesisadvisor"), "ths"),
            Map.entry(StandardField.TRANSLATOR, "trl")
    );

    private static final Logger LOGGER = LoggerFactory.getLogger(ModsExporter.class);

    public ModsExporter() {
        super("mods", "MODS", StandardFileType.XML);
    }

    @Override
    public void export(@NonNull final BibDatabaseContext databaseContext,
                       final Path file,
                       @NonNull List<BibEntry> entries) throws SaveException {
        if (entries.isEmpty()) { // Only export if entries exist
            return;
        }

        XMLStreamWriter writer = null;
        try {
            StringWriter sw = new StringWriter();
            // writer is not an auto closable!
            writer = createWriter(sw);

            for (BibEntry bibEntry : entries) {
                if (bibEntry.getCitationKey().isPresent()) {
                    String citekey = bibEntry.getCitationKey().get();
                    addIdentifier(writer, new UnknownField("citekey"), citekey);
                } else {
                    writer.writeStartElement("mods", "mods", MODS_NAMESPACE_URI);
                }

                Map<Field, String> fieldMap = new TreeMap<>(Comparator.comparing(Field::getName));
                fieldMap.putAll(bibEntry.getFieldMap());
                addGenre(writer, bibEntry.getType());

                List<String> originItems = new ArrayList<>();
                List<String> parts = new ArrayList<>();

                for (Map.Entry<Field, String> entry : fieldMap.entrySet()) {
                    Field field = entry.getKey();
                    String value = entry.getValue();

                    if (PERSON_NAME_ROLES.containsKey(field)) {
                        // MARC asg denotes a printing or publishing license assignee.
                        String role = field == StandardField.ASSIGNEE && bibEntry.getType() == IEEETranEntryType.Patent
                                      ? "pth"
                                      : PERSON_NAME_ROLES.get(field);
                        handleNames(writer, value, role);
                    } else if (new UnknownField("affiliation").equals(field)) {
                        addAffiliation(writer, value);
                    } else if (StandardField.ABSTRACT == field) {
                        addAbstract(writer, value);
                    } else if (StandardField.TITLE == field) {
                        addTitle(writer, value);
                    } else if (StandardField.LANGUAGE == field) {
                        addLanguage(writer, value);
                    } else if (StandardField.LOCATION == field) {
                        addLocation(writer, value);
                    } else if (StandardField.URL == field) {
                        addUrl(writer, value);
                    } else if (StandardField.NOTE == field) {
                        addNote(writer, value);
                    } else if (StandardField.KEYWORDS == field) {
                        addKeyWords(writer, value);
                    } else if (StandardField.URI == field) {
                        addIdentifier(writer, StandardField.URI, value);
                    } else if (StandardField.ISBN == field) {
                        addIdentifier(writer, StandardField.ISBN, value);
                    } else if (StandardField.ISSN == field) {
                        addIdentifier(writer, StandardField.ISSN, value);
                    } else if (StandardField.DOI == field) {
                        addIdentifier(writer, StandardField.DOI, value);
                    } else if (StandardField.PMID == field) {
                        addIdentifier(writer, StandardField.PMID, value);
                    } else if (StandardField.PAGES == field) {
                        addPart(parts, value);
                    } else if (StandardField.VOLUME == field) {
                        addPart(parts, value);
                    } else if (StandardField.ISSUE == field) {
                        addPart(parts, value);
                    }
                    trackOriginInformation(originItems, field, value);
                }
                writeOriginInformation(writer, originItems, fieldMap);
                // Write related items
                writeRelatedInformation(writer, parts, fieldMap, bibEntry.getType());
                writer.writeEndElement(); // end mods
            }
            writer.writeEndDocument();
            writerFormatted(file, sw);
        } catch (XMLStreamException | IOException | TransformerException ex) {
            throw new SaveException(ex);
        } finally {
            try {
                if (writer != null) {
                    writer.flush();
                    writer.close();
                }
            } catch (XMLStreamException e) {
                LOGGER.error("Error closing XML writer", e);
            }
        }
    }

    private XMLStreamWriter createWriter(StringWriter sw) throws XMLStreamException {
        XMLOutputFactory outputFactory = XMLOutputFactory.newFactory();

        XMLStreamWriter writer = outputFactory.createXMLStreamWriter(new StreamResult(sw));
        writer.writeDTD("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        writer.writeStartElement("mods", "modsCollection", MODS_NAMESPACE_URI);
        writer.writeNamespace("mods", MODS_NAMESPACE_URI);
        writer.writeNamespace("ns2", "http://www.w3.org/1999/xlink");
        writer.writeNamespace("xsi", "http://www.w3.org/2001/XMLSchema-instance");
        writer.writeAttribute("xsi", "http://www.w3.org/2001/XMLSchema-instance", "schemaLocation", MODS_SCHEMA_LOCATION);
        return writer;
    }

    private void writerFormatted(Path file, StringWriter sw) throws TransformerException, IOException {
        Transformer transformer = TransformerFactory.newInstance().newTransformer();
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty(OutputKeys.STANDALONE, "yes");
        transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "4");

        try (OutputStream outputStream = Files.newOutputStream(file)) {
            transformer.transform(new StreamSource(Reader.of(sw.toString())), new StreamResult(outputStream));
        }
    }

    private void writeOriginInformation(XMLStreamWriter writer, List<String> originItems, Map<Field, String> fieldMap) throws XMLStreamException {
        if (originItems.isEmpty()) {
            writer.writeEmptyElement("mods", "originInfo", MODS_NAMESPACE_URI);
        } else {
            writer.writeStartElement("mods", "originInfo", MODS_NAMESPACE_URI);
            for (Map.Entry<Field, String> entry : fieldMap.entrySet()) {
                Field field = entry.getKey();
                String value = entry.getValue();
                addOriginInformation(writer, field, value);
            }
            writer.writeEndElement();
        }
    }

    private void writeRelatedInformation(XMLStreamWriter writer, List<String> parts, Map<Field, String> fieldMap, EntryType entryType) throws XMLStreamException {
        writer.writeStartElement("mods", "relatedItem", MODS_NAMESPACE_URI);
        writer.writeAttribute("type", "host");

        Field hostTitleField = getHostTitleField(entryType);
        for (Map.Entry<Field, String> entry : fieldMap.entrySet()) {
            Field field = entry.getKey();
            String value = entry.getValue();
            if (hostTitleField == field) {
                addJournal(writer, value);
            }
        }
        writePartInformation(writer, parts, fieldMap);

        writer.writeEndElement(); // end relatedItem

        writer.writeStartElement("mods", "typeOfResource", MODS_NAMESPACE_URI);
        writer.writeCharacters("text");
        writer.writeEndElement(); // end typeOfResource
    }

    private Field getHostTitleField(EntryType entryType) {
        String typeName = entryType.getName();
        if ("inbook".equals(typeName) || "incollection".equals(typeName) || "inproceedings".equals(typeName)) {
            return StandardField.BOOKTITLE;
        }

        return StandardField.JOURNAL;
    }

    private void writePartInformation(XMLStreamWriter writer, List<String> parts, Map<Field, String> fieldMap) throws XMLStreamException {
        if (parts.isEmpty()) {
            writer.writeEmptyElement("mods", "part", MODS_NAMESPACE_URI);
        } else {
            writer.writeStartElement("mods", "part", MODS_NAMESPACE_URI);
            for (Map.Entry<Field, String> entry : fieldMap.entrySet()) {
                Field field = entry.getKey();
                String value = entry.getValue();
                if (StandardField.PAGES == field) {
                    addPages(writer, value);
                } else if (StandardField.VOLUME == field) {
                    addDetail(writer, StandardField.VOLUME, value);
                } else if (StandardField.ISSUE == field) {
                    addDetail(writer, StandardField.ISSUE, value);
                }
            }
            writer.writeEndElement(); // end part
        }
    }

    private void trackOriginInformation(List<String> originItems, Field field, String value) {
        if (field.equals(StandardField.YEAR)) {
            originItems.add(value);
        } else if (field.equals(new UnknownField("created"))) {
            originItems.add(value);
        } else if (field.equals(StandardField.MODIFICATIONDATE)) {
            originItems.add(value);
        } else if (field.equals(StandardField.CREATIONDATE)) {
            originItems.add(value);
        } else if (StandardField.PUBLISHER == field) {
            originItems.add(value);
        } else if (field.equals(new UnknownField("issuance"))) {
            originItems.add(value);
        } else if (field.equals(StandardField.ADDRESS)) {
            originItems.add(value);
        } else if (field.equals(StandardField.EDITION)) {
            originItems.add(value);
        }
    }

    private void addPart(List<String> part, String value) {
        part.add(value);
    }

    private void addGenre(XMLStreamWriter writer, EntryType entryType) throws XMLStreamException {
        writer.writeStartElement("mods", "genre", MODS_NAMESPACE_URI);
        writer.writeCharacters(entryType.getName());
        writer.writeEndElement();
    }

    private void addAbstract(XMLStreamWriter writer, String value) throws XMLStreamException {
        writer.writeStartElement("mods", "abstract", MODS_NAMESPACE_URI);
        writer.writeCharacters(value);
        writer.writeEndElement(); // end abstract
    }

    private void addTitle(XMLStreamWriter writer, String value) throws XMLStreamException {
        writer.writeStartElement("mods", "titleInfo", MODS_NAMESPACE_URI);
        writer.writeStartElement("mods", "title", MODS_NAMESPACE_URI);
        writer.writeCharacters(value);
        writer.writeEndElement(); // end title
        writer.writeEndElement(); // end titleInfo
    }

    private void addAffiliation(XMLStreamWriter writer, String value) throws XMLStreamException {
        writer.writeStartElement("mods", "name", MODS_NAMESPACE_URI);
        writer.writeStartElement("mods", "affiliation", MODS_NAMESPACE_URI);
        writer.writeCharacters(value);
        writer.writeEndElement(); // end affiliation
        writer.writeEndElement(); // end name
    }

    private void addLocation(XMLStreamWriter writer, String value) throws XMLStreamException {
        writer.writeStartElement("mods", "location", MODS_NAMESPACE_URI);
        String[] locations = value.split(", ");
        for (String location : locations) {
            writer.writeStartElement("mods", "physicalLocation", MODS_NAMESPACE_URI);
            writer.writeCharacters(location);
            writer.writeEndElement();
        }
        writer.writeEndElement();
    }

    private void addNote(XMLStreamWriter writer, String value) throws XMLStreamException {
        String[] notes = value.split(", ");
        for (String note : notes) {
            writer.writeStartElement("mods", "note", MODS_NAMESPACE_URI);
            writer.writeCharacters(note);
            writer.writeEndElement();
        }
    }

    private void addUrl(XMLStreamWriter writer, String value) throws XMLStreamException {
        String[] urls = value.split(", ");
        writer.writeStartElement("mods", "location", MODS_NAMESPACE_URI);
        for (String url : urls) {
            writer.writeStartElement("mods", "url", MODS_NAMESPACE_URI);
            writer.writeCharacters(url);
            writer.writeEndElement();
        }
        writer.writeEndElement();
    }

    private void addJournal(XMLStreamWriter writer, String value) throws XMLStreamException { // this may also need to be called within second for loop?
        // Start TitleInfoDefinition
        writer.writeStartElement("mods", "titleInfo", MODS_NAMESPACE_URI);

        // Write title element
        writer.writeStartElement("mods", "title", MODS_NAMESPACE_URI);
        writer.writeCharacters(value);
        writer.writeEndElement(); // End title element

        // End TitleInfoDefinition
        writer.writeEndElement(); // End titleInfo element
    }

    private void addLanguage(XMLStreamWriter writer, String value) throws XMLStreamException {
        writer.writeStartElement("mods", "language", MODS_NAMESPACE_URI);
        writer.writeStartElement("mods", "languageTerm", MODS_NAMESPACE_URI);
        writer.writeCharacters(value);
        writer.writeEndElement(); // end languageTerm
        writer.writeEndElement(); // end language
    }

    private void addPages(XMLStreamWriter writer, String value) throws XMLStreamException {
        if (value.contains(DOUBLE_MINUS)) {
            addStartAndEndPage(writer, value, DOUBLE_MINUS);
        } else if (value.contains(MINUS)) {
            addStartAndEndPage(writer, value, MINUS);
        } else {
            BigInteger total = new BigInteger(value);
            writer.writeStartElement("mods", "extent", MODS_NAMESPACE_URI);
            writer.writeStartElement("mods", "total", MODS_NAMESPACE_URI);
            writer.writeCharacters(total.toString());
            writer.writeEndElement();
            writer.writeEndElement();
        }
    }

    private void addKeyWords(XMLStreamWriter writer, String value) throws XMLStreamException {
        String[] keywords = value.split(", ");

        for (String keyword : keywords) {
            writer.writeStartElement("mods", "subject", MODS_NAMESPACE_URI);
            writer.writeStartElement("mods", "topic", MODS_NAMESPACE_URI);
            writer.writeCharacters(keyword);
            writer.writeEndElement();
            writer.writeEndElement();
        }
    }

    // [impl->req~export.mods.names~1]
    private void handleNames(XMLStreamWriter writer, String value, String role) throws XMLStreamException {
        // BibTeX names use "and" as a separator. The shared parser also accepts repeated spaces in pasted lists.
        String names = REPEATED_HORIZONTAL_WHITESPACE.matcher(value).replaceAll(" ");
        for (Author author : AuthorList.parse(names).getNamedAuthors()) {
            writer.writeStartElement("mods", "name", MODS_NAMESPACE_URI);
            String familyName = author.getNamePrefixAndFamilyNameForDisplay();
            String givenName = author.getGivenNameWithOriginalPunctuation()
                                     .or(() -> author.getExplicitGivenNameInitials().filter(initials -> !initials.isEmpty()))
                                     .orElse("");
            String suffix = author.getNameSuffix().orElse("");
            // https://www.loc.gov/standards/mods/userguide/name.html
            if (StringUtil.isInCurlyBrackets(familyName) && givenName.isEmpty() && suffix.isEmpty()) {
                writer.writeAttribute("type", "corporate");
                writeNamePart(writer, "", Author.FORMATTER.format(familyName));
            } else if (familyName.isEmpty() && givenName.isEmpty() && suffix.isEmpty()) {
                // A custom extended name may have no standard BibLaTeX name parts.
                writeNamePart(writer, "", author.getAsBibtex());
            } else {
                writer.writeAttribute("type", "personal");
                writePersonalNameParts(writer, familyName, givenName, suffix);
            }

            writer.writeStartElement("mods", "role", MODS_NAMESPACE_URI);
            writer.writeStartElement("mods", "roleTerm", MODS_NAMESPACE_URI);
            writer.writeAttribute("type", "code");
            writer.writeAttribute("authority", "marcrelator");
            writer.writeCharacters(role);
            writer.writeEndElement();
            writer.writeEndElement();
            writer.writeEndElement();
        }
    }

    private void writePersonalNameParts(XMLStreamWriter writer, String familyName, String givenName, String suffix) throws XMLStreamException {
        if (!familyName.isEmpty()) {
            writeNamePart(writer, "family", familyName);
        }
        if (!givenName.isEmpty()) {
            for (String given : WHITESPACE_PATTERN.split(givenName)) {
                writeNamePart(writer, "given", given);
            }
        }
        if (!suffix.isEmpty()) {
            // termsOfAddress maps to MARC 100/700 $c.
            // https://www.loc.gov/standards/mods/v3/mods2marc-mapping-3-6.html
            writeNamePart(writer, "termsOfAddress", suffix);
        }
    }

    private void writeNamePart(XMLStreamWriter writer, String type, String name) throws XMLStreamException {
        writer.writeStartElement("mods", "namePart", MODS_NAMESPACE_URI);
        if (!type.isEmpty()) {
            writer.writeAttribute("type", type);
        }
        writer.writeCharacters(name);
        writer.writeEndElement();
    }

    private void addIdentifier(XMLStreamWriter writer, Field field, String value) throws XMLStreamException {

        if (new UnknownField("citekey").equals(field)) {
            writer.writeStartElement("mods", "mods", MODS_NAMESPACE_URI);
            writer.writeAttribute("ID", value);
        }
        writer.writeStartElement("mods", "identifier", MODS_NAMESPACE_URI);
        writer.writeAttribute("type", field.getName());
        writer.writeCharacters(value);
        writer.writeEndElement(); // end identifier
    }

    private void addStartAndEndPage(XMLStreamWriter writer, String value, String minus) throws XMLStreamException {
        int minusIndex = value.indexOf(minus);
        String startPage = value.substring(0, minusIndex);
        String endPage = "";
        if (MINUS.equals(minus)) {
            endPage = value.substring(minusIndex + 1);
        } else if (DOUBLE_MINUS.equals(minus)) {
            endPage = value.substring(minusIndex + 2);
        }

        writer.writeStartElement("mods", "extent", MODS_NAMESPACE_URI);
        writer.writeStartElement("mods", "start", MODS_NAMESPACE_URI);
        writer.writeCharacters(startPage);
        writer.writeEndElement();
        writer.writeStartElement("mods", "end", MODS_NAMESPACE_URI);
        writer.writeCharacters(endPage);
        writer.writeEndElement();
        writer.writeEndElement();
    }

    private void addDetail(XMLStreamWriter writer, Field field, String value) throws XMLStreamException {
        writer.writeStartElement("mods", "detail", MODS_NAMESPACE_URI);
        writer.writeAttribute("type", field.getName());
        writer.writeStartElement("mods", "number", MODS_NAMESPACE_URI);
        writer.writeCharacters(value);
        writer.writeEndElement(); // end number
        writer.writeEndElement(); // end detail
    }

    private void addOriginInformation(XMLStreamWriter writer, Field field, String value) throws XMLStreamException {

        if (field.equals(StandardField.YEAR)) {
            addDate(writer, "dateIssued", value);
        } else if (field.equals(new UnknownField("created"))) {
            addDate(writer, "dateCreated", value);
        } else if (field.equals(StandardField.MODIFICATIONDATE)) {
            addDate(writer, "dateModified", value);
        } else if (field.equals(StandardField.CREATIONDATE)) {
            addDate(writer, "dateCaptured", value);
        } else if (StandardField.PUBLISHER == field) {
            writer.writeStartElement("mods", "publisher", MODS_NAMESPACE_URI);
            writer.writeAttribute("xsi", MODS_NAMESPACE_URI, "type", "mods:stringPlusLanguagePlusSupplied");
            writer.writeCharacters(value);
            writer.writeEndElement();
        } else if (field.equals(new UnknownField("issuance"))) {
            writer.writeStartElement("mods", "issuance", MODS_NAMESPACE_URI);
            writer.writeCharacters(value);
            writer.writeEndElement();
        } else if (field.equals(StandardField.ADDRESS)) {
            writer.writeStartElement("mods", "place", MODS_NAMESPACE_URI);
            String[] places = value.split(", ");
            for (String place : places) {
                writer.writeStartElement("mods", "placeTerm", MODS_NAMESPACE_URI);
                writer.writeAttribute("type", "text");
                writer.writeCharacters(place);
                writer.writeEndElement();
            }
            writer.writeEndElement();
        } else if (field.equals(StandardField.EDITION)) {
            writer.writeStartElement("mods", "edition", MODS_NAMESPACE_URI);
            writer.writeCharacters(value);
            writer.writeEndElement();
        }
    }

    private void addDate(XMLStreamWriter writer, String dateName, String value) throws XMLStreamException {
        writer.writeStartElement("mods", dateName, MODS_NAMESPACE_URI);
        writer.writeAttribute("keyDate", "yes");
        writer.writeCharacters(value);
        writer.writeEndElement(); // close date element
    }
}
