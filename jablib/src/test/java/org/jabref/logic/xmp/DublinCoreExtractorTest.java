package org.jabref.logic.xmp;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.schema.DublinCoreSchemaCustom;

import org.apache.xmpbox.XMPMetadata;
import org.apache.xmpbox.schema.DublinCoreSchema;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

@NullMarked
class DublinCoreExtractorTest {

    private static final String URL = "https://adr.github.io/madr/";

    private final XmpUtilShared xmpUtilShared = new XmpUtilShared();
    private final XmpPreferences xmpPreferences = mock(XmpPreferences.class);

    // [utest->req~import.pdf.xmp-url-from-rdf-resource~1]
    @Test
    void extractsUrlFromRelationResource() throws IOException {
        BibEntry entry = extractEntry(List.of(URL), """
                <rdf:li>bibtex/journal/Journal of Testing</rdf:li>
                """);

        assertEquals(new BibEntry()
                        .withField(StandardField.URL, URL)
                        .withField(StandardField.JOURNAL, "Journal of Testing"),
                entry);
    }

    // [utest->req~import.pdf.xmp-url-from-rdf-resource~1]
    @Test
    void relationResourceTakesPrecedenceOverLegacyBibtexUrl() throws IOException {
        BibEntry entry = extractEntry(List.of(URL), """
                <rdf:li>bibtex/url/https://example.org/</rdf:li>
                """);

        assertEquals(Optional.of(URL), entry.getField(StandardField.URL));
    }

    // [utest->req~import.pdf.xmp-url-from-rdf-resource~1]
    @Test
    void extractsUrlFromLegacyBibtexRelation() throws IOException {
        BibEntry entry = extractEntry(List.of(), """
                <rdf:li>bibtex/url/https://adr.github.io/madr/</rdf:li>
                """);

        assertEquals(Optional.of(URL), entry.getField(StandardField.URL));
    }

    // [utest->req~import.pdf.xmp-url-from-rdf-resource~1]
    @Test
    void multipleRelationResourcesKeepLegacyBibtexUrl() throws IOException {
        BibEntry entry = extractEntry(List.of("https://example.org/related", URL), """
                <rdf:li>bibtex/url/https://example.org/</rdf:li>
                """);

        assertEquals(Optional.of("https://example.org/"), entry.getField(StandardField.URL));
    }

    // [utest->req~import.pdf.xmp-url-from-rdf-resource~1]
    @Test
    void multipleRelationResourcesWithoutLegacyBibtexUrlSetNoUrl() throws IOException {
        BibEntry entry = extractEntry(List.of("https://example.org/related", URL), """
                <rdf:li>bibtex/journal/Journal of Testing</rdf:li>
                """);

        assertEquals(new BibEntry()
                        .withField(StandardField.JOURNAL, "Journal of Testing"),
                entry);
    }

    /// Parses an XMP packet whose `dc:relation` bag contains the given `rdf:li` items
    /// in the same way as [XmpUtilReader] does it for a PDF file.
    private BibEntry extractEntry(List<String> relationResources, String relationItems) throws IOException {
        String xmp = """
                <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
                <x:xmpmeta xmlns:x="adobe:ns:meta/">
                  <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                    <rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/" rdf:about="">
                      <dc:relation>
                        <rdf:Bag>
                %s
                        </rdf:Bag>
                      </dc:relation>
                    </rdf:Description>
                  </rdf:RDF>
                </x:xmpmeta>
                <?xpacket end="w"?>
                """.formatted(relationItems);
        XMPMetadata metadata = xmpUtilShared.parseXmpMetadata(new ByteArrayInputStream(xmp.getBytes(StandardCharsets.UTF_8)));
        DublinCoreSchema dcSchema = DublinCoreSchemaCustom.copyDublinCoreSchema(metadata.getDublinCoreSchema());

        return new DublinCoreExtractor(dcSchema, xmpPreferences, new BibEntry(), relationResources).extractBibtexEntry().orElseThrow();
    }
}
