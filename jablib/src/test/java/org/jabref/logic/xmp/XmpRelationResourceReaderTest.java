package org.jabref.logic.xmp;

import java.util.List;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
class XmpRelationResourceReaderTest {

    private final XmpRelationResourceReader reader = new XmpRelationResourceReader();

    // [utest->req~import.pdf.xmp-url-from-rdf-resource~1]
    @Test
    void readsResourceOfRelationItem() {
        String xmp = xmpWithDescription("""
                <rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/" rdf:about="">
                  <dc:relation>
                    <rdf:Bag>
                      <rdf:li>bibtex/journal/Journal of Testing</rdf:li>
                      <rdf:li rdf:resource="https://adr.github.io/madr/"/>
                    </rdf:Bag>
                  </dc:relation>
                </rdf:Description>
                """);

        assertEquals(List.of("https://adr.github.io/madr/"), reader.readRelationResources(xmp));
    }

    /// xmpbox writes the attribute with a generated prefix bound to the RDF namespace
    // [utest->req~import.pdf.xmp-url-from-rdf-resource~1]
    @Test
    void readsResourceWithOtherPrefixForRdfNamespace() {
        String xmp = xmpWithDescription("""
                <rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/" rdf:about="">
                  <dc:relation>
                    <rdf:Bag>
                      <rdf:li xmlns:ns0="http://www.w3.org/1999/02/22-rdf-syntax-ns#" ns0:resource="https://adr.github.io/madr/"/>
                    </rdf:Bag>
                  </dc:relation>
                </rdf:Description>
                """);

        assertEquals(List.of("https://adr.github.io/madr/"), reader.readRelationResources(xmp));
    }

    // [utest->req~import.pdf.xmp-url-from-rdf-resource~1]
    @Test
    void ignoresResourceOutsideOfRelation() {
        String xmp = xmpWithDescription("""
                <rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/" rdf:about="">
                  <dc:source>
                    <rdf:Bag>
                      <rdf:li rdf:resource="https://adr.github.io/madr/"/>
                    </rdf:Bag>
                  </dc:source>
                </rdf:Description>
                """);

        assertEquals(List.of(), reader.readRelationResources(xmp));
    }

    @Test
    void returnsEmptyListForInvalidXml() {
        assertEquals(List.of(), reader.readRelationResources("<x:xmpmeta"));
    }

    private static String xmpWithDescription(String description) {
        return """
                <x:xmpmeta xmlns:x="adobe:ns:meta/">
                  <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                %s
                  </rdf:RDF>
                </x:xmpmeta>
                """.formatted(description);
    }
}
