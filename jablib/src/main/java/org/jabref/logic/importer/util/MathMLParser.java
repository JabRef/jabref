package org.jabref.logic.importer.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringWriter;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.Result;
import javax.xml.transform.Source;
import javax.xml.transform.Templates;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.TransformerFactoryConfigurationError;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.jabref.architecture.AllowedToUseClassGetResource;
import org.jabref.logic.util.io.XmlParserFactory;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@AllowedToUseClassGetResource("to determine the root directory")
public final class MathMLParser {
    private static final Logger LOGGER = LoggerFactory.getLogger(MathMLParser.class);
    private static final String XSLT_FILE_PATH = "/xslt/mathml_latex/mmltex.xsl";

    private static final @Nullable Templates TEMPLATES = createTemplates(XSLT_FILE_PATH);

    private MathMLParser() {
        throw new UnsupportedOperationException("Cannot instantiate a utility class");
    }

    // [impl->req~import.xml-input-resources~1]
    static Optional<TransformerFactory> createTransformerFactory(TransformerFactory factory) {
        try {
            XmlParserFactory.hardenTransformerFactory(factory);
            factory.setURIResolver((href, _) -> {
                if (!Set.of("tokens.xsl", "glayout.xsl", "scripts.xsl", "tables.xsl", "entities.xsl", "cmarkup.xsl").contains(href)) {
                    throw new TransformerException("Only bundled MathML stylesheets may be resolved");
                }
                return readStylesheet("/xslt/mathml_latex/" + href);
            });
            return Optional.of(factory);
        } catch (TransformerConfigurationException | IllegalArgumentException e) {
            LOGGER.error("Could not configure MathML transformation", e);
            return Optional.empty();
        }
    }

    static @Nullable Templates createTemplates(String resourcePath) {
        return createTemplates(resourcePath, TransformerFactory::newInstance);
    }

    static @Nullable Templates createTemplates(String resourcePath, Supplier<TransformerFactory> factorySupplier) {
        try {
            @Nullable TransformerFactory factory = createTransformerFactory(factorySupplier.get()).orElse(null);
            if (factory == null) {
                return null;
            }
            return factory.newTemplates(readStylesheet(resourcePath));
        } catch (TransformerException | TransformerFactoryConfigurationError e) {
            LOGGER.error("Could not configure bundled MathML stylesheets", e);
            return null;
        }
    }

    static Source readStylesheet(String resourcePath) throws TransformerException {
        @Nullable URL resourceUrl = MathMLParser.class.getResource(resourcePath);
        if (resourceUrl == null) {
            throw new TransformerException("Bundled MathML stylesheet is missing: " + resourcePath);
        }
        try (InputStream resource = resourceUrl.openStream()) {
            return new StreamSource(Reader.of(new String(resource.readAllBytes(), StandardCharsets.UTF_8)), resourceUrl.toExternalForm());
        } catch (IOException e) {
            throw new TransformerException("Could not read bundled MathML stylesheet", e);
        }
    }

    /// Parses the MathML element into its corresponding
    /// LaTeX representation, using an XSLT transformation file
    ///
    /// @param reader the stream reader
    /// @return Returns the LaTeX representation
    public static String parse(XMLStreamReader reader) {
        String xmlContent = "";
        String latexResult;

        try {
            // extract XML content
            xmlContent = StaxParser.getXMLContent(reader);

            // convert to LaTeX using XSLT file
            Source xmlSource = new StreamSource(Reader.of(xmlContent));

            @Nullable Templates templates = TEMPLATES;
            if (templates == null) {
                throw new TransformerConfigurationException("MathML templates could not be configured");
            }
            Transformer transformer = templates.newTransformer();
            transformer.setURIResolver((_, _) -> {
                throw new TransformerException("External XML resources are not allowed");
            });

            StringWriter writer = new StringWriter();
            Result result = new StreamResult(writer);
            transformer.transform(xmlSource, result);

            latexResult = writer.getBuffer().toString();
        } catch (XMLStreamException
                 | TransformerException e) {
            LOGGER.error("Could not transform", e);
            return "<Unsupported MathML expression>";
        }
        return latexResult;
    }
}
