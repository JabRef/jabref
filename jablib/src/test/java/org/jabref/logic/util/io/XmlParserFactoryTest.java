package org.jabref.logic.util.io;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.FactoryConfigurationError;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.jabref.logic.util.io.XmlParserFactory.DoctypePolicy;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mockStatic;

@NullMarked
class XmlParserFactoryTest {
    @Test
    void unavailableDomProviderBecomesCheckedBuilderFailure() {
        try (var factories = mockStatic(DocumentBuilderFactory.class)) {
            factories.when(DocumentBuilderFactory::newInstance).thenThrow(new FactoryConfigurationError("Unavailable provider"));

            DocumentBuilderFactory factory = XmlParserFactory.createDocumentBuilderFactory(DoctypePolicy.REJECT);
            assertNull(factory);
            assertThrows(ParserConfigurationException.class, () -> XmlParserFactory.createDocumentBuilder(factory));
        }
    }

    // [utest->req~import.xml-input-resources~1]
    @Test
    void unavailableStaxProviderBecomesCheckedParsingFailure() {
        var failure = new javax.xml.stream.FactoryConfigurationError("Unavailable provider");
        try (var factories = mockStatic(XMLInputFactory.class)) {
            factories.when(XMLInputFactory::newFactory).thenThrow(failure);

            XMLStreamException exception = assertThrows(XMLStreamException.class, XmlParserFactory::createInputFactory);
            assertEquals(failure, exception.getCause());
        }
    }

    // [utest->req~import.xml-external-entities~1]
    @Test
    void rejectingPolicyRejectsInternalDoctype() throws ParserConfigurationException {
        DocumentBuilder builder = XmlParserFactory.createDocumentBuilder(
                XmlParserFactory.createDocumentBuilderFactory(DoctypePolicy.REJECT));
        String xml = "<!DOCTYPE data [<!ENTITY value 'injected'>]><data>&value;</data>";

        assertThrows(SAXException.class, () -> builder.parse(new InputSource(Reader.of(xml))));
    }

    // [utest->req~import.xml-external-entities~1]
    @Test
    void allowingDeclarationDoesNotReadExternalDtd(@TempDir Path tempDir) throws ParserConfigurationException, SAXException, IOException {
        DocumentBuilder builder = XmlParserFactory.createDocumentBuilder(
                XmlParserFactory.createDocumentBuilderFactory(DoctypePolicy.ALLOW_DECLARATION));
        String xml = "<!DOCTYPE data SYSTEM '%s'><data>safe</data>".formatted(tempDir.resolve("missing.dtd").toUri());

        assertEquals("safe", builder.parse(new InputSource(Reader.of(xml))).getDocumentElement().getTextContent());
    }

    // [utest->req~import.xml-external-entities~1]
    @Test
    void allowingDeclarationDoesNotExpandExternalEntities(@TempDir Path tempDir) throws ParserConfigurationException, SAXException, IOException {
        Path secret = tempDir.resolve("secret.txt");
        Files.writeString(secret, "private contents");
        DocumentBuilder builder = XmlParserFactory.createDocumentBuilder(
                XmlParserFactory.createDocumentBuilderFactory(DoctypePolicy.ALLOW_DECLARATION));
        String xml = "<!DOCTYPE data [<!ENTITY value SYSTEM '%s'>]><data>safe&value;</data>".formatted(secret.toUri());

        assertEquals("safe", builder.parse(new InputSource(Reader.of(xml))).getDocumentElement().getTextContent());
    }

    @Test
    void unavailableFactoryCannotCreateBuilder() {
        assertThrows(ParserConfigurationException.class, () -> XmlParserFactory.createDocumentBuilder(null));
    }

    @Test
    void builderResolverRejectsExternalResources() throws ParserConfigurationException {
        DocumentBuilderFactory factory = XmlParserFactory.createDocumentBuilderFactory(DoctypePolicy.ALLOW_DECLARATION);
        assertNotNull(factory);
        // Force resolution to exercise the resolver independently of the factory's blocking settings.
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", true);
        DocumentBuilder builder = XmlParserFactory.createDocumentBuilder(factory);

        SAXException exception = assertThrows(SAXException.class, () -> builder.parse(new InputSource(Reader.of(
                "<!DOCTYPE data SYSTEM 'https://example.com/untrusted.dtd'><data/>"))));
        assertEquals("External XML resources are not allowed", exception.getMessage());
    }

    // [utest->req~import.xml-input-resources~1]
    @Test
    void streamResolverRejectsExternalResources() throws XMLStreamException {
        XMLInputFactory factory = XmlParserFactory.createInputFactory();

        assertThrows(XMLStreamException.class, () -> factory.getXMLResolver().resolveEntity("", "https://example.com/untrusted.dtd", "", ""));
    }

    @Test
    void streamFactoryDoesNotExpandInternalEntity() throws XMLStreamException {
        assertThrows(XMLStreamException.class, () -> readInternalEntity(XmlParserFactory.createInputFactory()));
        XMLInputFactory factory = XmlParserFactory.hardenInputFactory(XMLInputFactory.newDefaultFactory());
        assertThrows(XMLStreamException.class, () -> readInternalEntity(factory));

        factory.setProperty(XMLInputFactory.SUPPORT_DTD, true);
        assertEquals("injected", readInternalEntity(factory));
    }

    private String readInternalEntity(XMLInputFactory factory) throws XMLStreamException {
        XMLStreamReader reader = factory.createXMLStreamReader(Reader.of(
                "<!DOCTYPE data [<!ENTITY value 'injected'>]><data>&value;</data>"));
        try {
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                    return reader.getElementText();
                }
            }
            return "";
        } finally {
            reader.close();
        }
    }

    @Test
    void streamFactoryStillReadsOrdinaryXml() throws XMLStreamException {
        XMLStreamReader reader = XmlParserFactory.createInputFactory().createXMLStreamReader(Reader.of("<data>safe</data>"));
        try {
            reader.nextTag();
            assertEquals("safe", reader.getElementText());
        } finally {
            reader.close();
        }
    }
}
