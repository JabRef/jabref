package org.jabref.logic.msbib;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/// Microsoft Word bibliography.
/// The class is used both for import and export
/// See http://www.ecma-international.org/publications/standards/Ecma-376.htm
public class MSBibDatabase {

    public static final String NAMESPACE = "http://schemas.openxmlformats.org/officeDocument/2006/bibliography";
    public static final String PREFIX = "b:";

    private static final Logger LOGGER = LoggerFactory.getLogger(MSBibDatabase.class);

    private final Optional<DocumentBuilderFactory> factory;

    private Set<MSBibEntry> entriesForExport;

    /// Creates a [MSBibDatabase] for **import**
    public MSBibDatabase() {
        entriesForExport = new HashSet<>();
        factory = createDocumentBuilderFactory();
    }

    /// Creates a new [MSBibDatabase] for **export**.
    /// Directly converts the given entries.
    ///
    /// @param database The bib database
    /// @param entries  List of [BibEntry]
    public MSBibDatabase(BibDatabase database, List<BibEntry> entries) {
        this();
        List<BibEntry> resolvedEntries;
        if (entries == null) {
            resolvedEntries = database.resolveForStrings(database.getEntries(), false);
        } else {
            resolvedEntries = database.resolveForStrings(entries, false);
        }
        setEntriesForExport(resolvedEntries);
    }

    private static Optional<DocumentBuilderFactory> createDocumentBuilderFactory() {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try {
            // [impl->req~import.xml-external-entities~1]
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return Optional.of(factory);
        } catch (ParserConfigurationException e) {
            LOGGER.error("Could not configure MSBib XML parser", e);
            return Optional.empty();
        }
    }

    /// Imports entries from an office XML file
    ///
    /// @return List of [BibEntry]
    public List<BibEntry> importEntriesFromXml(BufferedReader reader) {
        entriesForExport = new HashSet<>();
        Document inputDocument;
        try {
            DocumentBuilder documentBuilder = factory.orElseThrow(ParserConfigurationException::new).newDocumentBuilder();
            inputDocument = documentBuilder.parse(new InputSource(reader));
        } catch (ParserConfigurationException | SAXException | IOException e) {
            LOGGER.debug("Could not parse document", e);
            return List.of();
        }
        NodeList rootList = inputDocument.getElementsByTagNameNS("*", "Sources");
        if (rootList.getLength() == 0) {
            rootList = inputDocument.getElementsByTagNameNS("*", "Sources");
        }
        List<BibEntry> bibitems = new ArrayList<>();
        if (rootList.getLength() == 0) {
            return bibitems;
        }

        NodeList sourceList = ((Element) rootList.item(0)).getElementsByTagNameNS("*", "Source");
        for (int i = 0; i < sourceList.getLength(); i++) {
            MSBibEntry entry = new MSBibEntry((Element) sourceList.item(i));
            entriesForExport.add(entry);
            bibitems.add(BibTeXConverter.convert(entry));
        }

        return bibitems;
    }

    private void setEntriesForExport(List<BibEntry> entriesToAdd) {
        entriesForExport = new HashSet<>();
        for (BibEntry entry : entriesToAdd) {
            MSBibEntry newMods = MSBibConverter.convert(entry);
            entriesForExport.add(newMods);
        }
    }

    public Document getDomForExport() {
        Document document = null;
        try {
            DocumentBuilder documentBuilder = factory.orElseThrow(ParserConfigurationException::new).newDocumentBuilder();
            document = documentBuilder.newDocument();

            Element rootNode = document.createElementNS(NAMESPACE, PREFIX + "Sources");
            rootNode.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns", NAMESPACE);
            rootNode.setAttributeNS("http://www.w3.org/2000/xmlns/",
                    "xmlns:" + PREFIX.substring(0, PREFIX.length() - 1), NAMESPACE);
            rootNode.setAttribute("SelectedStyle", "");

            for (MSBibEntry entry : entriesForExport) {
                Node node = entry.getEntryDom(document);
                rootNode.appendChild(node);
            }
            document.appendChild(rootNode);
        } catch (ParserConfigurationException e) {
            LOGGER.warn("Could not build XML document", e);
        }
        return document;
    }
}
