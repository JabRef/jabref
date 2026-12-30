package org.jabref.logic.importer.fileformat.pdf;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javafx.collections.FXCollections;

import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.util.GrobidPreferences;
import org.jabref.logic.util.PdfUtils;
import org.jabref.logic.xmp.XmpPreferences;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.entry.types.UnknownEntryType;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/// Tests for [PdfMergeMetadataImporter] that work without network access, complementing
/// [PdfMergeMetadataImporterTest] (which is tagged as fetcher test and thus not run by default).
///
/// The cross-check logic under test lives in [PdfAuthorCrossCheck], but is exercised here through the
/// merge importer, which is where it takes effect.
@NullMarked
class PdfMergeMetadataImporterOfflineTest {

    private static final String DOCUMENT_TEXT = """
            A Study of Placeholder Metadata in Automated Testing
            Alice Doe, Bob Smith, Carol Roe, and Dave Poe
            Institute of Placeholder Studies, Example University
            Abstract. This text exists only to exercise the author cross-check.
            """;

    /// Single creator-style candidate (as produced from PDF document properties): a Misc entry without a
    /// citation key. Its author survives only when confirmed by the document text; an empty expected value
    /// means it is dropped. Columns: author | leadingPagesText | expectedAuthor (an empty leadingPagesText
    /// column models a PDF whose text could not be extracted).
    // [utest->req~import.pdf.author-confirmed-by-text~1]
    // [utest->req~import.pdf.author-preserved-without-text~1,req~import.pdf.author-unconfirmed-single-removed~1]
    // [utest->req~import.pdf.author-unconfirmed-multiple-retained~1]
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            Doe, Alice                  | Alice Doe, Bob Smith, Example University Testing Lab | Doe, Alice
            Void, Eve                   | Alice Doe, Bob Smith, Example University Testing Lab |
            Test, Carol                 | Alice Doe, Bob Smith, Example University Testing Lab |
            Void, Eve and Null, Mallory | Alice Doe, Bob Smith, Example University Testing Lab | Void, Eve and Null, Mallory
            Void, Eve                   |                                                     | Void, Eve
            Void, Eve et al.            | Alice Doe and others, Example University            |
            Void, Eve                   | Eve Adams and Bob Smith, Example University          |
            van der Berg, Anna          | Anna van der Berg, Example University               | van der Berg, Anna
            May, John                   | John Doe wrote what may happen, Example University   |
            Connor, Eve                 | A study by Sean O'Connor, Example University         |
            O\u2019Connor, Sean         | A study by SEAN O'CONNOR, Example University         | O\u2019Connor, Sean
            """)
    void singleCreatorCandidateAuthorIsCrossCheckedAgainstText(String author, @Nullable String leadingPagesText, @Nullable String expectedAuthor) {
        BibEntry candidate = new BibEntry().withField(StandardField.AUTHOR, author);

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(candidate), Optional.ofNullable(leadingPagesText).orElse(""));

        assertEquals(Optional.ofNullable(expectedAuthor), merged.getField(StandardField.AUTHOR));
    }

    @Test
    void unconfirmedAuthorIsReplacedByBylineEndingInOthers() {
        BibEntry documentInformation = new BibEntry()
                .withField(StandardField.AUTHOR, "Void, Eve");
        BibEntry content = new BibEntry(StandardEntryType.InProceedings)
                .withField(StandardField.AUTHOR, "Alice Doe and others");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(documentInformation, content), DOCUMENT_TEXT);

        assertEquals(Optional.of("Alice Doe and others"), merged.getField(StandardField.AUTHOR));
    }

    // [utest->req~import.pdf.author-best-confirmed-candidate~1]
    @Test
    void authorAbsentFromDocumentTextIsReplacedByConfirmedCandidate() {
        BibEntry documentInformation = new BibEntry()
                .withField(StandardField.AUTHOR, "Void, Eve");
        BibEntry content = new BibEntry(StandardEntryType.InProceedings)
                .withField(StandardField.AUTHOR, "Doe, Alice and Smith, Bob and Roe, Carol and Poe, Dave");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(documentInformation, content), DOCUMENT_TEXT);

        assertEquals(Optional.of("Doe, Alice and Smith, Bob and Roe, Carol and Poe, Dave"),
                merged.getField(StandardField.AUTHOR));
    }

    // [utest->req~import.pdf.author-best-confirmed-candidate~1]
    @Test
    void candidateWithMoreConfirmedFamilyNamesWins() {
        BibEntry documentInformation = new BibEntry().withField(StandardField.AUTHOR, "Void, Eve");
        BibEntry oneConfirmedName = new BibEntry().withField(StandardField.AUTHOR, "Doe, Alice");
        BibEntry twoConfirmedNames = new BibEntry().withField(StandardField.AUTHOR, "Doe, Alice and Smith, Bob");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(
                List.of(documentInformation, oneConfirmedName, twoConfirmedNames), DOCUMENT_TEXT);

        assertEquals(twoConfirmedNames.getField(StandardField.AUTHOR), merged.getField(StandardField.AUTHOR));
    }

    // [utest->req~import.pdf.author-best-confirmed-candidate~1]
    @Test
    void equallyConfirmedCandidatesKeepImportPriority() {
        BibEntry documentInformation = new BibEntry().withField(StandardField.AUTHOR, "Void, Eve");
        BibEntry earlier = new BibEntry().withField(StandardField.AUTHOR, "Doe, Alice");
        BibEntry later = new BibEntry().withField(StandardField.AUTHOR, "Smith, Bob");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(
                List.of(documentInformation, earlier, later), DOCUMENT_TEXT);

        assertEquals(earlier.getField(StandardField.AUTHOR), merged.getField(StandardField.AUTHOR));
    }

    @Test
    void authorConfirmedDespiteDiacriticsAndHyphenationDifferences() {
        BibEntry documentInformation = new BibEntry()
                .withField(StandardField.AUTHOR, "Fünkel, Bob");
        String hyphenatedText = "A placeholder method developed by Bob Fün-\nkel in the lab.";

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(documentInformation), hyphenatedText);

        assertEquals(Optional.of("Fünkel, Bob"), merged.getField(StandardField.AUTHOR));
    }

    @Test
    void authorConfirmedByRawTokenWhenNameParsingFails() {
        // Separator characters from broken XMP decoding keep AuthorList from finding proper family names;
        // the raw words of the value still occur in the text and must count as confirmation
        BibEntry xmpMetadata = new BibEntry()
                .withField(StandardField.AUTHOR, "Alice DoeⰠ﻿Bob SmithⰠ﻿Carol RoeⰠ");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(xmpMetadata),
                "A grey literature review by Alice Doe, Bob Smith, and Carol Roe.");

        assertEquals(Optional.of("Alice DoeⰠ﻿Bob SmithⰠ﻿Carol RoeⰠ"),
                merged.getField(StandardField.AUTHOR));
    }

    // [utest->req~import.pdf.author-preserved-with-citation-key~1]
    @Test
    void unconfirmedAuthorFromEntryWithCitationKeyIsKept() {
        BibEntry jabRefWrittenMetadata = new BibEntry()
                .withCitationKey("Void2020")
                .withField(StandardField.AUTHOR, "Void, Eve");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(jabRefWrittenMetadata), DOCUMENT_TEXT);

        assertEquals(Optional.of("Void, Eve"), merged.getField(StandardField.AUTHOR));
    }

    // [utest->req~import.pdf.author-preserved-with-entry-type~1]
    @Test
    void unconfirmedAuthorFromEntryWithExplicitTypeIsKept() {
        BibEntry jabRefWrittenMetadata = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Void, Eve");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(jabRefWrittenMetadata), DOCUMENT_TEXT);

        assertEquals(Optional.of("Void, Eve"), merged.getField(StandardField.AUTHOR));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            山田 太郎 and 佐藤 花子       | 山田 太郎, 佐藤 花子, Example University
            أحمد حسن                    | أحمد حسن, Example University
            Ahmad bin Hassan            | Ahmad bin Hassan, Example University
            """)
    void unconfirmedAuthorIsReplacedByInternationalByline(String byline, String leadingPagesText) {
        BibEntry documentInformation = new BibEntry()
                .withField(StandardField.AUTHOR, "Void, Eve");
        BibEntry content = new BibEntry(StandardEntryType.InProceedings)
                .withField(StandardField.AUTHOR, byline);

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(documentInformation, content), leadingPagesText);

        assertEquals(Optional.of(byline), merged.getField(StandardField.AUTHOR));
    }

    // [utest->req~import.pdf.author-candidate-plausible~1]
    @Test
    void sentenceContainingConfirmedNameIsReplacedByPlausibleCandidate() {
        BibEntry documentInformation = new BibEntry()
                .withField(StandardField.AUTHOR, "Written by Alice Doe");
        BibEntry content = new BibEntry(StandardEntryType.InProceedings)
                .withField(StandardField.AUTHOR, "Doe, Alice");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(documentInformation, content), DOCUMENT_TEXT);

        assertEquals(Optional.of("Doe, Alice"), merged.getField(StandardField.AUTHOR));
    }

    @Test
    void proseMisparsedAsAuthorListDoesNotReplaceUnconfirmedAuthor() {
        BibEntry documentInformation = new BibEntry()
                .withField(StandardField.AUTHOR, "Void, Eve");
        BibEntry content = new BibEntry(StandardEntryType.InProceedings)
                .withField(StandardField.AUTHOR, "Link to record in the Repository");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(documentInformation, content),
                "Link to record in the Repository. A placeholder study.");

        assertEquals(Optional.empty(), merged.getField(StandardField.AUTHOR));
    }

    @Test
    void latexEncodedAuthorConfirmedByUnicodeText() {
        BibEntry documentInformation = new BibEntry()
                .withField(StandardField.AUTHOR, "B{\\\"o}hm, Corrado");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(documentInformation), "A calculus by Corrado Böhm, Example University");

        assertEquals(Optional.of("B{\\\"o}hm, Corrado"), merged.getField(StandardField.AUTHOR));
    }

    @Test
    void fetchedAuthorIsNotReplacedByLowerPriorityTextCandidate() {
        BibEntry fetched = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Void, Eve");
        BibEntry content = new BibEntry(StandardEntryType.InProceedings)
                .withField(StandardField.AUTHOR, "Doe, Alice and Smith, Bob");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(fetched, content), DOCUMENT_TEXT);

        assertEquals(Optional.of("Void, Eve"), merged.getField(StandardField.AUTHOR));
    }

    @Test
    void unconfirmedAuthorFromEntryWithGenericDublinCoreTypeIsDropped() {
        BibEntry dublinCoreWithDocumentInformationAuthor = new BibEntry(new UnknownEntryType("Text"))
                .withField(StandardField.AUTHOR, "Void, Eve");

        BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(dublinCoreWithDocumentInformationAuthor), DOCUMENT_TEXT);

        assertEquals(Optional.empty(), merged.getField(StandardField.AUTHOR));
    }

    @Test
    void wordProducedPdfDoesNotGetCreatorAccountAsAuthor(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("word-export.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                contentStream.beginText();
                contentStream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD), 18);
                contentStream.newLineAtOffset(72, 750);
                contentStream.showText("A Placeholder Study of Example Systems");
                contentStream.endText();
                contentStream.beginText();
                contentStream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                contentStream.newLineAtOffset(72, 700);
                contentStream.showText("Abstract. This placeholder text contains no author names.");
                contentStream.endText();
            }
            // Office suites store the OS account of the person converting the document here
            document.getDocumentInformation().setAuthor("Eve Void");
            document.save(file.toFile());
        }

        GrobidPreferences grobidPreferences = mock(GrobidPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(grobidPreferences.isGrobidEnabled()).thenReturn(false);
        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(importFormatPreferences.fieldPreferences().getNonWrappableFields()).thenReturn(FXCollections.emptyObservableList());
        when(importFormatPreferences.grobidPreferences()).thenReturn(grobidPreferences);
        PdfMergeMetadataImporter importer = new PdfMergeMetadataImporter(importFormatPreferences);

        List<BibEntry> result = importer.importDatabase(file).getDatabase().getEntries();

        assertEquals(Optional.empty(), result.getFirst().getField(StandardField.AUTHOR));
    }

    @Test
    void realPdfBylineReplacesUnconfirmedCreatorAuthor() throws IOException, URISyntaxException {
        Path file = Path.of(PdfMergeMetadataImporterOfflineTest.class.getResource("/pdfs/PdfContentImporter/Bogner2019.pdf").toURI());
        BibEntry documentInformation = new BibEntry().withField(StandardField.AUTHOR, "Void, Eve");
        BibEntry content = new BibEntry().withField(StandardField.AUTHOR, "Bogner, Justus and Wagner, Stefan and Zimmermann, Alfred");

        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(List.of(documentInformation, content),
                    PdfUtils.getLeadingPagesContents(document, 2));

            assertEquals(content.getField(StandardField.AUTHOR), merged.getField(StandardField.AUTHOR));
        }
    }

    /// arXiv's XMP joins the authors with U+2C20 and a byte order mark instead of " and "; the byline prints the
    /// family names glued to affiliation markers ("Riccaa,∗"), so only the given names confirm the value
    @Test
    void realPdfXmpAuthorWithBrokenSeparatorsIsKept() throws IOException, URISyntaxException {
        Path file = Path.of(PdfMergeMetadataImporterOfflineTest.class.getResource("/pdfs/test-arxivMetadata.pdf").toURI());
        XmpPreferences xmpPreferences = mock(XmpPreferences.class, Answers.RETURNS_DEEP_STUBS);

        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            List<BibEntry> candidates = new ArrayList<>(new PdfXmpImporter(xmpPreferences).importDatabase(file, document).getDatabase().getEntries());
            candidates.addAll(new PdfContentImporter().importDatabase(file, document).getDatabase().getEntries());

            BibEntry merged = PdfMergeMetadataImporter.mergeCandidates(candidates, PdfUtils.getLeadingPagesContents(document, 2));

            assertEquals(Optional.of("Filippo Ricca\u2C20\uFEFFAlessandro Marchetto\u2C20\uFEFFAndrea Stocco\u2C20"), merged.getField(StandardField.AUTHOR));
        }
    }
}
