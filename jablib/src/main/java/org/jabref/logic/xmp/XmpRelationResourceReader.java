package org.jabref.logic.xmp;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.jabref.logic.util.io.XMLUtil;

import org.apache.xmpbox.XmpConstants;
import org.apache.xmpbox.schema.DublinCoreSchema;
import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/// Reads the `rdf:resource` attributes of the `dc:relation` items of an XMP packet.
///
/// RDF serializes a URL as a resource (`<rdf:li rdf:resource="https://..."/>`) and not as a literal,
/// see <https://www.w3.org/TR/rdf-syntax-grammar/#section-Syntax-list-elements>.
/// The [org.apache.xmpbox.xml.DomXmpParser] drops `rdf:` attributes of `rdf:li` elements,
/// therefore the raw XML is read here.
@NullMarked
public class XmpRelationResourceReader {

    private static final Logger LOGGER = LoggerFactory.getLogger(XmpRelationResourceReader.class);

    private static final String DISALLOW_DOCTYPE_DECLARATION = "http://apache.org/xml/features/disallow-doctype-decl";
    private static final String DUBLIN_CORE_NAMESPACE = "http://purl.org/dc/elements/1.1/";
    private static final String RDF_RESOURCE = "resource";

    /// @param xmp the XMP packet as XML
    /// @return the non-blank resources in document order, or an empty list if the XML cannot be parsed
    // [impl->req~import.pdf.xmp-url-from-rdf-resource~1]
    public List<String> readRelationResources(String xmp) {
        Document document;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(DISALLOW_DOCTYPE_DECLARATION, true);
            factory.setNamespaceAware(true);
            document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xmp)));
        } catch (ParserConfigurationException | SAXException | IOException e) {
            LOGGER.debug("Could not parse XMP packet to read relation resources", e);
            return List.of();
        }

        return XMLUtil.asList(document.getElementsByTagNameNS(DUBLIN_CORE_NAMESPACE, DublinCoreSchema.RELATION)).stream()
                      .map(Element.class::cast)
                      .flatMap(relation -> XMLUtil.asList(relation.getElementsByTagNameNS(XmpConstants.RDF_NAMESPACE, XmpConstants.LIST_NAME)).stream())
                      .map(item -> ((Element) item).getAttributeNS(XmpConstants.RDF_NAMESPACE, RDF_RESOURCE))
                      .filter(resource -> !resource.isBlank())
                      .toList();
    }
}
