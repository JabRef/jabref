package org.jabref.logic.search.sqlbased.indexing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.search.sqlbased.LuceneIndexer;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.StandardFileType;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.search.LinkedFilesConstants;

import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("embeddedPostgres")
class LinkedFilesIndexerTest {
    private final CliPreferences preferences = mock(CliPreferences.class);
    private final FilePreferences filePreferences = mock(FilePreferences.class);

    private LuceneIndexer indexer;
    private BibDatabaseContext context;

    @BeforeEach
    void setUp(@TempDir Path indexDir) throws IOException {
        when(filePreferences.shouldFulltextIndexLinkedFiles()).thenReturn(true);
        when(preferences.getFilePreferences()).thenReturn(filePreferences);

        context = mock(BibDatabaseContext.class);
        when(context.getDatabasePath()).thenReturn(Optional.of(Path.of("src/test/resources/pdfs/")));
        when(context.getFileDirectories(Mockito.any())).thenReturn(List.of(Path.of("src/test/resources/pdfs")));
        when(context.getFulltextIndexPath()).thenReturn(indexDir);

        this.indexer = new DefaultLinkedFilesIndexer(context, filePreferences);
    }

    @AfterEach
    void tearDown() {
        this.indexer.closeAndWait();
    }

    @Test
    void cancelledStartupSkipsGatheringEntries() {
        BackgroundTask<Void> task = BackgroundTask.wrap(() -> {
        });
        task.cancel(false);
        indexer.updateOnStart(task);
        verify(context, never()).getEntries();
    }

    @Test
    void cancellationStopsGatheringLinkedFiles() throws Exception {
        BibEntry first = mock(BibEntry.class);
        BibEntry second = mock(BibEntry.class);
        CountDownLatch started = new CountDownLatch(1);
        CompletableFuture<Void> release = new CompletableFuture<>();
        when(first.getFiles()).thenAnswer(_ -> {
            started.countDown();
            release.join();
            return List.of();
        });
        when(second.getFiles()).thenReturn(List.of());
        when(context.getEntries()).thenReturn(List.of(first, second));
        BackgroundTask<Void> task = BackgroundTask.wrap(() -> {
        });
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                Future<?> indexing = workers.submit(() -> indexer.updateOnStart(task));
                assertTrue(started.await(5, TimeUnit.SECONDS));
                task.cancel(false);
                release.complete(null);
                indexing.get(5, TimeUnit.SECONDS);
                verify(second, never()).getFiles();
            } finally {
                release.complete(null);
            }
        }
    }

    @Test
    void exampleThesisIndex() throws IOException {
        // given
        BibEntry entry = new BibEntry(StandardEntryType.PhdThesis)
                .withFiles(List.of(new LinkedFile("Example Thesis", "thesis-example.pdf", StandardFileType.PDF.getName())));

        // when
        indexer.addToIndex(List.of(entry), mock(BackgroundTask.class));

        // then
        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(33, reader.numDocs());
        }
    }

    @Test
    void dontIndexNonPdf() throws IOException {
        // given
        BibEntry entry = new BibEntry(StandardEntryType.PhdThesis)
                .withFiles(List.of(new LinkedFile("Example Thesis", "thesis-example.pdf", StandardFileType.AUX.getName())));

        // when
        indexer.addToIndex(List.of(entry), mock(BackgroundTask.class));

        // then
        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(0, reader.numDocs());
        }
    }

    @Test
    void dontIndexOnlineLinks() throws IOException {
        // given
        BibEntry entry = new BibEntry(StandardEntryType.PhdThesis)
                .withFiles(List.of(new LinkedFile("Example Thesis", "https://raw.githubusercontent.com/JabRef/jabref/main/src/test/resources/pdfs/thesis-example.pdf", StandardFileType.PDF.getName())));

        // when
        indexer.addToIndex(List.of(entry), mock(BackgroundTask.class));

        // then
        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(0, reader.numDocs());
        }
    }

    @Test
    void exampleThesisIndexWithKey() throws IOException {
        // given
        BibEntry entry = new BibEntry(StandardEntryType.PhdThesis)
                .withCitationKey("Example2017")
                .withFiles(List.of(new LinkedFile("Example Thesis", "thesis-example.pdf", StandardFileType.PDF.getName())));

        // when
        indexer.addToIndex(List.of(entry), mock(BackgroundTask.class));

        // then
        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(33, reader.numDocs());
        }
    }

    @Test
    void metaDataIndex() throws IOException {
        // given
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withFiles(List.of(new LinkedFile("Example Thesis", "metaData.pdf", StandardFileType.PDF.getName())));

        // when
        indexer.addToIndex(List.of(entry), mock(BackgroundTask.class));

        // then
        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(1, reader.numDocs());
        }
    }

    @Test
    void exampleThesisIndexAppendMetaData() throws IOException {
        // given
        BibEntry exampleThesis = new BibEntry(StandardEntryType.PhdThesis)
                .withCitationKey("ExampleThesis2017")
                .withFiles(List.of(new LinkedFile("Example Thesis", "thesis-example.pdf", StandardFileType.PDF.getName())));

        // when
        indexer.addToIndex(List.of(exampleThesis), mock(BackgroundTask.class));

        // index with first entry
        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(33, reader.numDocs());
        }

        BibEntry metadata = new BibEntry(StandardEntryType.Article)
                .withCitationKey("MetaData2017")
                .withFiles(List.of(new LinkedFile("Metadata file", "metaData.pdf", StandardFileType.PDF.getName())));

        // when
        indexer.addToIndex(List.of(metadata), mock(BackgroundTask.class));

        // then
        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(34, reader.numDocs());
        }
    }

    @Test
    void closePersistsIndexedPagesWithoutForcingSegmentsToMerge() throws IOException {
        // [utest->req~search.fulltext.close-without-forced-merge~1]
        BibEntry thesis = new BibEntry(StandardEntryType.PhdThesis)
                .withFiles(List.of(new LinkedFile("Example thesis", "thesis-example.pdf", StandardFileType.PDF.getName())));
        BibEntry article = new BibEntry(StandardEntryType.Article)
                .withFiles(List.of(new LinkedFile("Metadata file", "metaData.pdf", StandardFileType.PDF.getName())));
        BackgroundTask<Void> task = BackgroundTask.wrap(() -> {
        });

        indexer.addToIndex(List.of(thesis), task);
        indexer.getSearcherManager().maybeRefreshBlocking();
        indexer.addToIndex(List.of(article), task);
        indexer.closeAndWait();
        indexer = new ReadOnlyLinkedFilesIndexer(context);

        var searcherManager = indexer.getSearcherManager();
        var searcher = searcherManager.acquire();
        try {
            assertEquals(List.of(1, 33), searcher.getIndexReader().leaves().stream()
                                                 .map(leaf -> leaf.reader().numDocs())
                                                 .sorted()
                                                 .toList());
        } finally {
            searcherManager.release(searcher);
        }
    }

    @Test
    void flushIndex() throws IOException {
        // given
        BibEntry entry = new BibEntry(StandardEntryType.PhdThesis)
                .withCitationKey("Example2017")
                .withFiles(List.of(new LinkedFile("Example Thesis", "thesis-example.pdf", StandardFileType.PDF.getName())));

        indexer.addToIndex(List.of(entry), mock(BackgroundTask.class));

        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(33, reader.numDocs());
        }

        indexer.removeAllFromIndex();

        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(0, reader.numDocs());
        }
    }

    @Test
    void dontIndexOnlineTextLinks() throws IOException {
        BibEntry entry = new BibEntry(StandardEntryType.Misc)
                .withFiles(List.of(new LinkedFile("Online Note", "https://example.com/notes.txt", StandardFileType.TXT.getName())));

        indexer.addToIndex(List.of(entry), mock(BackgroundTask.class));

        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(0, reader.numDocs());
        }
    }

    @Test
    void txtFileIsIndexedAndSearchable(@TempDir Path filesDir) throws IOException {
        Path txtFile = filesDir.resolve("notes.txt");
        Files.writeString(txtFile, "PlainTextToken for indexing checks.", StandardCharsets.UTF_8);
        when(context.getFileDirectories(Mockito.any())).thenReturn(List.of(filesDir));

        BibEntry entry = new BibEntry(StandardEntryType.Misc)
                .withFiles(List.of(new LinkedFile("Notes", "notes.txt", StandardFileType.TXT.getName())));

        indexer.addToIndex(List.of(entry), mock(BackgroundTask.class));

        indexer.getSearcherManager().maybeRefreshBlocking();
        IndexSearcher searcher = indexer.getSearcherManager().acquire();
        try {
            assertEquals(1, searcher.getIndexReader().numDocs());
            TopDocs lowerHits = searcher.search(new TermQuery(new Term(LinkedFilesConstants.CONTENT.toString(), "plaintexttoken")), 10);
            assertEquals(1, lowerHits.totalHits.value());
            TopDocs caseSensitiveHits = searcher.search(new TermQuery(new Term(LinkedFilesConstants.CONTENT_CASE_SENSITIVE.toString(), "PlainTextToken")), 10);
            assertEquals(1, caseSensitiveHits.totalHits.value());
            Document doc = searcher.storedFields().document(lowerHits.scoreDocs[0].doc);
            assertEquals("notes.txt", doc.get(LinkedFilesConstants.PATH.toString()));
            assertEquals("1", doc.get(LinkedFilesConstants.PAGE_NUMBER.toString()));
        } finally {
            indexer.getSearcherManager().release(searcher);
        }
    }

    @Test
    void orgFileIsIndexedAndSearchable(@TempDir Path filesDir) throws IOException {
        Path orgFile = filesDir.resolve("research.org");
        Files.writeString(orgFile, "* Summary\nDetailed OrgModeToken entry.", StandardCharsets.UTF_8);
        when(context.getFileDirectories(Mockito.any())).thenReturn(List.of(filesDir));

        BibEntry entry = new BibEntry(StandardEntryType.Misc)
                .withFiles(List.of(new LinkedFile("Research Org", "research.org", "")));

        indexer.addToIndex(List.of(entry), mock(BackgroundTask.class));

        indexer.getSearcherManager().maybeRefreshBlocking();
        IndexSearcher searcher = indexer.getSearcherManager().acquire();
        try {
            assertEquals(1, searcher.getIndexReader().numDocs());
            TopDocs lowerHits = searcher.search(new TermQuery(new Term(LinkedFilesConstants.CONTENT.toString(), "orgmodetoken")), 10);
            assertEquals(1, lowerHits.totalHits.value());
            TopDocs caseSensitiveHits = searcher.search(new TermQuery(new Term(LinkedFilesConstants.CONTENT_CASE_SENSITIVE.toString(), "OrgModeToken")), 10);
            assertEquals(1, caseSensitiveHits.totalHits.value());
            Document doc = searcher.storedFields().document(lowerHits.scoreDocs[0].doc);
            assertEquals("research.org", doc.get(LinkedFilesConstants.PATH.toString()));
            assertEquals("1", doc.get(LinkedFilesConstants.PAGE_NUMBER.toString()));
        } finally {
            indexer.getSearcherManager().release(searcher);
        }
    }

    @Test
    void txtFileWithTextFileTypeIsIndexed(@TempDir Path filesDir) throws IOException {
        Path txtFile = filesDir.resolve("gui-notes.txt");
        Files.writeString(txtFile, "Notes created from GUI file type.", StandardCharsets.UTF_8);
        when(context.getFileDirectories(Mockito.any())).thenReturn(List.of(filesDir));

        BibEntry entry = new BibEntry(StandardEntryType.Misc)
                .withFiles(List.of(new LinkedFile("GUI Notes", "gui-notes.txt", "Text")));

        indexer.addToIndex(List.of(entry), mock(BackgroundTask.class));

        indexer.getSearcherManager().maybeRefreshBlocking();
        try (IndexReader reader = indexer.getSearcherManager().acquire().getIndexReader()) {
            assertEquals(1, reader.numDocs());
        }
    }
}
