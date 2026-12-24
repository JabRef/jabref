package org.jabref.logic.search.inmemory;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.search.LinkedFilesIndexManager;
import org.jabref.logic.search.SearchBackend;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.search.SearchFlags;
import org.jabref.model.search.event.SearchMetadataChangedEvent;
import org.jabref.model.search.query.SearchQuery;
import org.jabref.model.search.query.SearchResults;

import org.jspecify.annotations.NullMarked;

/// A search backend that evaluates metadata in memory and searches linked files with Lucene.
// [impl->req~jabgui.search.fulltext.lucene-without-postgres~1]
@NullMarked
public class InMemoryLuceneSearchBackend implements SearchBackend {

    private final InMemorySearchBackend inMemorySearchBackend;
    private final LinkedFilesIndexManager linkedFilesIndexManager;
    private final BibDatabaseContext databaseContext;
    private final TaskExecutor taskExecutor;
    private final Map<String, BibEntry> pendingUpdates = new LinkedHashMap<>();
    private final Map<String, BibEntry> pendingRemovals = new LinkedHashMap<>();
    private boolean closed;

    public InMemoryLuceneSearchBackend(BibDatabaseContext databaseContext,
                                       BibEntryPreferences bibEntryPreferences,
                                       FilePreferences filePreferences,
                                       TaskExecutor taskExecutor) {
        this.databaseContext = databaseContext;
        this.taskExecutor = taskExecutor;
        inMemorySearchBackend = new InMemorySearchBackend(databaseContext, bibEntryPreferences);
        linkedFilesIndexManager = new LinkedFilesIndexManager(databaseContext, taskExecutor, filePreferences);
    }

    @Override
    public SearchResults search(SearchQuery query) {
        SearchResults searchResults = inMemorySearchBackend.search(createMetadataQuery(query));
        if (query.getSearchFlags().contains(SearchFlags.FULLTEXT)) {
            searchResults.mergeSearchResults(linkedFilesIndexManager.search(query));
        }
        query.setSearchResults(searchResults);
        return searchResults;
    }

    private static SearchQuery createMetadataQuery(SearchQuery query) {
        EnumSet<SearchFlags> metadataFlags = EnumSet.copyOf(query.getSearchFlags());
        metadataFlags.remove(SearchFlags.FULLTEXT);
        return new SearchQuery(query.getSearchExpression(), metadataFlags);
    }

    @Override
    public boolean isEntryMatched(BibEntry entry, SearchQuery query) {
        return inMemorySearchBackend.isEntryMatched(entry, query);
    }

    @Override
    public void addToIndex(List<BibEntry> entries) {
        linkedFilesIndexManager.addToIndex(entries);
        queueMetadataChanges(entries, pendingUpdates, pendingRemovals);
    }

    @Override
    public void removeFromIndex(List<BibEntry> entries) {
        linkedFilesIndexManager.removeFromIndex(entries);
        queueMetadataChanges(entries, pendingRemovals, pendingUpdates);
    }

    @Override
    public void updateEntry(FieldChangedEvent event) {
        linkedFilesIndexManager.updateEntry(event);
        queueMetadataChanges(List.of(event.getBibEntry()), pendingUpdates, pendingRemovals);
    }

    private synchronized void queueMetadataChanges(
            List<BibEntry> entries, Map<String, BibEntry> pending, Map<String, BibEntry> opposite) {
        if (closed || entries.isEmpty()) {
            return;
        }
        boolean schedule = pendingUpdates.isEmpty() && pendingRemovals.isEmpty();
        for (BibEntry entry : entries) {
            opposite.remove(entry.getId());
            pending.put(entry.getId(), entry);
        }
        if (schedule) {
            scheduleMetadataNotification();
        }
    }

    // [impl->req~groups.search-membership-updates~1]
    private void scheduleMetadataNotification() {
        // The metadata is already searchable. Publish once on the model thread after the current batch of edits.
        BackgroundTask.wrap(() -> {
                      })
                      .onSuccess(_ -> publishMetadataChanges())
                      .executeWith(taskExecutor);
    }

    private void publishMetadataChanges() {
        SearchMetadataChangedEvent event;
        synchronized (this) {
            if (closed) {
                return;
            }
            event = new SearchMetadataChangedEvent(List.copyOf(pendingUpdates.values()), List.copyOf(pendingRemovals.values()));
            pendingUpdates.clear();
            pendingRemovals.clear();
        }
        databaseContext.getDatabase().postEvent(event);
    }

    @Override
    public void rebuildFullTextIndex() {
        linkedFilesIndexManager.rebuildIndex();
    }

    @Override
    public void close() {
        synchronized (this) {
            closed = true;
            pendingUpdates.clear();
            pendingRemovals.clear();
        }
        linkedFilesIndexManager.closeAndWait();
    }
}
