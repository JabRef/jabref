package org.jabref.logic.importer.fileformat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.Optional;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.jabref.logic.importer.Importer;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.msbib.MSBibDatabase;
import org.jabref.logic.util.StandardFileType;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/// Importer for the MS Office 2007 XML bibliography format
@NullMarked
public class MsBibImporter extends Importer {

    private static final Logger LOGGER = LoggerFactory.getLogger(MsBibImporter.class);
    private static final String DISABLEDTD = "http://apache.org/xml/features/disallow-doctype-decl";
    private static final String DISABLEEXTERNALDTD = "http://apache.org/xml/features/nonvalidating/load-external-dtd";
    private final Optional<DocumentBuilderFactory> documentBuilderFactory = makeSafeDocBuilderFactory(DocumentBuilderFactory.newInstance());

    /// The correct behavior is to return false if it is certain that the file is
    /// not of the MsBib type, and true otherwise. Returning true is the safe choice
    /// if not certain.
    @Override
    public boolean isRecognizedFormat(Reader reader) throws IOException {
        Document docin;
        try {
            DocumentBuilder dbuild = documentBuilderFactory.orElseThrow(ParserConfigurationException::new).newDocumentBuilder();
            dbuild.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException exception) throws SAXException {
                    // ignore warnings
                }

                @Override
                public void fatalError(SAXParseException exception) throws SAXException {
                    throw exception;
                }

                @Override
                public void error(SAXParseException exception) throws SAXException {
                    throw exception;
                }
            });

            docin = dbuild.parse(new InputSource(reader));
        } catch (SAXException | ParserConfigurationException e) {
            LOGGER.debug("Could not recognize MSBib XML", e);
            return false;
        }
        return (docin == null) || docin.getDocumentElement().getTagName().contains("Sources");
    }

    @Override
    public ParserResult importDatabase(@NonNull BufferedReader reader) throws IOException {
        MSBibDatabase dbase = new MSBibDatabase();
        return new ParserResult(dbase.importEntriesFromXml(reader));
    }

    @Override
    public String getId() {
        return "msbib";
    }

    @Override
    public String getName() {
        return "MSBib";
    }

    @Override
    public StandardFileType getFileType() {
        return StandardFileType.XML;
    }

    @Override
    public String getDescription() {
        return Localization.lang("Importer for the MS Office 2007 XML bibliography format.");
    }

    private static Optional<DocumentBuilderFactory> makeSafeDocBuilderFactory(DocumentBuilderFactory factory) {
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature(DISABLEDTD, true);
            factory.setFeature(DISABLEEXTERNALDTD, false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return Optional.of(factory);
        } catch (ParserConfigurationException e) {
            LOGGER.error("Could not configure MSBib format recognition", e);
            return Optional.empty();
        }
    }
}
