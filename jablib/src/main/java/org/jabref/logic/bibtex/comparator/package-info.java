/// Comparators and diffs for entries, fields and whole libraries.
///
/// - Sorting: comparators implementing `Comparator<BibEntry>`, for example [org.jabref.logic.bibtex.comparator.EntryComparator].
/// - [org.jabref.logic.bibtex.comparator.BibEntryByPublicationDateComparator] sorts entries chronologically by their publication date.
/// - [org.jabref.logic.bibtex.comparator.NameComparator] compares parsed name lists independently of table display formatting.
/// - The class [org.jabref.logic.bibtex.comparator.BibEntryCompare] provides comparison based on the set relation.
/// - A whole library can be compared using [org.jabref.logic.bibtex.comparator.BibDatabaseDiff].
///
/// Fuzzy similarity (duplicate detection) is not here but in [org.jabref.logic.database.DuplicateCheck].
///
/// @see <a href="https://devdocs.jabref.org/architecture-and-components.html#duplicate-finder">Duplicate finder</a>
@NullMarked
package org.jabref.logic.bibtex.comparator;

import org.jspecify.annotations.NullMarked;
