package org.jabref.logic.bibtex.comparator;

import java.util.Comparator;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import org.jabref.model.entry.AuthorList;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldProperty;
import org.jabref.model.entry.field.InternalField;

/// This implementation of Comparator takes care of most of the details of sorting BibTeX entries in JabRef. It is
/// structured as a node in a linked list of comparators, where each node can contain a link to a new comparator that
/// decides the ordering (by recursion) if this one can't find a difference. The next node, if any, is given at
/// construction time, and an arbitrary number of nodes can be included. If the entries are equal by this comparator, and
/// there is no next entry, the entries' unique IDs will decide the ordering.
public class EntryComparator implements Comparator<BibEntry> {

    private final Field sortField;
    private final boolean descending;
    private final boolean binary;
    private final Comparator<BibEntry> next;

    ///
    /// @param binary     true: the presence of fields is checked; false: the content of the fields is compared
    /// @param descending true: if the most different entry should get the highest score
    /// @param field      the field to sort on
    /// @param next       the next comparator to use (if the current comparator results in equality)
    public EntryComparator(boolean binary, boolean descending, Field field, Comparator<BibEntry> next) {
        this.binary = binary;
        this.sortField = field;
        this.descending = descending;
        this.next = next;
    }

    public EntryComparator(boolean binary, boolean descending, Field field) {
        this(binary, descending, field, Comparator.comparing(BibEntry::getId));
    }

    @Override
    public int compare(BibEntry e1, BibEntry e2) {
        // default equals
        // TODO: with the new default equals this does not only return 0 for identical objects,
        //       but for all objects that have the same id and same fields
        if (Objects.equals(e1, e2)) {
            return 0;
        }

        int result = binary ? comparePresence(e1, e2) : compareValues(e1, e2);
        return result == 0 ? next.compare(e1, e2) : result;
    }

    /// Entries with the field set come first.
    private int comparePresence(BibEntry e1, BibEntry e2) {
        return Boolean.compare(e2.getField(sortField).isPresent(), e1.getField(sortField).isPresent());
    }

    /// Entries without a value come first, also if the order is descending.
    private int compareValues(BibEntry e1, BibEntry e2) {
        Optional<String> value1 = getSortValue(e1);
        Optional<String> value2 = getSortValue(e2);
        return value1.map(one -> value2.map(two -> compareValues(one, two)).orElse(1))
                     .orElseGet(() -> value2.isPresent() ? -1 : 0);
    }

    private int compareValues(String one, String two) {
        int result = sortField.isNumeric() ? compareNumbers(one, two) : compareTexts(one, two);
        return descending ? -result : result;
    }

    private Optional<String> getSortValue(BibEntry entry) {
        if (sortField.getProperties().contains(FieldProperty.PERSON_NAMES)) {
            // Rearrange the names to sort by last name.
            return entry.getField(sortField).map(AuthorList::fixAuthorForAlphabetization);
        } else if (sortField.equals(InternalField.TYPE_HEADER)) {
            return Optional.of(entry.getType().getDisplayName());
        } else if (sortField.equals(InternalField.KEY_FIELD)) {
            return entry.getCitationKey();
        }
        return entry.getField(sortField);
    }

    private static int compareNumbers(String one, String two) {
        try {
            return Integer.compare(Integer.parseInt(one), Integer.parseInt(two));
        } catch (NumberFormatException _) {
            // TODO: should we check which of them failed, and sort based on that?
            return compareTexts(one, two);
        }
    }

    private static int compareTexts(String one, String two) {
        return one.toLowerCase(Locale.ROOT).compareTo(two.toLowerCase(Locale.ROOT));
    }
}
