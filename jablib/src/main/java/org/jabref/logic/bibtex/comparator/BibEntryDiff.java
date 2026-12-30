package org.jabref.logic.bibtex.comparator;

import org.jabref.model.entry.BibEntry;

/// The difference of one entry between an original and a new library.
public sealed interface BibEntryDiff {

    /// The entry exists in the new library only.
    record Added(BibEntry newEntry) implements BibEntryDiff {
    }

    /// The entry exists in the original library only.
    record Deleted(BibEntry originalEntry) implements BibEntryDiff {
    }

    /// The entry exists in both libraries, but with different contents.
    record Modified(BibEntry originalEntry, BibEntry newEntry) implements BibEntryDiff {
    }
}
