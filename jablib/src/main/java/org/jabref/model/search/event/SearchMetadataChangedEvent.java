package org.jabref.model.search.event;

import java.util.List;

import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.NullMarked;

/// Entries whose in-memory search metadata changed independently of the linked-file index.
@NullMarked
public record SearchMetadataChangedEvent(List<BibEntry> updatedEntries, List<BibEntry> removedEntries) {
}
