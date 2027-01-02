package org.jabref.logic.importer;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jabref.logic.importer.fetcher.TrustLevel;
import org.jabref.logic.util.URLUtil;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.support.ExternalServicesTest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FulltextFetchersTest {

    // An entry with a DOI keeps findFullTextPDF from asking CrossRef for one, so tests using it stay offline.
    private static final BibEntry ENTRY_WITH_DOI = new BibEntry().withField(StandardField.DOI, "10.5220/0007903201120130");

    /// Required for testing the FulltextFetchers class.
    /// That code is not put to the FulltextFetcher class itself, because subclasses of FulltextFetcher should implement the getTrustLevel method.
    private interface FulltextFetcherWithTrustLevel extends FulltextFetcher {
        default TrustLevel getTrustLevel() {
            return TrustLevel.UNKNOWN;
        }
    }

    /// A fetcher trusted to return local `file:` URLs (marker interface).
    private interface TrustedFileFetcher extends FileSchemeFulltextFetcher {
        default TrustLevel getTrustLevel() {
            return TrustLevel.PUBLISHER;
        }
    }

    /// A fetcher of the highest trust level that may return local `file:` URLs.
    private interface SourceFileFetcher extends FileSchemeFulltextFetcher {
        default TrustLevel getTrustLevel() {
            return TrustLevel.SOURCE;
        }
    }

    /// A fallback fetcher that is also trusted to return local `file:` URLs (marker interfaces).
    private interface FallbackFileFetcher extends FallbackFulltextFetcher, FileSchemeFulltextFetcher {
        default TrustLevel getTrustLevel() {
            return TrustLevel.PUBLISHER;
        }
    }

    @Test
    @ExternalServicesTest
    void acceptPdfUrls() throws MalformedURLException {
        URL pdfUrl = URLUtil.create("http://docs.oasis-open.org/wsbpel/2.0/OS/wsbpel-v2.0-OS.pdf");
        FulltextFetcherWithTrustLevel finder = _ -> Optional.of(pdfUrl);
        FulltextFetchers fetcher = new FulltextFetchers(Set.of(finder));
        assertEquals(Optional.of(pdfUrl), fetcher.findFullTextPDF(new BibEntry()).map(FetcherResult::source));
    }

    @Test
    @ExternalServicesTest
    void rejectNonPdfUrls() throws MalformedURLException {
        URL pdfUrl = URLUtil.create("https://github.com/JabRef/jabref/blob/master/README.md");
        FulltextFetcherWithTrustLevel finder = _ -> Optional.of(pdfUrl);
        FulltextFetchers fetcher = new FulltextFetchers(Set.of(finder));

        assertEquals(Optional.empty(), fetcher.findFullTextPDF(new BibEntry()).map(FetcherResult::source));
    }

    @Test
    @ExternalServicesTest
    void noTrustLevel() throws MalformedURLException {
        URL pdfUrl = URLUtil.create("http://docs.oasis-open.org/wsbpel/2.0/OS/wsbpel-v2.0-OS.pdf");
        FulltextFetcherWithTrustLevel finder = _ -> Optional.of(pdfUrl);
        FulltextFetchers fetcher = new FulltextFetchers(Set.of(finder));

        assertEquals(Optional.of(pdfUrl), fetcher.findFullTextPDF(new BibEntry()).map(FetcherResult::source));
    }

    @Test
    @ExternalServicesTest
    void higherTrustLevelWins() throws IOException, FetcherException {
        // set an (arbitrary) DOI to the test entry to skip side effects inside the "findFullTextPDF" method
        BibEntry entry = new BibEntry().withField(StandardField.DOI, "10.5220/0007903201120130");

        FulltextFetcher finderHigh = mock(FulltextFetcher.class);
        when(finderHigh.getTrustLevel()).thenReturn(TrustLevel.SOURCE);
        final URL highUrl = URLUtil.create("http://docs.oasis-open.org/wsbpel/2.0/OS/wsbpel-v2.0-OS.pdf");
        when(finderHigh.findFullText(entry)).thenReturn(Optional.of(highUrl));

        FulltextFetcher finderLow = mock(FulltextFetcher.class);
        when(finderLow.getTrustLevel()).thenReturn(TrustLevel.UNKNOWN);
        final URL lowUrl = URLUtil.create("http://docs.oasis-open.org/opencsa/sca-bpel/sca-bpel-1.1-spec-cd-01.pdf");
        when(finderLow.findFullText(entry)).thenReturn(Optional.of(lowUrl));

        FulltextFetchers fetchers = new FulltextFetchers(Set.of(finderLow, finderHigh));

        assertEquals(Optional.of(highUrl), fetchers.findFullTextPDF(entry).map(FetcherResult::source));
    }

    @Test
    void rejectFileUrlFromUntrustedFetcher(@TempDir Path tempDir) throws IOException {
        Path pdf = tempDir.resolve("paper.pdf");
        Files.writeString(pdf, "%PDF-1.4\n%fake\n");
        URL fileUrl = pdf.toUri().toURL();

        FulltextFetcherWithTrustLevel finder = _ -> Optional.of(fileUrl);
        FulltextFetchers fetcher = new FulltextFetchers(Set.of(finder));

        assertEquals(Optional.empty(), fetcher.findFullTextPDF(ENTRY_WITH_DOI).map(FetcherResult::source));
    }

    @Test
    void acceptFileUrlFromTrustedFetcher(@TempDir Path tempDir) throws IOException {
        Path pdf = tempDir.resolve("paper.pdf");
        Files.writeString(pdf, "%PDF-1.4\n%fake\n");
        URL fileUrl = pdf.toUri().toURL();

        TrustedFileFetcher finder = _ -> Optional.of(fileUrl);
        FulltextFetchers fetcher = new FulltextFetchers(Set.of(finder));

        assertEquals(Optional.of(fileUrl), fetcher.findFullTextPDF(ENTRY_WITH_DOI).map(FetcherResult::source));
    }

    @Test
    @ExternalServicesTest
    void downloadHeadersPropagateToResult() throws IOException, FetcherException {
        BibEntry entry = new BibEntry().withField(StandardField.DOI, "10.1002/we.2952");
        Map<String, String> expectedHeaders = Map.of("Wiley-TDM-Client-Token", "test-token");

        FulltextFetcher finder = mock(FulltextFetcher.class);
        when(finder.getTrustLevel()).thenReturn(TrustLevel.PUBLISHER);
        final URL pdfUrl = URLUtil.create("https://api.wiley.com/onlinelibrary/tdm/v1/articles/10.1002/we.2952");
        when(finder.findFullText(entry)).thenReturn(Optional.of(pdfUrl));
        when(finder.getDownloadHeaders()).thenReturn(expectedHeaders);

        FulltextFetchers fetchers = new FulltextFetchers(Set.of(finder));

        assertEquals(Optional.of(expectedHeaders), fetchers.findFullTextPDF(entry).map(FetcherResult::headers));
    }

    @Test
    void fallbackFetcherNotConsultedWhenRegularFetcherFindsPdf(@TempDir Path tempDir) throws IOException {
        Path pdf = tempDir.resolve("primary.pdf");
        Files.writeString(pdf, "%PDF-1.4\n%fake\n");
        URL fileUrl = pdf.toUri().toURL();
        AtomicBoolean fallbackCalled = new AtomicBoolean(false);

        TrustedFileFetcher primary = _ -> Optional.of(fileUrl);
        FallbackFileFetcher fallback = _ -> {
            fallbackCalled.set(true);
            return Optional.of(fileUrl);
        };
        FulltextFetchers fetchers = new FulltextFetchers(Set.of(primary, fallback));

        assertEquals(Optional.of(fileUrl), fetchers.findFullTextPDF(ENTRY_WITH_DOI).map(FetcherResult::source));
        assertFalse(fallbackCalled.get(), "Fallback fetcher must not run when a regular fetcher already found a PDF");
    }

    @Test
    void fallbackFetcherConsultedWhenRegularFetchersFindNothing(@TempDir Path tempDir) throws IOException {
        Path pdf = tempDir.resolve("fallback.pdf");
        Files.writeString(pdf, "%PDF-1.4\n%fake\n");
        URL fileUrl = pdf.toUri().toURL();
        AtomicBoolean fallbackCalled = new AtomicBoolean(false);

        FulltextFetcherWithTrustLevel primary = _ -> Optional.empty();
        FallbackFileFetcher fallback = _ -> {
            fallbackCalled.set(true);
            return Optional.of(fileUrl);
        };
        FulltextFetchers fetchers = new FulltextFetchers(Set.of(primary, fallback));

        assertEquals(Optional.of(fileUrl), fetchers.findFullTextPDF(ENTRY_WITH_DOI).map(FetcherResult::source));
        assertTrue(fallbackCalled.get(), "Fallback fetcher must run when the regular fetchers find nothing");
    }

    @Test
    void fallbackRunsInParallelWhenDirectFetchersAreSlow(@TempDir Path tempDir) throws IOException {
        Path pdf = tempDir.resolve("fallback.pdf");
        Files.writeString(pdf, "%PDF-1.4\n%fake\n");
        URL fileUrl = pdf.toUri().toURL();

        // A direct fetcher that is slow and ultimately finds nothing (like DoiResolution on IEEE).
        FulltextFetcherWithTrustLevel slowPrimary = _ -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
            return Optional.empty();
        };
        FallbackFileFetcher fallback = _ -> Optional.of(fileUrl);

        // Head start of 200 ms: the fallback must launch and win while the primary is still sleeping,
        // instead of waiting out the primary's full run (ADR-0088).
        FulltextFetchers fetchers = new FulltextFetchers(Set.of(slowPrimary, fallback), Duration.ofMillis(200));

        long startNanos = System.nanoTime();
        Optional<URL> result = fetchers.findFullTextPDF(ENTRY_WITH_DOI).map(FetcherResult::source);
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;

        assertEquals(Optional.of(fileUrl), result);
        assertTrue(elapsedMs < 3_000, "fallback should return during the head start, not after the slow primary; took " + elapsedMs + " ms");
    }

    /// A direct fetcher of the highest trust level that answers only after `delayMillis`.
    private static FulltextFetcher slowSourceFetcher(URL result, long delayMillis) {
        SourceFileFetcher fetcher = _ -> {
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
            return Optional.of(result);
        };
        return fetcher;
    }

    private static URL placeholderPdf(Path tempDir, String name) throws IOException {
        Path pdf = tempDir.resolve(name);
        Files.writeString(pdf, "%PDF-1.4\n%fake\n");
        return pdf.toUri().toURL();
    }

    @Test
    void higherTrustDirectResultWinsOverEarlierFallbackResult(@TempDir Path tempDir) throws IOException {
        URL sourceUrl = placeholderPdf(tempDir, "source.pdf");
        URL fallbackUrl = placeholderPdf(tempDir, "fallback.pdf");

        // The fallback (PUBLISHER) answers right after the head start, the direct SOURCE fetcher later.
        FallbackFileFetcher fallback = _ -> Optional.of(fallbackUrl);
        FulltextFetchers fetchers = new FulltextFetchers(Set.of(slowSourceFetcher(sourceUrl, 1_000), fallback), Duration.ofMillis(100));

        assertEquals(Optional.of(sourceUrl), fetchers.findFullTextPDF(ENTRY_WITH_DOI).map(FetcherResult::source));
    }

    @Test
    void higherTrustDirectResultWinsOverFasterDirectResult(@TempDir Path tempDir) throws IOException {
        URL sourceUrl = placeholderPdf(tempDir, "source.pdf");
        URL fastUrl = placeholderPdf(tempDir, "fast.pdf");

        TrustedFileFetcher fast = _ -> Optional.of(fastUrl);
        FulltextFetchers fetchers = new FulltextFetchers(Set.of(slowSourceFetcher(sourceUrl, 500), fast), Duration.ofMillis(100));

        assertEquals(Optional.of(sourceUrl), fetchers.findFullTextPDF(ENTRY_WITH_DOI).map(FetcherResult::source));
    }

    @Test
    void resultIsReturnedWithoutWaitingForLessTrustedFetchers(@TempDir Path tempDir) throws IOException {
        URL sourceUrl = placeholderPdf(tempDir, "source.pdf");
        URL slowUrl = placeholderPdf(tempDir, "slow.pdf");

        TrustedFileFetcher slowPublisher = _ -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
            return Optional.of(slowUrl);
        };
        FulltextFetchers fetchers = new FulltextFetchers(Set.of(slowSourceFetcher(sourceUrl, 0), slowPublisher), Duration.ofMillis(100));

        long startNanos = System.nanoTime();
        Optional<URL> result = fetchers.findFullTextPDF(ENTRY_WITH_DOI).map(FetcherResult::source);
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;

        assertEquals(Optional.of(sourceUrl), result);
        assertTrue(elapsedMs < 3_000, "a less trusted fetcher cannot change the result, so it must not be waited for; took " + elapsedMs + " ms");
    }
}
