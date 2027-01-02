package org.jabref.logic.msbib;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.entry.Author;
import org.jabref.model.entry.AuthorList;
import org.jabref.model.entry.Date;
import org.jabref.model.entry.Month;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/// MSBib entry representation
///
/// @see <a href="http://mahbub.wordpress.com/2007/03/24/details-of-microsoft-office-2007-bibliographic-format-compared-to-bibtex/">ms office 2007 bibliography format compared to bibtex</a>
/// @see <a href="http://mahbub.wordpress.com/2007/03/22/deciphering-microsoft-office-2007-bibliography-format/">deciphering ms office 2007 bibliography format</a>
/// @see <a href="http://www.ecma-international.org/publications/standards/Ecma-376.htm">ECMA Standard</a>
class MSBibEntry {

    /// reduced subset, supports only "CITY , STATE, COUNTRY"
    ///
    /// **\b(\w+)\s?[,]?\s?(\w+)\s?[,]?\s?(\w*)\b**
    ///
    /// WORD SPACE , SPACE WORD SPACE (Can be zero or more) , SPACE WORD (Can be zero or more)
    ///
    /// Matches both single locations (only city) like Berlin and full locations like Stroudsburg, PA, USA
    ///
    /// tested using http://www.regexpal.com/
    private static final Pattern ADDRESS_PATTERN = Pattern.compile("\\b(\\w+)\\s?[,]?\\s?(\\w*)\\s?[,]?\\s?(\\w*)\\b");

    /// A single name of several words, in contrast to a list of persons or a name already split by a comma
    private static final Pattern MULTI_WORD_NAME = Pattern.compile("(?!.*\\sand\\s)[^,;{}]+\\s[^,;{}]+");

    /// The Office schema allows `Corporate` for these roles only. All others have to be a list of persons.
    private static final Set<String> ROLES_ALLOWING_CORPORATE = Set.of("Author", "Performer");

    public Map<String, String> fields = new HashMap<>();

    public List<MsBibAuthor> authors = List.of();
    public List<MsBibAuthor> bookAuthors = List.of();
    public List<MsBibAuthor> editors = List.of();
    public List<MsBibAuthor> translators = List.of();
    public List<MsBibAuthor> producerNames = List.of();
    public List<MsBibAuthor> composers = List.of();
    public List<MsBibAuthor> conductors = List.of();
    public List<MsBibAuthor> performers = List.of();
    public List<MsBibAuthor> writers = List.of();
    public List<MsBibAuthor> directors = List.of();
    public List<MsBibAuthor> compilers = List.of();
    public List<MsBibAuthor> interviewers = List.of();
    public List<MsBibAuthor> interviewees = List.of();
    public List<MsBibAuthor> inventors = List.of();

    public List<MsBibAuthor> counsels = List.of();

    public PageNumbers pages = new PageNumbers("");
    public String standardNumber = "";
    public String address = "";
    public String conferenceName = "";
    public String thesisType = "";
    public String internetSiteTitle = "";
    public String dateAccessed = "";
    public String publicationTitle = "";
    public String albumTitle = "";
    public String broadcastTitle = "";
    public String year = "";
    public String month = "";
    public String day = "";
    public String number = "";
    public String patentNumber = "";

    public String journalName = "";

    public MSBibEntry() {
        // empty
    }

    /// Create a new [MSBibEntry] to import from an XML element
    public MSBibEntry(Element entry) {
        populateFromXml(entry);
    }

    public String getType() {
        return fields.getOrDefault("SourceType", "");
    }

    public String getCiteKey() {
        return fields.getOrDefault("Tag", "");
    }

    private Optional<String> getXmlElementTextContent(String name, Element entry) {
        NodeList nodeLst = entry.getElementsByTagNameNS("*", name);
        if (nodeLst.getLength() == 0) {
            return Optional.empty();
        }
        return Optional.of(nodeLst.item(0).getTextContent());
    }

    private void populateFromXml(Element entry) {
        for (int i = 0; i < entry.getChildNodes().getLength(); i++) {
            Node node = entry.getChildNodes().item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE) {
                fields.put(node.getLocalName(), node.getTextContent());
            }
        }

        // The export uses the LaTeX-free field content, which writes "--" as en dash and "---" as em dash
        getXmlElementTextContent("Pages", entry).ifPresent(text -> pages = new PageNumbers(text.replace("\u2014", "---").replace("\u2013", "--")));
        standardNumber = getXmlElementTextContent("StandardNumber", entry).orElse("");
        conferenceName = getXmlElementTextContent("ConferenceName", entry).orElse("");

        String city = getXmlElementTextContent("City", entry).orElse("");
        String state = getXmlElementTextContent("StateProvince", entry).orElse("");
        String country = getXmlElementTextContent("CountryRegion", entry).orElse("");

        address = Stream.of(city, state, country)
                        .map(String::trim)
                        .filter(part -> !part.isEmpty())
                        .collect(Collectors.joining(", "));

        if ("Patent".equalsIgnoreCase(getType())) {
            number = getXmlElementTextContent("PatentNumber", entry).orElse("");
        } else {
            number = getXmlElementTextContent("Number", entry).orElse("");
        }
        thesisType = getXmlElementTextContent("ThesisType", entry).orElse("");
        journalName = getXmlElementTextContent("JournalName", entry).orElse("");
        month = getXmlElementTextContent("Month", entry).orElse("");
        internetSiteTitle = getXmlElementTextContent("InternetSiteTitle", entry).orElse("");

        Optional<Date> parsedDateAccessed = Date.parse(getXmlElementTextContent("YearAccessed", entry),
                getXmlElementTextContent("MonthAccessed", entry),
                getXmlElementTextContent("DayAccessed", entry));

        parsedDateAccessed.map(Date::getNormalized).ifPresent(date -> dateAccessed = date);

        NodeList nodeLst = entry.getElementsByTagNameNS("*", "Author");
        if (nodeLst.getLength() > 0) {
            getAuthors((Element) nodeLst.item(0));
        }
    }

    private void getAuthors(Element authorsElem) {
        authors = getSpecificAuthors("Author", authorsElem);
        bookAuthors = getSpecificAuthors("BookAuthor", authorsElem);
        editors = getSpecificAuthors("Editor", authorsElem);
        translators = getSpecificAuthors("Translator", authorsElem);
        producerNames = getSpecificAuthors("ProducerName", authorsElem);
        composers = getSpecificAuthors("Composer", authorsElem);
        conductors = getSpecificAuthors("Conductor", authorsElem);
        performers = getSpecificAuthors("Performer", authorsElem);
        writers = getSpecificAuthors("Writer", authorsElem);
        directors = getSpecificAuthors("Director", authorsElem);
        compilers = getSpecificAuthors("Compiler", authorsElem);
        interviewers = getSpecificAuthors("Interviewer", authorsElem);
        interviewees = getSpecificAuthors("Interviewee", authorsElem);
        inventors = getSpecificAuthors("Inventor", authorsElem);
        counsels = getSpecificAuthors("Counsel", authorsElem);
    }

    private List<MsBibAuthor> getSpecificAuthors(String type, Element authors) {
        NodeList nodeLst = authors.getElementsByTagNameNS("*", type);
        if (nodeLst.getLength() <= 0) {
            return List.of();
        }
        Element role = (Element) nodeLst.item(0);
        String corporate = getXmlElementTextContent("Corporate", role).orElse("").trim();
        if (!corporate.isEmpty()) {
            return List.of(new MsBibAuthor(new Author(null, null, null, "{" + corporate + "}", null), true));
        }
        nodeLst = role.getElementsByTagNameNS("*", "NameList");
        if (nodeLst.getLength() <= 0) {
            return List.of();
        }
        NodeList person = ((Element) nodeLst.item(0)).getElementsByTagNameNS("*", "Person");
        if (person.getLength() <= 0) {
            return List.of();
        }

        List<MsBibAuthor> result = new ArrayList<>();
        for (int i = 0; i < person.getLength(); i++) {
            Element personElement = (Element) person.item(i);
            String firstName = getXmlElementTextContent("First", personElement).orElse("");
            String middleName = getXmlElementTextContent("Middle", personElement).orElse("");
            String lastName = getXmlElementTextContent("Last", personElement).orElse("").trim();
            String givenName = (firstName + " " + middleName).trim();

            // Without a given name, only braces keep the words together. BibTeX cannot distinguish such a person from an
            // organization. Thus, a single author is exported as `Corporate` afterwards, which keeps the name itself.
            // A trailing comma ("García Márquez,") is no alternative, because it gets lost when names are normalized.
            if (givenName.isEmpty() && MULTI_WORD_NAME.matcher(lastName).matches()) {
                lastName = "{" + lastName + "}";
            }
            // The comma keeps last names consisting of several words together
            String separator = lastName.isEmpty() || givenName.isEmpty() ? "" : ", ";
            AuthorList authorList = AuthorList.parse(lastName + separator + givenName);
            for (Author author : authorList.getAuthors()) {
                result.add(new MsBibAuthor(author));
            }
        }

        return result;
    }

    /// Gets the dom representation for one entry, used for export
    ///
    /// @param document XmlDocument
    /// @return XmlElement representation of one entry
    public Element getEntryDom(Document document) {
        Element rootNode = document.createElementNS(MSBibDatabase.NAMESPACE, MSBibDatabase.PREFIX + "Source");

        for (Map.Entry<String, String> entry : fields.entrySet()) {
            addField(document, rootNode, entry.getKey(), entry.getValue());
        }

        addDateAccessedFields(document, rootNode);

        Element allAuthors = document.createElementNS(MSBibDatabase.NAMESPACE, MSBibDatabase.PREFIX + "Author");

        addAuthor(document, allAuthors, "Author", authors);
        addAuthor(document, allAuthors, "BookAuthor", bookAuthors);
        addAuthor(document, allAuthors, "Editor", editors);
        addAuthor(document, allAuthors, "Translator", translators);
        addAuthor(document, allAuthors, "ProducerName", producerNames);
        addAuthor(document, allAuthors, "Composer", composers);
        addAuthor(document, allAuthors, "Conductor", conductors);
        addAuthor(document, allAuthors, "Performer", performers);
        addAuthor(document, allAuthors, "Writer", writers);
        addAuthor(document, allAuthors, "Director", directors);
        addAuthor(document, allAuthors, "Compiler", compilers);
        addAuthor(document, allAuthors, "Interviewer", interviewers);
        addAuthor(document, allAuthors, "Interviewee", interviewees);
        addAuthor(document, allAuthors, "Inventor", inventors);
        addAuthor(document, allAuthors, "Counsel", counsels);

        rootNode.appendChild(allAuthors);

        addNonEmptyField(document, rootNode, "Pages", pages.toString("-"));
        addNonEmptyField(document, rootNode, "Year", year);
        addNonEmptyField(document, rootNode, "Month", month);
        addNonEmptyField(document, rootNode, "Day", day);

        addNonEmptyField(document, rootNode, "JournalName", journalName);
        addNonEmptyField(document, rootNode, "PatentNumber", patentNumber);

        addNonEmptyField(document, rootNode, "Number", number);

        addNonEmptyField(document, rootNode, "StandardNumber", standardNumber);
        addNonEmptyField(document, rootNode, "ConferenceName", conferenceName);

        addAddress(document, rootNode, address);

        addNonEmptyField(document, rootNode, "ThesisType", thesisType);
        addNonEmptyField(document, rootNode, "InternetSiteTitle", internetSiteTitle);

        addNonEmptyField(document, rootNode, "PublicationTitle", publicationTitle);
        addNonEmptyField(document, rootNode, "AlbumTitle", albumTitle);
        addNonEmptyField(document, rootNode, "BroadcastTitle", broadcastTitle);

        return rootNode;
    }

    private void addField(Document document, Element parent, String name, String value) {
        Element elem = document.createElementNS(MSBibDatabase.NAMESPACE, MSBibDatabase.PREFIX + name);
        elem.appendChild(document.createTextNode(StringUtil.stripNonValidXMLCharacters(value)));
        parent.appendChild(elem);
    }

    private void addNonEmptyField(Document document, Element parent, String name, String value) {
        if (!value.isEmpty()) {
            addField(document, parent, name, value);
        }
    }

    // Add authors for export
    private void addAuthor(Document document, Element allAuthors, String entryName, List<MsBibAuthor> authorsLst) {
        if (authorsLst.isEmpty()) {
            return;
        }
        Element authorTop = document.createElementNS(MSBibDatabase.NAMESPACE, MSBibDatabase.PREFIX + entryName);

        Optional<MsBibAuthor> personName = authorsLst.stream()
                                                     .filter(MsBibAuthor::isCorporate)
                                                     .findFirst();
        if (personName.isPresent() && ROLES_ALLOWING_CORPORATE.contains(entryName)) {
            MsBibAuthor person = personName.get();
            Element corporate = document.createElementNS(MSBibDatabase.NAMESPACE,
                    MSBibDatabase.PREFIX + "Corporate");
            corporate.setTextContent(person.getLastName());
            authorTop.appendChild(corporate);
        } else {
            Element nameList = document.createElementNS(MSBibDatabase.NAMESPACE, MSBibDatabase.PREFIX + "NameList");
            for (MsBibAuthor name : authorsLst) {
                Element person = document.createElementNS(MSBibDatabase.NAMESPACE, MSBibDatabase.PREFIX + "Person");
                addField(document, person, "Last", name.getLastName());
                addNonEmptyField(document, person, "First", name.getFirstName());
                addNonEmptyField(document, person, "Middle", name.getMiddleName());
                nameList.appendChild(person);
            }
            authorTop.appendChild(nameList);
        }
        allAuthors.appendChild(authorTop);
    }

    private void addDateAccessedFields(Document document, Element rootNode) {
        Optional<Date> parsedDateAcesseField = Date.parse(dateAccessed);
        parsedDateAcesseField.flatMap(Date::getYear)
                             .map(Object::toString)
                             .ifPresent(yearAccessed -> addField(document, rootNode, "Year" + "Accessed", yearAccessed));

        parsedDateAcesseField.flatMap(Date::getMonth)
                             .map(Month::getFullName)
                             .ifPresent(monthAccessed -> addField(document, rootNode, "Month" + "Accessed", monthAccessed));
        parsedDateAcesseField.flatMap(Date::getDay)
                             .map(Object::toString)
                             .ifPresent(dayAccessed -> addField(document, rootNode, "Day" + "Accessed", dayAccessed));
    }

    private void addAddress(Document document, Element parent, String addressToSplit) {
        if (addressToSplit.isEmpty()) {
            return;
        }

        Matcher matcher = ADDRESS_PATTERN.matcher(addressToSplit);

        if (addressToSplit.contains(",") && matcher.matches() && (matcher.groupCount() >= 3)) {
            addField(document, parent, "City", matcher.group(1));
            addField(document, parent, "StateProvince", matcher.group(2));
            addField(document, parent, "CountryRegion", matcher.group(3));
        } else {
            addField(document, parent, "City", addressToSplit);
        }
    }
}
