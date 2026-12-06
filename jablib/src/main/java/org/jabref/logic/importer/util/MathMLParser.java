package org.jabref.logic.importer.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.Result;
import javax.xml.transform.Source;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.jabref.architecture.AllowedToUseClassGetResource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@AllowedToUseClassGetResource("to determine the root directory")
public final class MathMLParser {
    private static final Logger LOGGER = LoggerFactory.getLogger(MathMLParser.class);
    private static final String XSLT_FILE_PATH = "/xslt/mathml_latex/mmltex.xsl";

    private static final Optional<TransformerFactory> TRANSFORMER_FACTORY = createTransformerFactory(TransformerFactory.newInstance());

    private MathMLParser() {
        throw new UnsupportedOperationException("Cannot instantiate a utility class");
    }

    // [impl->req~import.xml-input-resources~1]
    static Optional<TransformerFactory> createTransformerFactory(TransformerFactory factory) {
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
            factory.setURIResolver((href, _) -> {
                if (!Set.of("tokens.xsl", "glayout.xsl", "scripts.xsl", "tables.xsl", "entities.xsl", "cmarkup.xsl").contains(href)) {
                    throw new TransformerException("Only bundled MathML stylesheets may be resolved");
                }
                try (InputStream resource = MathMLParser.class.getResourceAsStream("/xslt/mathml_latex/" + href)) {
                    return new StreamSource(Reader.of(new String(resource.readAllBytes(), StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    throw new TransformerException("Could not read bundled MathML stylesheet", e);
                }
            });
            return Optional.of(factory);
        } catch (TransformerConfigurationException | IllegalArgumentException e) {
            LOGGER.error("Could not configure MathML transformation", e);
            return Optional.empty();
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

        try (InputStream xsltResource = MathMLParser.class.getResourceAsStream(XSLT_FILE_PATH)) {
            // extract XML content
            xmlContent = StaxParser.getXMLContent(reader);

            // convert to LaTeX using XSLT file
            Source xmlSource = new StreamSource(Reader.of(xmlContent));

            // No SystemId required, because no relative URLs need to be resolved
            Source xsltSource = new StreamSource(xsltResource, MathMLParser.class.getResource(XSLT_FILE_PATH).toExternalForm());

            Transformer transformer;
            TransformerFactory factory = TRANSFORMER_FACTORY.orElseThrow(() ->
                    new TransformerConfigurationException("MathML transformer factory could not be configured"));
            synchronized (factory) {
                transformer = factory.newTransformer(xsltSource);
            }

            StringWriter writer = new StringWriter();
            Result result = new StreamResult(writer);
            transformer.transform(xmlSource, result);

            latexResult = writer.getBuffer().toString();
        } catch (XMLStreamException
                 | TransformerException
                 | IOException e) {
            LOGGER.error("Could not transform", e);
            return "<Unsupported MathML expression>";
        }
        return latexResult;
    }
}
