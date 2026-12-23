package org.jabref.model.database;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javafx.beans.InvalidationListener;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import org.jabref.architecture.AllowedToUseLogic;
import org.jabref.logic.bibtex.FieldWriter;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.event.EntriesAddedEvent;
import org.jabref.model.database.event.EntriesRemovedEvent;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.Month;
import org.jabref.model.entry.ParsedEntryLink;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.FieldProperty;
import org.jabref.model.entry.field.StandardField;

import com.google.common.eventbus.EventBus;
import com.google.common.eventbus.Subscribe;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// A bibliography database. This is the "bib" file (or the library stored in a shared SQL database)
@AllowedToUseLogic("Uses StringUtil temporarily")
public class BibDatabase {

    private static final Logger LOGGER = LoggerFactory.getLogger(BibDatabase.class);
    private static final Pattern STRING_REFERENCE_LABEL = Pattern.compile("[\\p{L}\\p{Nd}:_*+./'-]+");
    private static final Comparator<BibEntry> ENTRY_ID_COMPARATOR = Comparator.comparing(BibEntry::getId);
    private static final int BATCH_REPLACEMENT_THRESHOLD = 10;

    /// State attributes
    private final ObservableList<BibEntry> entries = FXCollections.synchronizedObservableList(FXCollections.observableArrayList(BibEntry::getObservables));

    // BibEntryId to BibEntry
    private final Map<String, BibEntry> entryIdToBibEntry = new HashMap<>();
    private Map<String, BibtexString> stringToBibtexString = new ConcurrentHashMap<>();

    // Not included in equals, because it is not relevant for the content of the database
    private final EventBus eventBus = new EventBus();

    // Reverse index for citation links: citation key to the entries linking to it.
    // The linking entries are identified by their ID, because equals and hashCode of BibEntry depend on the mutable
    // content: identical entries would be taken for one, and an edited entry would not be found again.
    private final Map<String, Map<String, BibEntry>> citationIndex = new ConcurrentHashMap<>();

    private final AtomicLong entryRevision = new AtomicLong();
    private final ScopedValue<Function<String, Optional<BibEntry>>> citationKeyLookup = ScopedValue.newInstance();

    private String preamble = "";

    // All file contents below the last entry in the file
    private String epilog = "";

    @Nullable private String sharedDatabaseID;

    private String newLineSeparator = System.lineSeparator();

    public BibDatabase(List<BibEntry> entries, String newLineSeparator) {
        this(entries);
        this.newLineSeparator = newLineSeparator;
    }

    public BibDatabase(List<BibEntry> entries) {
        this();
        insertEntries(entries);
    }

    public BibDatabase() {
        entries.addListener((InvalidationListener) _ -> entryRevision.incrementAndGet());
        this.registerListener(new CitationKeyListener(this));
    }

    /// Returns the number of entries.
    public int getEntryCount() {
        return entries.size();
    }

    /// Checks if the database contains entries.
    public boolean hasEntries() {
        return !entries.isEmpty();
    }

    /// Returns the list of entries sorted by the given comparator.
    public List<BibEntry> getEntriesSorted(Comparator<BibEntry> comparator) {
        List<BibEntry> entriesSorted = new ArrayList<>(entries);
        entriesSorted.sort(comparator);
        return entriesSorted;
    }

    /// Returns whether an entry with the given ID exists (-> entry_type + hashcode).
    public boolean containsEntryWithId(String id) {
        return entries.stream().anyMatch(entry -> entry.getId().equals(id));
    }

    public ObservableList<BibEntry> getEntries() {
        return FXCollections.unmodifiableObservableList(entries);
    }

    /// Returns an immutable, stable snapshot of the current entries.
    public synchronized List<BibEntry> getEntriesSnapshot() {
        return List.copyOf(entries);
    }

    /// Returns a set of Strings, that contains all field names that are visible. This means that the fields
    /// are not internal fields. Internal fields are fields, that are starting with "_".
    ///
    /// @return set of fieldnames, that are visible
    public Set<Field> getAllVisibleFields() {
        Set<Field> allFields = new TreeSet<>(Comparator.comparing(Field::getName));
        for (BibEntry e : getEntries()) {
            allFields.addAll(e.getFields());
        }
        return allFields.stream().filter(field -> !FieldFactory.isInternalField(field))
                        .collect(Collectors.toSet());
    }

    /// Returns the entry with the given citation key.
    public synchronized Optional<BibEntry> getEntryByCitationKey(String key) {
        return entries.stream().filter(entry -> entry.getCitationKey().filter(key::equals).isPresent()).findFirst();
    }

    /// Resolves an inheritance source, reusing lookups within a batch when available.
    public Optional<BibEntry> getInheritanceSource(String key) {
        return citationKeyLookup.isBound() ? citationKeyLookup.get().apply(key) : getEntryByCitationKey(key);
    }

    /// Reuses citation key lookups during a synchronous refresh. After an entry notification,
    /// subsequent lookups read the live list so a listener can change entries during the refresh.
    public void withCachedCitationKeyLookups(Runnable refresh) {
        long revision = entryRevision.get();
        Map<String, Optional<BibEntry>> lookups = new HashMap<>();
        ScopedValue.where(citationKeyLookup, key -> revision == entryRevision.get()
                                                    ? lookups.computeIfAbsent(key, this::getEntryByCitationKey)
                                                    : getEntryByCitationKey(key)).run(refresh);
    }

    /// Collects entries having the specified citation key and returns these entries as list.
    /// The order of the entries is the order they appear in the database.
    ///
    /// @return list of entries that contains the given key
    public synchronized List<BibEntry> getEntriesByCitationKey(String key) {
        List<BibEntry> result = new ArrayList<>();

        for (BibEntry entry : entries) {
            entry.getCitationKey().ifPresent(entryKey -> {
                if (key.equals(entryKey)) {
                    result.add(entry);
                }
            });
        }
        return result;
    }

    public synchronized void insertEntry(BibEntry entry) {
        insertEntry(entry, EntriesEventSource.LOCAL);
    }

    /// Inserts the entry.
    ///
    /// @param entry       entry to insert
    /// @param eventSource source the event is sent from
    public synchronized void insertEntry(BibEntry entry, EntriesEventSource eventSource) {
        insertEntries(List.of(entry), eventSource);
    }

    public synchronized void insertEntries(BibEntry... entries) {
        insertEntries(Arrays.asList(entries), EntriesEventSource.LOCAL);
    }

    public synchronized void insertEntries(List<BibEntry> entries) {
        insertEntries(entries, EntriesEventSource.LOCAL);
    }

    public synchronized void insertEntries(List<BibEntry> newEntries, EntriesEventSource eventSource) {
        if (newEntries.isEmpty()) {
            return;
        }

        for (BibEntry entry : newEntries) {
            entry.registerListener(this);
        }
        eventBus.post(new EntriesAddedEvent(newEntries, eventSource));
        // The list is kept sorted by id so that indexOf can use binary search. A batch may arrive in a different
        // order than its entries were created (e.g. after per-entry background duplicate checks), so appending
        // is only correct when every new id is higher than the last one in the list.
        // [impl->req~import.entries.sorted-by-id~1]
        List<BibEntry> sortedNewEntries = sortEntriesById(newEntries);
        if (entries.isEmpty() || entries.getLast().getId().compareTo(sortedNewEntries.getFirst().getId()) < 0) {
            entries.addAll(sortedNewEntries);
        } else if (sortedNewEntries.size() <= BATCH_REPLACEMENT_THRESHOLD) {
            insertSmallBatch(sortedNewEntries);
        } else {
            // One bulk replacement instead of per-entry inserts: this runs on the JavaFX thread for large imports.
            entries.setAll(mergeSortedEntries(sortedNewEntries));
        }
        newEntries.forEach(entry -> {
                    entryIdToBibEntry.put(entry.getId(), entry);
                    indexEntry(entry);
                }
        );
    }

    private List<BibEntry> sortEntriesById(List<BibEntry> newEntries) {
        if (isSortedById(newEntries)) {
            return newEntries;
        }

        List<BibEntry> sortedEntries = new ArrayList<>(newEntries);
        sortedEntries.sort(ENTRY_ID_COMPARATOR);
        return sortedEntries;
    }

    private boolean isSortedById(List<BibEntry> entries) {
        Iterator<BibEntry> iterator = entries.iterator();
        if (!iterator.hasNext()) {
            return true;
        }

        BibEntry previousEntry = iterator.next();
        while (iterator.hasNext()) {
            BibEntry currentEntry = iterator.next();
            if (ENTRY_ID_COMPARATOR.compare(previousEntry, currentEntry) > 0) {
                return false;
            }
            previousEntry = currentEntry;
        }
        return true;
    }

    private void insertSmallBatch(List<BibEntry> sortedNewEntries) {
        for (BibEntry entry : sortedNewEntries) {
            int position = Collections.binarySearch(entries, entry, ENTRY_ID_COMPARATOR);
            entries.add(position < 0 ? -position - 1 : position, entry);
        }
    }

    private List<BibEntry> mergeSortedEntries(List<BibEntry> sortedNewEntries) {
        List<BibEntry> mergedEntries = new ArrayList<>(entries.size() + sortedNewEntries.size());
        Iterator<BibEntry> existingEntries = entries.iterator();
        Iterator<BibEntry> newEntries = sortedNewEntries.iterator();

        BibEntry existingEntry = existingEntries.next();
        BibEntry newEntry = newEntries.next();
        while (true) {
            if (ENTRY_ID_COMPARATOR.compare(existingEntry, newEntry) <= 0) {
                mergedEntries.add(existingEntry);
                if (!existingEntries.hasNext()) {
                    mergedEntries.add(newEntry);
                    newEntries.forEachRemaining(mergedEntries::add);
                    return mergedEntries;
                }
                existingEntry = existingEntries.next();
            } else {
                mergedEntries.add(newEntry);
                if (!newEntries.hasNext()) {
                    mergedEntries.add(existingEntry);
                    existingEntries.forEachRemaining(mergedEntries::add);
                    return mergedEntries;
                }
                newEntry = newEntries.next();
            }
        }
    }

    public synchronized void removeEntry(BibEntry bibEntry) {
        removeEntries(List.of(bibEntry));
    }

    public synchronized void removeEntry(BibEntry bibEntry, EntriesEventSource eventSource) {
        removeEntries(List.of(bibEntry), eventSource);
    }

    /// Removes the given entries.
    /// The entries removed based on the id [BibEntry#getId()]
    ///
    /// @param toBeDeleted Entries to delete
    public synchronized void removeEntries(List<BibEntry> toBeDeleted) {
        removeEntries(toBeDeleted, EntriesEventSource.LOCAL);
    }

    /// Removes the given entries.
    /// The entries are removed based on the id [BibEntry#getId()]
    ///
    /// @param toBeDeleted Entry to delete
    /// @param eventSource Source the event is sent from
    // [impl->req~ux.large-library.bulk-entry-removal~1]
    public synchronized void removeEntries(List<BibEntry> toBeDeleted, EntriesEventSource eventSource) {
        boolean useBatchReplacement = toBeDeleted.size() > BATCH_REPLACEMENT_THRESHOLD;
        Collection<String> idsToBeDeleted;
        if (useBatchReplacement) {
            idsToBeDeleted = new HashSet<>();
        } else {
            idsToBeDeleted = new ArrayList<>(toBeDeleted.size());
        }

        for (BibEntry entry : toBeDeleted) {
            idsToBeDeleted.add(entry.getId());
        }

        toBeDeleted.forEach(entry -> {
            entryIdToBibEntry.remove(entry.getId());
            removeEntryFromIndex(entry);
        });

        if (useBatchReplacement) {
            List<BibEntry> entriesAfterDeletion = entries.stream()
                                                         .filter(entry -> !idsToBeDeleted.contains(entry.getId()))
                                                         .toList();
            if ((entries.size() - entriesAfterDeletion.size()) > BATCH_REPLACEMENT_THRESHOLD) {
                entries.setAll(entriesAfterDeletion);
            } else {
                entries.removeIf(entry -> idsToBeDeleted.contains(entry.getId()));
            }
        } else {
            entries.removeIf(entry -> idsToBeDeleted.contains(entry.getId()));
        }
        eventBus.post(new EntriesRemovedEvent(toBeDeleted, eventSource));
    }

    private void forEachCitationKey(BibEntry entry, Consumer<String> keyConsumer) {
        for (Field field : entry.getFields()) {
            if (field.getProperties().contains(FieldProperty.SINGLE_ENTRY_LINK) || field.getProperties().contains(FieldProperty.MULTIPLE_ENTRY_LINK)) {
                List<ParsedEntryLink> parsedLinks = entry.getEntryLinkList(field, this);

                for (ParsedEntryLink link : parsedLinks) {
                    String key = link.getKey().trim();
                    if (!key.isEmpty()) {
                        keyConsumer.accept(key);
                    }
                }
            }
        }
    }

    /// Returns a snapshot of all entries linking to the given citation key. Entries with identical content are all included.
    // [impl->req~ux.entry-links.follow-linked-entry~1]
    public List<BibEntry> getEntriesForCitationKey(String citationKey) {
        return List.copyOf(citationIndex.getOrDefault(citationKey, Map.of()).values());
    }

    private Set<String> getReferencedCitationKeys(BibEntry entry) {
        Set<String> keys = new HashSet<>();
        forEachCitationKey(entry, keys::add);
        return keys;
    }

    private void indexEntry(BibEntry entry) {
        forEachCitationKey(entry, key -> addToIndex(key, entry));
    }

    /// Adds inside `compute`, because a concurrent removal could otherwise drop the map between its lookup and the addition.
    private void addToIndex(String key, BibEntry entry) {
        citationIndex.compute(key, (_, entriesForKey) -> {
            Map<String, BibEntry> updatedEntries = Objects.requireNonNullElseGet(entriesForKey, ConcurrentHashMap::new);
            updatedEntries.put(entry.getId(), entry);
            return updatedEntries;
        });
    }

    private void removeEntryFromIndex(BibEntry entry) {
        forEachCitationKey(entry, key -> removeFromIndex(key, entry));
    }

    private void removeFromIndex(String key, BibEntry entry) {
        citationIndex.computeIfPresent(key, (_, entriesForKey) -> {
            entriesForKey.remove(entry.getId());
            return entriesForKey.isEmpty() ? null : entriesForKey;
        });
    }

    /// Returns the database's preamble.
    /// If the preamble text consists only of whitespace, then also an empty optional is returned.
    public synchronized Optional<String> getPreamble() {
        return Optional.of(preamble)
                       .filter(StringUtil::isNotBlank);
    }

    /// Sets the database's preamble. An empty string means no preamble is set.
    public synchronized void setPreamble(String preamble) {
        this.preamble = preamble;
    }

    /// Inserts a Bibtex String.
    public synchronized void addString(BibtexString string) throws KeyCollisionException {
        String id = string.getId();

        if (hasStringByName(string.getName())) {
            throw new KeyCollisionException("A string with that label already exists", id);
        }

        if (stringToBibtexString.containsKey(id)) {
            throw new KeyCollisionException("Duplicate BibTeX string id.", id);
        }

        stringToBibtexString.put(id, string);
    }

    /// Replaces the existing lists of BibTexString with the given one
    /// Duplicates throw KeyCollisionException
    ///
    /// @param stringsToAdd The collection of strings to set
    public void setStrings(List<BibtexString> stringsToAdd) {
        stringToBibtexString = new ConcurrentHashMap<>();
        stringsToAdd.forEach(this::addString);
    }

    /// Removes the string with the given id.
    public void removeString(String id) {
        stringToBibtexString.remove(id);
    }

    /// Returns a Set of keys to all BibtexString objects in the database.
    /// These are in no sorted order.
    public Set<String> getStringKeySet() {
        return stringToBibtexString.keySet();
    }

    /// Returns a Collection of all BibtexString objects in the database.
    /// These are in no particular order.
    public Collection<BibtexString> getStringValues() {
        return stringToBibtexString.values();
    }

    /// Returns the string with the given id.
    public Optional<BibtexString> getString(String id) {
        return Optional.ofNullable(stringToBibtexString.get(id));
    }

    /// Returns the string with the given name/label
    public Optional<BibtexString> getStringByName(String name) {
        return getStringValues().stream().filter(string -> string.getName().equals(name)).findFirst();
    }

    /// Returns the number of strings.
    public int getStringCount() {
        return stringToBibtexString.size();
    }

    /// Check if there are strings.
    public boolean hasNoStrings() {
        return stringToBibtexString.isEmpty();
    }

    /// Copies the preamble of another BibDatabase.
    ///
    /// @param database another BibDatabase
    public void copyPreamble(BibDatabase database) {
        setPreamble(database.getPreamble().orElse(""));
    }

    /// Returns true if a string with the given label already exists.
    public synchronized boolean hasStringByName(String label) {
        return stringToBibtexString.values().stream().anyMatch(value -> value.getName().equals(label));
    }

    /// Resolves any references to strings contained in this field content,
    /// if possible.
    public String resolveForStrings(String content) {
        return resolveContent(content, new HashSet<>(), new HashSet<>());
    }

    /// Get all strings used in the entries.
    public List<BibtexString> getUsedStrings(Collection<BibEntry> entries) {
        Set<String> allUsedIds = new HashSet<>();

        // Preamble
        resolveContent(preamble, new HashSet<>(), allUsedIds);

        // All entries
        for (BibEntry entry : entries) {
            for (String fieldContent : entry.getFieldValues()) {
                resolveContent(fieldContent, new HashSet<>(), allUsedIds);
            }
        }

        return allUsedIds.stream().map(stringToBibtexString::get).toList();
    }

    /// Take the given collection of BibEntry and resolve any string
    /// references.
    ///
    /// @param entriesToResolve A collection of BibtexEntries in which all strings of the form `#xxx#` will be resolved against the hash map of string references stored in the database.
    /// @param inPlace          If inPlace is true then the given BibtexEntries will be modified, if false then copies of the BibtexEntries are made before resolving the strings.
    /// @return a list of bibtexentries, with all strings resolved. It is dependent on the value of inPlace whether copies are made or the given BibtexEntries are modified.
    public List<BibEntry> resolveForStrings(Collection<BibEntry> entriesToResolve, boolean inPlace) {
        List<BibEntry> results = new ArrayList<>(entriesToResolve.size());

        for (BibEntry entry : entriesToResolve) {
            results.add(this.resolveForStrings(entry, inPlace));
        }
        return results;
    }

    /// Take the given BibEntry and resolve any string references.
    ///
    /// @param entry   A BibEntry in which all strings of the form #xxx# will be resolved against the hash map of string references stored in the database.
    /// @param inPlace If inPlace is true then the given BibEntry will be modified, if false then a copy is made using close made before  resolving the strings.
    /// @return a BibEntry with all string references resolved. It is
    /// dependent on the value of inPlace whether a copy is made or the
    /// given BibtexEntries is modified.
    public BibEntry resolveForStrings(BibEntry entry, boolean inPlace) {
        BibEntry resultingEntry;
        if (inPlace) {
            resultingEntry = entry;
        } else {
            resultingEntry = new BibEntry(entry);
        }

        for (Map.Entry<Field, String> field : resultingEntry.getFieldMap().entrySet()) {
            resultingEntry.setField(field.getKey(), this.resolveForStrings(field.getValue()));
        }
        return resultingEntry;
    }

    /// If the label represents a string contained in this database, returns
    /// that string's content. Resolves references to other strings, taking
    /// care not to follow a circular reference pattern.
    /// If the string is undefined, returns an empty Optional.
    private Optional<String> resolveString(String label, Set<String> usedIds, Set<String> allUsedIds) {
        if (BibtexString.startsWithAsciiDigit(label)) {
            return Optional.empty();
        }
        for (BibtexString string : stringToBibtexString.values()) {
            if (string.getName().equalsIgnoreCase(label)) {
                // First, check if this string label has been resolved
                // earlier in this recursion. If so, we have a
                // circular reference and have to stop to avoid
                // infinite recursion.
                if (usedIds.contains(string.getId())) {
                    LOGGER.info("Stopped due to circular reference in strings: {}", label);
                    return Optional.of(label);
                }
                // If not, log this string's ID now.
                usedIds.add(string.getId());
                allUsedIds.add(string.getId());

                // Ok, we found the string. Now we must make sure we
                // resolve any references to other strings in this one.
                String result = string.getContent();
                result = resolveContent(result, usedIds, allUsedIds);

                // Finished with recursing this branch, so we remove our
                // ID again:
                usedIds.remove(string.getId());

                return Optional.of(result);
            }
        }

        // If we get to this point, the string has obviously not been defined locally.
        // Check if one of the standard BibTeX month strings has been used:
        Optional<Month> month = Month.getMonthByShortName(label);
        return month.map(Month::getFullName);
    }

    private String resolveContent(String content, Set<String> usedIds, Set<String> allUsedIds) {
        char delimiter = FieldWriter.BIBTEX_STRING_START_END_SYMBOL;
        int start = content.indexOf(delimiter);
        if (start < 0) {
            return content;
        }

        StringBuilder expanded = new StringBuilder();
        int copiedThrough = 0;
        while (start >= 0) {
            int end = content.indexOf(delimiter, start + 1);
            if (end < 0) {
                break;
            }
            if (end > start + 1 && !FieldWriter.isEscaped(content, start) && !FieldWriter.isEscaped(content, end)) {
                String label = content.substring(start + 1, end);
                Optional<String> resolved = resolveString(label, usedIds, allUsedIds);
                if (resolved.isPresent()) {
                    expanded.append(content, copiedThrough, start).append(resolved.orElseThrow());
                    copiedThrough = end + 1;
                }
                if (resolved.isPresent() || STRING_REFERENCE_LABEL.matcher(label).matches()) {
                    // Preserve undefined references as a pair so their closing hash cannot start another reference.
                    start = content.indexOf(delimiter, end + 1);
                    continue;
                }
            }
            // A literal hash must not hide a reference that starts at the next hash.
            start = end;
        }
        return expanded.append(content, copiedThrough, content.length()).toString();
    }

    public String getEpilog() {
        return epilog;
    }

    public void setEpilog(String epilog) {
        this.epilog = epilog;
    }

    /// Registers a listener object (subscriber) to the internal event bus.
    /// The following events are posted:
    ///
    /// - [EntriesAddedEvent]
    /// - [org.jabref.model.entry.event.EntryChangedEvent]
    /// - [EntriesRemovedEvent]
    ///
    /// @param listener listener (subscriber) to add
    public void registerListener(Object listener) {
        this.eventBus.register(listener);
    }

    public void postEvent(Object event) {
        this.eventBus.post(event);
    }

    /// Unregisters an listener object.
    ///
    /// @param listener listener (subscriber) to remove
    public void unregisterListener(Object listener) {
        try {
            this.eventBus.unregister(listener);
        } catch (IllegalArgumentException e) {
            // occurs if the event source has not been registered, should not prevent shutdown
            LOGGER.debug("Problem unregistering", e);
        }
    }

    private void updateCitationIndexForFieldChange(FieldChangedEvent event) {
        Field field = event.getField();
        // check if field changed was single entry or multiple entry link
        boolean isLinkedField = field.getProperties().contains(FieldProperty.SINGLE_ENTRY_LINK) ||
                field.getProperties().contains(FieldProperty.MULTIPLE_ENTRY_LINK);

        if (isLinkedField) {
            BibEntry entry = event.getBibEntry();
            // An absent value is no key: treated like the empty string, it links nothing.
            String oldValue = Objects.toString(event.getOldValue(), "");
            String newValue = Objects.toString(event.getNewValue(), "");

            // split the old multiple key string into individual keys and remove the entry from all old keys
            if (!StringUtil.isBlank(oldValue)) {
                for (String rawKey : oldValue.split(",")) {
                    if (!StringUtil.isBlank(rawKey)) {
                        String oldKey = rawKey.trim();
                        removeFromIndex(oldKey, entry);
                    }
                }
            }

            // split the new multiple key string into individual keys and add the entry to all new keys
            if (!StringUtil.isBlank(newValue)) {
                for (String rawKey : newValue.split(",")) {
                    if (!StringUtil.isBlank(rawKey)) {
                        String newKey = rawKey.trim();
                        addToIndex(newKey, entry);
                    }
                }
            }
        }
    }

    @Subscribe
    private void relayEntryChangeEvent(FieldChangedEvent event) {
        updateCitationIndexForFieldChange(event);
        eventBus.post(event);
    }

    public Optional<BibEntry> getReferencedEntry(BibEntry entry) {
        return entry.getField(StandardField.CROSSREF).flatMap(this::getInheritanceSource);
    }

    public Optional<String> getSharedDatabaseID() {
        return Optional.ofNullable(this.sharedDatabaseID);
    }

    public void setSharedDatabaseID(String sharedDatabaseID) {
        this.sharedDatabaseID = sharedDatabaseID;
    }

    public boolean isShared() {
        return getSharedDatabaseID().isPresent();
    }

    public void clearSharedDatabaseID() {
        this.sharedDatabaseID = null;
    }

    /// Generates and sets a random ID which is globally unique.
    ///
    /// @return The generated sharedDatabaseID
    public String generateSharedDatabaseID() {
        this.sharedDatabaseID = new BigInteger(128, new SecureRandom()).toString(32);
        return this.sharedDatabaseID;
    }

    /// Returns the number of occurrences of the given citation key in this database.
    public long getNumberOfCitationKeyOccurrences(String key) {
        return entries.stream()
                      .flatMap(entry -> entry.getCitationKey().stream())
                      .filter(key::equals)
                      .count();
    }

    /// Checks if there is more than one occurrence of the citation key.
    public boolean isDuplicateCitationKeyExisting(String key) {
        return getNumberOfCitationKeyOccurrences(key) > 1;
    }

    /// Set the newline separator.
    public void setNewLineSeparator(String newLineSeparator) {
        this.newLineSeparator = newLineSeparator;
    }

    /// Returns the string used to indicate a linebreak
    public String getNewLineSeparator() {
        return newLineSeparator;
    }

    /// @return The index of the given entry in the list of entries, or -1 if the entry is not in the list.
    /// @implNote [insertEntries][BibDatabase#insertEntries(List, EntriesEventSource)] keeps the list sorted by the
    /// ids handed out by [IdGenerator][org.jabref.model.entry.IdGenerator], so binary search finds the index.
    /// @implNote IDs are zero-padded strings, so there is no need to convert them to integers for comparison.
    public int indexOf(BibEntry bibEntry) {
        int index = Collections.binarySearch(entries, bibEntry, ENTRY_ID_COMPARATOR);
        if (index >= 0) {
            return index;
        }
        LOGGER.warn("Could not find entry with ID {} in the database", bibEntry.getId());
        return -1;
    }

    public Optional<BibEntry> getEntryById(String id) {
        return Optional.ofNullable(entryIdToBibEntry.get(id));
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BibDatabase that)) {
            return false;
        }
        return Objects.equals(entries, that.entries)
                && Objects.equals(stringToBibtexString, that.stringToBibtexString)
                && Objects.equals(preamble, that.preamble)
                && Objects.equals(epilog, that.epilog)
                && Objects.equals(sharedDatabaseID, that.sharedDatabaseID)
                && Objects.equals(newLineSeparator, that.newLineSeparator);
    }

    @Override
    public int hashCode() {
        return Objects.hash(entries, stringToBibtexString, preamble, epilog, sharedDatabaseID, newLineSeparator);
    }
}
