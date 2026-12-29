package org.jabref.logic.util.io;

import java.io.Reader;
import java.util.function.Consumer;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.FactoryConfigurationError;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerFactory;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xml.sax.SAXException;

/// Shared XML security settings. Callers select whether DOCTYPE declarations are accepted
/// and create a fresh reader or builder for each input.
@NullMarked
public final class XmlParserFactory {
    private static final Logger LOGGER = LoggerFactory.getLogger(XmlParserFactory.class);

    public enum DoctypePolicy {
        ALLOW_DECLARATION,
        REJECT
    }

    private XmlParserFactory() {
    }

    // [impl->req~import.xml-external-entities~1,req~import.xml-input-resources~1]
    public static @Nullable DocumentBuilderFactory createDocumentBuilderFactory(DoctypePolicy policy) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", policy == DoctypePolicy.REJECT);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory;
        } catch (ParserConfigurationException | IllegalArgumentException | UnsupportedOperationException | FactoryConfigurationError e) {
            LOGGER.error("Could not configure XML parser with DOCTYPE policy {}", policy, e);
            return null;
        }
    }

    public static DocumentBuilder createDocumentBuilder(@Nullable DocumentBuilderFactory factory) throws ParserConfigurationException {
        if (factory == null) {
            throw new ParserConfigurationException("XML parser factory could not be configured");
        }
        DocumentBuilder builder;
        synchronized (factory) {
            builder = factory.newDocumentBuilder();
        }
        builder.setEntityResolver((_, _) -> {
            throw new SAXException("External XML resources are not allowed");
        });
        return builder;
    }

    // [impl->req~import.xml-input-resources~1]
    public static XMLInputFactory createInputFactory() throws XMLStreamException {
        return createInputFactory(_ -> {
        });
    }

    /// Apply parser-specific settings as part of the guarded StAX setup.
    public static XMLInputFactory createInputFactory(Consumer<XMLInputFactory> configure) throws XMLStreamException {
        try {
            XMLInputFactory factory = hardenInputFactory(XMLInputFactory.newFactory());
            configure.accept(factory);
            return factory;
        } catch (IllegalArgumentException | UnsupportedOperationException | javax.xml.stream.FactoryConfigurationError e) {
            throw new XMLStreamException("Could not configure XML parser", e);
        }
    }

    public static @Nullable XMLInputFactory tryCreateInputFactory() {
        return tryCreateInputFactory(_ -> {
        });
    }

    /// Returns `null` on setup failure so importers can still be registered.
    public static @Nullable XMLInputFactory tryCreateInputFactory(Consumer<XMLInputFactory> configure) {
        try {
            return createInputFactory(configure);
        } catch (XMLStreamException e) {
            LOGGER.error("Could not initialize XML importer", e);
            return null;
        }
    }

    public static XMLStreamReader createStreamReader(@Nullable XMLInputFactory factory, Reader input) throws XMLStreamException {
        if (factory == null) {
            throw new XMLStreamException("XML parser factory could not be configured");
        }
        synchronized (factory) {
            return factory.createXMLStreamReader(input);
        }
    }

    static XMLInputFactory hardenInputFactory(XMLInputFactory factory) {
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setXMLResolver((_, _, _, _) -> {
            throw new XMLStreamException("External XML resources are not allowed");
        });
        return factory;
    }

    public static void hardenTransformerFactory(TransformerFactory factory) throws TransformerConfigurationException {
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
    }
}
