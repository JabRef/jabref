package org.jabref.logic.search.sqlbased.indexing;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.importer.util.FileFieldParser;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.search.sqlbased.LuceneIndexer;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.HeadlessExecutorService;
import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.io.FileUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.search.LinkedFilesConstants;

import org.apache.commons.io.FileUtils;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.IndexableField;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DefaultLinkedFilesIndexer implements LuceneIndexer {
    private static final Logger LOGGER = LoggerFactory.getLogger(DefaultLinkedFilesIndexer.class);
    private static final DocumentReader DOCUMENT_READER = new DocumentReader();
    private static final Set<String> PLAIN_TEXT_EXTENSIONS = Set.of(
            StandardFileType.TXT.getExtensions().getFirst(),
            StandardFileType.MARKDOWN.getExtensions().getFirst(),
            "org");
    private static final Set<String> PLAIN_TEXT_FILE_TYPES = Set.of(
            StandardFileType.TXT.getName().toLowerCase(Locale.ROOT),
            StandardFileType.MARKDOWN.getName().toLowerCase(Locale.ROOT),
            "text",
            "txt",
            "md",
            "org");
    private static int NUMBER_OF_UNSAVED_LIBRARIES = 1;

    private record LinkedFileInfo(long modifiedTime, Path resolvedPath, boolean pdf) {
    }

    private final BibDatabaseContext databaseContext;
    private final FilePreferences filePreferences;
    private final String libraryName;
    private final Directory indexDirectory;
    private final IndexWriter indexWriter;
    private final SearcherManager searcherManager;
    private Path indexDirectoryPath;
    private Map<String, Long> indexedFiles;

    public DefaultLinkedFilesIndexer(BibDatabaseContext databaseContext, FilePreferences filePreferences) throws IOException {
        this.databaseContext = databaseContext;
        this.filePreferences = filePreferences;
        this.libraryName = databaseContext.getDatabasePath().map(path -> path.getFileName().toString()).orElse("untitled");
        this.indexedFiles = new ConcurrentHashMap<>();

        indexDirectoryPath = databaseContext.getFulltextIndexPath();
        IndexWriterConfig config = new IndexWriterConfig(LinkedFilesConstants.LINKED_FILES_ANALYZER);
        if ("unsaved".equals(indexDirectoryPath.getFileName().toString())) {
            config.setOpenMode(IndexWriterConfig.OpenMode.CREATE);
            indexDirectoryPath = indexDirectoryPath.resolveSibling("unsaved" + NUMBER_OF_UNSAVED_LIBRARIES++);
        }

        this.indexDirectory = FSDirectory.open(indexDirectoryPath);
        this.indexWriter = new IndexWriter(indexDirectory, config);
        this.searcherManager = new SearcherManager(indexWriter, null);
    }

    @Override
    public void updateOnStart(BackgroundTask<?> task) {
        Map<String, Long> filesFromIndex = getLinkedFilesFromIndex(task);
        if (task.isCancelled()) {
            return;
        }
        indexedFiles = filesFromIndex;
        Map<String, LinkedFileInfo> currentFiles = getLinkedFilesFromEntries(databaseContext.getEntries(), task);
        if (task.isCancelled()) {
            return;
        }

        Set<String> filesToRemove = new HashSet<>();
        for (Map.Entry<String, Long> entry : indexedFiles.entrySet()) {
            if (task.isCancelled()) {
                return;
            }
            String fileLink = entry.getKey();
            long modification = entry.getValue();
            if (!currentFiles.containsKey(fileLink)) {
                LOGGER.debug("File {} has been removed from the library. Will be removed from the index", fileLink);
                filesToRemove.add(fileLink);
            } else if (currentFiles.get(fileLink).modifiedTime() > modification) {
                LOGGER.debug("File {} has been modified since last indexing. Will be removed from the index.", fileLink);
                filesToRemove.add(fileLink);
            }
        }
        removeFromIndex(filesToRemove);

        Map<String, LinkedFileInfo> filesToAdd = new HashMap<>();
        for (Map.Entry<String, LinkedFileInfo> entry : currentFiles.entrySet()) {
            if (task.isCancelled()) {
                return;
            }
            String fileLink = entry.getKey();
            if (!indexedFiles.containsKey(fileLink)) {
                LOGGER.debug("File {} has been added to the library. Will be added to the index.", fileLink);
                filesToAdd.put(fileLink, entry.getValue());
            }
        }
        addToIndex(filesToAdd, task);
    }

    @Override
    public void addToIndex(Collection<BibEntry> entries, BackgroundTask<?> task) {
        addToIndex(getLinkedFilesFromEntries(entries, task), task);
    }

    private void addToIndex(Set<LinkedFile> linkedFiles, BackgroundTask<?> task) {
        Map<String, LinkedFileInfo> filesToAdd = new HashMap<>();
        for (LinkedFile linkedFile : linkedFiles) {
            if (task.isCancelled()) {
                return;
            }
            getLinkedFileInfo(linkedFile).ifPresent(fileInfo -> filesToAdd.put(linkedFile.getLink(), fileInfo));
        }
        addToIndex(filesToAdd, task);
    }

    private void addToIndex(Map<String, LinkedFileInfo> linkedFiles, BackgroundTask<?> task) {
        for (String fileLink : linkedFiles.keySet()) {
            if (indexedFiles.containsKey(fileLink)) {
                LOGGER.debug("File {} is already indexed.", fileLink);
                linkedFiles.remove(fileLink);
            }
        }
        if (linkedFiles.isEmpty()) {
            return;
        }

        LOGGER.debug("Adding {} files to index", linkedFiles.size());
        int i = 1;
        for (Map.Entry<String, LinkedFileInfo> entry : linkedFiles.entrySet()) {
            if (task.isCancelled()) {
                LOGGER.debug("Adding files to index canceled");
                return;
            }
            LinkedFileInfo fileInfo = entry.getValue();
            addToIndex(entry.getKey(), fileInfo);
            task.setTitle(Localization.lang("Indexing files for %1 | %2 of %0 file(s) indexed.", linkedFiles.size(), libraryName, i));
            task.updateProgress(i, linkedFiles.size());
            task.updateMessage(Localization.lang("Indexing %0", FileUtil.shortenFileName(fileInfo.resolvedPath().getFileName().toString(), 68)));
            task.showToUser(true);
            i++;
        }
        LOGGER.debug("Added {} files to index", linkedFiles.size());
    }

    private void addToIndex(String fileLink, LinkedFileInfo fileInfo) {
        LOGGER.debug("Adding file {} to the index.", fileLink);
        List<Document> pages = fileInfo.pdf()
                ? DOCUMENT_READER.readPdfContents(fileLink, fileInfo.resolvedPath())
                : DOCUMENT_READER.readTextContents(fileLink, fileInfo.resolvedPath());
        try {
            indexWriter.addDocuments(pages);
            indexedFiles.put(fileLink, fileInfo.modifiedTime());
        } catch (IOException e) {
            LOGGER.warn("Could not add the document {} to the index.", fileLink, e);
        }
    }

    @Override
    public void removeFromIndex(Collection<BibEntry> entries, BackgroundTask<?> task) {
        Map<String, LinkedFileInfo> linkedFiles = getLinkedFilesFromEntries(entries, task);
        if (task.isCancelled()) {
            return;
        }
        removeUnlinkedFiles(entries, linkedFiles.keySet());
    }

    private void removeUnlinkedFiles(Collection<BibEntry> entriesToRemove, Collection<String> linkedFiles) {
        Map<String, Set<BibEntry>> currentFiles = new HashMap<>();
        for (BibEntry entry : databaseContext.getEntries()) {
            for (LinkedFile linkedFile : entry.getFiles()) {
                currentFiles.computeIfAbsent(linkedFile.getLink(), _ -> new HashSet<>()).add(entry);
            }
        }

        Set<String> filesToRemove = linkedFiles.stream()
                                               .filter(link -> {
                                                   Set<BibEntry> entriesLinkedToFile = currentFiles.get(link);
                                                   if (entriesLinkedToFile != null) {
                                                       entriesLinkedToFile.removeAll(entriesToRemove);
                                                       return entriesLinkedToFile.isEmpty();
                                                   }
                                                   return true;
                                               })
                                               .collect(Collectors.toSet());
        removeFromIndex(filesToRemove);
    }

    private void removeFromIndex(Set<String> links) {
        for (String fileLink : links) {
            try {
                LOGGER.debug("Removing file {} from index.", fileLink);
                indexWriter.deleteDocuments(new Term(LinkedFilesConstants.PATH.toString(), fileLink));
                indexedFiles.remove(fileLink);
            } catch (IOException e) {
                LOGGER.warn("Could not remove linked file {} from index.", fileLink, e);
            }
        }
    }

    @Override
    public void updateEntry(BibEntry entry, String oldValue, String newValue, BackgroundTask<?> task) {
        Set<LinkedFile> oldFiles = new HashSet<>(FileFieldParser.parse(oldValue));
        Set<LinkedFile> newFiles = new HashSet<>(FileFieldParser.parse(newValue));

        Set<LinkedFile> toRemove = new HashSet<>(oldFiles);
        toRemove.removeAll(newFiles);
        removeUnlinkedFiles(List.of(entry), toRemove.stream().map(LinkedFile::getLink).collect(Collectors.toSet()));

        Set<LinkedFile> toAdd = new HashSet<>(newFiles);
        toAdd.removeAll(oldFiles);
        addToIndex(toAdd, task);
    }

    @Override
    public void removeAllFromIndex() {
        try {
            LOGGER.debug("Removing all linked files from index.");
            indexWriter.deleteAll();
            indexedFiles.clear();
            LOGGER.debug("Removed all linked files");
        } catch (IOException e) {
            LOGGER.error("Error removing all linked files from index", e);
        }
    }

    @Override
    public void rebuildIndex(BackgroundTask<?> task) {
        removeAllFromIndex();
        addToIndex(getLinkedFilesFromEntries(databaseContext.getEntries(), task), task);
    }

    private Map<String, Long> getLinkedFilesFromIndex(BackgroundTask<?> task) {
        LOGGER.debug("Getting all linked files from index.");
        Map<String, Long> linkedFiles = new HashMap<>();
        if (task.isCancelled()) {
            return linkedFiles;
        }
        try {
            TermQuery query = new TermQuery(new Term(LinkedFilesConstants.PAGE_NUMBER.toString(), "1"));
            searcherManager.maybeRefresh();
            IndexSearcher searcher = searcherManager.acquire();
            StoredFields storedFields = searcher.storedFields();
            TopDocs allDocs = searcher.search(query, Integer.MAX_VALUE);
            for (ScoreDoc scoreDoc : allDocs.scoreDocs) {
                if (task.isCancelled()) {
                    break;
                }
                Document doc = storedFields.document(scoreDoc.doc);
                IndexableField pathField = doc.getField(LinkedFilesConstants.PATH.toString());
                IndexableField modifiedField = doc.getField(LinkedFilesConstants.MODIFIED.toString());
                if (pathField != null && modifiedField != null) {
                    linkedFiles.put(pathField.stringValue(), Long.valueOf(modifiedField.stringValue()));
                }
            }
            searcherManager.release(searcher);
        } catch (IOException e) {
            LOGGER.error("Error getting linked files from index", e);
        }
        return linkedFiles;
    }

    private Map<String, LinkedFileInfo> getLinkedFilesFromEntries(Collection<BibEntry> entries, BackgroundTask<?> task) {
        Map<String, LinkedFileInfo> linkedFiles = new HashMap<>();
        for (BibEntry entry : entries) {
            if (task.isCancelled()) {
                return Map.of();
            }
            for (LinkedFile linkedFile : entry.getFiles()) {
                if (task.isCancelled()) {
                    return Map.of();
                }
                getLinkedFileInfo(linkedFile).ifPresent(fileInfo -> linkedFiles.put(linkedFile.getLink(), fileInfo));
            }
        }
        return linkedFiles;
    }

    private Optional<LinkedFileInfo> getLinkedFileInfo(LinkedFile linkedFile) {
        if (linkedFile.isOnlineLink()) {
            LOGGER.debug("Linked file {} is an online link. The file will not be indexed.", linkedFile.getLink());
            return Optional.empty();
        }
        boolean isPdf = isPdfFile(linkedFile);
        if (!isPdf && !isPlainTextFile(linkedFile)) {
            LOGGER.debug("Linked file {} is not a supported local PDF or plain-text file. The file will not be indexed.", linkedFile.getLink());
            return Optional.empty();
        }
        Optional<Path> resolvedPath = linkedFile.findIn(databaseContext, filePreferences);
        if (resolvedPath.isEmpty()) {
            LOGGER.warn("Could not resolve path of linked file {}. The file will not be indexed.", linkedFile.getLink());
            return Optional.empty();
        }
        try {
            long fsModifiedTime = Files.getLastModifiedTime(resolvedPath.get()).to(TimeUnit.SECONDS);
            return Optional.of(new LinkedFileInfo(fsModifiedTime, resolvedPath.get(), isPdf));
        } catch (IOException e) {
            LOGGER.warn("Could not check the modification time of file {}.", linkedFile.getLink(), e);
            return Optional.empty();
        }
    }

    private static boolean isPdfFile(LinkedFile linkedFile) {
        return StandardFileType.PDF.getName().equals(linkedFile.getFileType());
    }

    private static boolean isPlainTextFile(LinkedFile linkedFile) {
        String fileType = linkedFile.getFileType().toLowerCase(Locale.ROOT);
        if (PLAIN_TEXT_FILE_TYPES.contains(fileType)) {
            return true;
        }
        return FileUtil.getFileExtension(linkedFile.getLink())
                       .map(extension -> extension.toLowerCase(Locale.ROOT))
                       .filter(PLAIN_TEXT_EXTENSIONS::contains)
                       .isPresent();
    }

    @Override
    public SearcherManager getSearcherManager() {
        return searcherManager;
    }

    @Override
    public void close() {
        HeadlessExecutorService.INSTANCE.execute(this::closeIndex);
    }

    @Override
    public void closeAndWait() {
        HeadlessExecutorService.INSTANCE.executeAndWait(this::closeIndex);
    }

    // [impl->req~search.fulltext.close-without-forced-merge~1]
    private void closeIndex() {
        try {
            LOGGER.debug("Closing linked files index");
            searcherManager.close();
            indexWriter.close();
            indexDirectory.close();
            LOGGER.debug("Linked files index closed");
            if ("unsaved".equals(databaseContext.getFulltextIndexPath().getFileName().toString())) {
                LOGGER.debug("Deleting unsaved index directory");
                FileUtils.deleteDirectory(indexDirectoryPath.toFile());
            }
        } catch (IOException e) {
            LOGGER.error("Error while closing linked files index", e);
        }
    }
}
