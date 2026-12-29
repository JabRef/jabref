package org.jabref.logic.sync;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.exporter.MetaDataSerializer;
import org.jabref.logic.git.merge.planning.util.ConflictRules;
import org.jabref.logic.git.merge.planning.util.FieldPatchComputer;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.MetaData;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// The library as it last matched its file on disk: the common ancestor for a three-way comparison of the in-memory
/// library with the file. For each item (entry, metadata, preamble, string) it tells which [Side] diverged, which
/// decides whether an external change can be taken over silently or needs a review, and merges entries changed on
/// both sides field by field with the Git merge rules.
///
/// Entries are keyed by the id of the in-memory entry they were taken from, so that a citation key change in memory
/// does not break the association. The metadata is kept in its serialized form, which is the only way to snapshot it.
///
/// The Git merge ([org.jabref.logic.git.merge.BibFileMerger]) is the same three-way comparison with the same field
/// rules, but takes its ancestor from the repository history: the merge-base commit
/// ([org.jabref.logic.git.io.GitRevisionLocator#findMergeBase]), parsed into a library and matched by citation key.
/// A library file outside a repository has no history, so this class remembers the ancestor itself, in memory, and
/// renews it whenever library and file are known to match again: after loading, after saving, and after a review.
/// The GUI maps its change objects onto it in `org.jabref.gui.collab.ChangeTriage`.
@NullMarked
public final class LibraryBaseline {

    /// Which side diverged from the baseline. Only asked for items that differ between memory and disk, so at least
    /// one side changed.
    public enum Side {
        /// Only the file changed: the change can be taken over without asking
        DISK,
        /// Only memory changed: not an external change at all, but an unsaved edit
        MEMORY,
        /// Both changed differently: needs a review
        BOTH
    }

    private static final String ENCODING_KEY = "\0encoding";

    /// What the comparison needs of an entry; a `BibEntry` copy would carry an event bus, caches, and properties per
    /// entry, which for a large library adds up to far more than the bibliographic data itself.
    /// The comments written before the entry in the file count as content: they are kept by the parser and written
    /// back, so an external edit of them is an external change like any other.
    private record EntrySnapshot(EntryType type, Map<Field, String> fields, String comments) {
        static EntrySnapshot of(BibEntry entry) {
            return new EntrySnapshot(entry.getType(), Map.copyOf(entry.getFieldMap()), entry.getUserComments());
        }

        /// Wraps the live field map without copying, for a comparison made right away
        static EntrySnapshot view(BibEntry entry) {
            return new EntrySnapshot(entry.getType(), entry.getFieldMap(), entry.getUserComments());
        }

        Optional<String> citationKey() {
            return Optional.ofNullable(fields.get(InternalField.KEY_FIELD));
        }

        /// The entry without its citation key, for finding an entry whose key changed
        EntrySnapshot withoutKey() {
            if (!fields.containsKey(InternalField.KEY_FIELD)) {
                return this;
            }
            Map<Field, String> rest = new HashMap<>(fields);
            rest.remove(InternalField.KEY_FIELD);
            return new EntrySnapshot(type, rest, comments);
        }

        /// Only needed as the common ancestor of a field-level merge, which is the rare both-sides case
        BibEntry toEntry() {
            BibEntry entry = new BibEntry(type).withFields(fields);
            entry.setCommentsBeforeEntry(comments);
            return entry;
        }
    }

    private final Map<String, EntrySnapshot> entriesById;
    private final Map<String, String> metaData;
    private @Nullable String preamble;
    private final Map<String, String> strings;
    private final GlobalCitationKeyPatterns citationKeyPatterns;

    private LibraryBaseline(Map<String, EntrySnapshot> entriesById, Map<String, String> metaData, @Nullable String preamble, Map<String, String> strings, GlobalCitationKeyPatterns citationKeyPatterns) {
        this.entriesById = entriesById;
        this.metaData = metaData;
        this.preamble = preamble;
        this.strings = strings;
        this.citationKeyPatterns = citationKeyPatterns;
    }

    public static LibraryBaseline of(BibDatabaseContext context, GlobalCitationKeyPatterns citationKeyPatterns) {
        Map<String, EntrySnapshot> entries = new HashMap<>();
        for (BibEntry entry : context.getDatabase().getEntries()) {
            entries.put(entry.getId(), EntrySnapshot.of(entry));
        }
        Map<String, String> strings = new HashMap<>();
        for (BibtexString string : context.getDatabase().getStringValues()) {
            strings.put(string.getName(), string.getContent());
        }
        return new LibraryBaseline(entries,
                serialize(context.getMetaData(), citationKeyPatterns),
                context.getDatabase().getPreamble().orElse(null),
                strings,
                citationKeyPatterns);
    }

    /// Remembers items absent at save time so an older conflicted copy does not silently bring them back.
    public void rememberDeletedCopyItems(BibDatabaseContext context) {
        MetaData metaData = context.getMetaData();
        Set<String> deleted = new TreeSet<>(metaData.getDeletedCopyItems());
        entriesById.values().stream()
                   .flatMap(entry -> entry.citationKey().stream())
                   .filter(key -> context.getDatabase().getEntryByCitationKey(key).isEmpty())
                   .map(key -> "entry:" + key)
                   .forEach(deleted::add);
        strings.keySet().stream()
               .filter(name -> context.getDatabase().getStringByName(name).isEmpty())
               .map(name -> "string:" + name)
               .forEach(deleted::add);
        if (!deleted.isEmpty()) {
            metaData.putUnknownMetaDataItem(MetaData.DELETED_COPY_ITEMS, List.copyOf(deleted));
        }
    }

    /// Lookup tables over the baseline entries for disk entries without an in-memory counterpart. They are built on
    /// the first lookup of each pass. The in-memory entries must not change during the pass.
    public final class Lookup {
        private final Map<String, List<Map.Entry<String, EntrySnapshot>>> byKey = new HashMap<>();
        private final Map<EntrySnapshot, List<Map.Entry<String, EntrySnapshot>>> byContentExceptKey = new HashMap<>();
        private boolean indexed;
        /// The baseline entries gone from memory, the same for every disk entry of a pass; collected on first use
        private @Nullable List<String> goneFromMemory;

        private Lookup() {
        }

        private void ensureIndexed() {
            if (indexed) {
                return;
            }
            for (Map.Entry<String, EntrySnapshot> entry : entriesById.entrySet()) {
                entry.getValue().citationKey().ifPresent(key -> byKey.computeIfAbsent(key, _ -> new ArrayList<>()).add(entry));
                byContentExceptKey.computeIfAbsent(entry.getValue().withoutKey(), _ -> new ArrayList<>()).add(entry);
            }
            indexed = true;
        }

        /// The id of the in-memory entry the given disk entry was taken from: by citation key, or else by the
        /// remaining content, which covers entries without a key as well as a key changed on disk. Among several
        /// candidates (keys need not be unique, entries may be duplicated) the one with identical content wins;
        /// when that leaves more than one, the entry is not associated at all rather than with the wrong one.
        public Optional<String> baseIdOf(BibEntry remote) {
            return find(remote).map(Map.Entry::getKey);
        }

        /// A disk entry without in-memory counterpart is either new on disk, or was deleted in memory (and possibly
        /// modified on disk as well). Only an entry whose baseline counterpart is gone from memory counts as deleted
        /// there; a duplicate of an entry still in memory is an addition. Keep every plausible deleted origin so the
        /// caller can send ambiguous renames to review and retain their ancestors for the next scan.
        ///
        /// @param remote         the entry found on disk
        /// @param existsInMemory whether the in-memory entry with the given id still exists
        /// @return the possible origins among entries deleted in memory, or an empty list for a new disk entry
        public List<String> deletedOriginsOf(BibEntry remote, Predicate<String> existsInMemory) {
            Optional<String> identified = baseIdOf(remote);
            if (identified.isPresent()) {
                return identified.filter(id -> !existsInMemory.test(id)).stream().toList();
            }
            if (goneFromMemory == null) {
                goneFromMemory = entriesById.keySet().stream().filter(id -> !existsInMemory.test(id)).toList();
            }
            EntrySnapshot snapshot = EntrySnapshot.view(remote);
            return goneFromMemory.stream().filter(id -> isClose(entriesById.get(id), snapshot)).toList();
        }

        /// Identical content under the same key is the entry itself; identical content under another key is the entry
        /// renamed; only then does a same-key entry with other content count, and each only when unambiguous.
        private Optional<Map.Entry<String, EntrySnapshot>> find(BibEntry remote) {
            ensureIndexed();
            EntrySnapshot snapshot = EntrySnapshot.view(remote);
            List<Map.Entry<String, EntrySnapshot>> byKeyCandidates = snapshot.citationKey().map(key -> byKey.getOrDefault(key, List.of())).orElse(List.of());
            List<Map.Entry<String, EntrySnapshot>> identicalWithKey = byKeyCandidates.stream().filter(entry -> entry.getValue().equals(snapshot)).toList();
            if (!identicalWithKey.isEmpty()) {
                return single(identicalWithKey);
            }
            List<Map.Entry<String, EntrySnapshot>> sameContent = byContentExceptKey.getOrDefault(snapshot.withoutKey(), List.of());
            if (!sameContent.isEmpty()) {
                return single(sameContent);
            }
            return single(byKeyCandidates);
        }

        private static Optional<Map.Entry<String, EntrySnapshot>> single(List<Map.Entry<String, EntrySnapshot>> candidates) {
            return candidates.size() == 1 ? Optional.of(candidates.getFirst()) : Optional.empty();
        }
    }

    public Lookup lookup() {
        return new Lookup();
    }

    public boolean hasEntry(String entryId) {
        return entriesById.containsKey(entryId);
    }

    /// An entry present on both sides, whose baseline is looked up by the in-memory entry's id.
    public Side sideOfEntry(BibEntry local, BibEntry remote) {
        return sideOf(entriesById.get(local.getId()), EntrySnapshot.view(local), EntrySnapshot.view(remote));
    }

    /// An in-memory entry without counterpart on disk is either deleted on disk, or new in memory (and possibly
    /// modified on disk as well).
    public Side sideOfDeletedEntry(BibEntry local) {
        EntrySnapshot base = entriesById.get(local.getId());
        if (base == null) {
            return Side.MEMORY;
        }
        return base.equals(EntrySnapshot.view(local)) ? Side.DISK : Side.BOTH;
    }

    /// An entry deleted in memory that the disk still has: unchanged there, only the deletion counts; otherwise both
    /// sides changed it.
    ///
    /// @param originId the baseline entry the disk entry was taken from, see [Lookup#deletedOriginsOf]
    public Side sideOfEntryDeletedInMemory(String originId, BibEntry remote) {
        return EntrySnapshot.view(remote).equals(entriesById.get(originId)) ? Side.MEMORY : Side.BOTH;
    }

    /// Result of a field-level merge.
    ///
    /// @param merged      the in-memory entry with everything taken over that only the disk changed; what both sides changed differently keeps the in-memory value
    /// @param ancestor    the common ancestor once `merged` is in the library: the disk version, except that conflicting items keep the ancestor they had
    /// @param conflicting whether something was changed differently on both sides and is left for a review
    public record EntryMerge(BibEntry merged, BibEntry ancestor, boolean conflicting) {
    }

    /// Field-level merge of an entry modified on both sides: disk wins for every field memory left alone, memory wins
    /// where disk left the field alone or changed it differently.
    // [impl->req~ux.external-library-changes.underscore-fields~1]
    public EntryMerge mergeEntry(BibEntry local, BibEntry remote) {
        EntrySnapshot base = entriesById.get(local.getId());
        // Without a common ancestor (entry new on both sides), an empty entry of the in-memory type makes every field
        // an addition. Check the type separately, since there is no ancestral type to compare against.
        BibEntry ancestor = base == null ? new BibEntry(local.getType()) : base.toEntry();
        BibEntry merged = new BibEntry(local);
        BibEntry nextAncestor = new BibEntry(remote);
        boolean conflicting = false;

        if ((base == null && !local.getType().equals(remote.getType()))
                || ConflictRules.entryTypeChangedDifferently(ancestor, local, remote)) {
            nextAncestor.setType(ancestor.getType());
            conflicting = true;
        } else if (base != null && !ancestor.getType().equals(remote.getType())) {
            merged.setType(remote.getType());
        }

        if (ancestor.getUserComments().equals(local.getUserComments())) {
            merged.setCommentsBeforeEntry(remote.getUserComments());
        } else if (sideOf(ancestor.getUserComments(), local.getUserComments(), remote.getUserComments()) == Side.BOTH
                && !local.getUserComments().equals(remote.getUserComments())) {
            nextAncestor.setCommentsBeforeEntry(ancestor.getUserComments());
            conflicting = true;
        }

        for (Field field : ConflictRules.conflictingFields(ancestor, local, remote)) {
            ancestor.getField(field).ifPresentOrElse(
                    value -> nextAncestor.setField(field, value),
                    () -> nextAncestor.clearField(field));
            conflicting = true;
        }
        FieldPatchComputer.computeAllFields(ancestor, local, remote).forEach((field, value) -> {
            if (value == null) {
                merged.clearField(field);
            } else {
                merged.setField(field, value);
            }
        });
        // The copy's parsed serialization describes the original local contents.
        merged.setChanged(true);
        return new EntryMerge(merged, nextAncestor, conflicting);
    }

    /// Whether the settings differ, leaving aside the groups, which are judged on their own ([#sideOfGroups]).
    public boolean hasDifferentSettings(MetaData local, MetaData remote) {
        return !settingsOf(serialize(local, citationKeyPatterns)).equals(settingsOf(serialize(remote, citationKeyPatterns)));
    }

    /// The metadata without the groups.
    public Side sideOfSettings(MetaData local, MetaData remote) {
        return sideOf(settingsOf(metaData), settingsOf(serialize(local, citationKeyPatterns)), settingsOf(serialize(remote, citationKeyPatterns)));
    }

    public Side sideOfGroups(MetaData local, MetaData remote) {
        return sideOf(groupsOf(metaData), groupsOf(serialize(local, citationKeyPatterns)), groupsOf(serialize(remote, citationKeyPatterns)));
    }

    private static Map<String, String> settingsOf(Map<String, String> serialized) {
        Map<String, String> settings = new HashMap<>(serialized);
        settings.keySet().removeIf(LibraryBaseline::isGroupKey);
        return settings;
    }

    private static Map<String, String> groupsOf(Map<String, String> serialized) {
        Map<String, String> groups = new HashMap<>(serialized);
        groups.keySet().removeIf(key -> !isGroupKey(key));
        return groups;
    }

    public Side sideOfPreamble(@Nullable String local, @Nullable String remote) {
        return sideOf(preamble, local, remote);
    }

    /// @param local  the content in memory, `null` when the string does not exist in memory
    /// @param remote the content on disk, `null` when the string does not exist on disk
    public Side sideOfString(String name, @Nullable String local, @Nullable String remote) {
        return sideOf(strings.get(name), local, remote);
    }

    /// A string that exists on disk only. The two-way comparison cannot see that it is the renamed form of a baseline
    /// string when memory deleted that string, so the content is matched against the baseline: a deletion in memory
    /// against a rename on disk is a conflict.
    ///
    /// @param existsInMemory whether memory has a string of the given name
    public Side sideOfAddedString(String name, String content, Predicate<String> existsInMemory) {
        if (strings.containsKey(name)) {
            return sideOf(strings.get(name), null, content);
        }
        // Only an unambiguous source counts: with several equal-valued strings gone from memory, nothing says which one was renamed
        long deletedWithSameContent = strings.entrySet().stream()
                                             .filter(base -> base.getValue().equals(content) && !existsInMemory.test(base.getKey()))
                                             .count();
        return deletedWithSameContent == 1 ? Side.BOTH : Side.DISK;
    }

    /// A string renamed on disk is taken over only if memory neither touched the old string, nor already uses the new
    /// name, nor deleted a string of that name.
    ///
    /// @param existsInMemory whether memory has a string of the given name
    public Side sideOfStringRename(String oldName, String oldContent, String newName, Predicate<String> existsInMemory) {
        boolean oldUntouchedInMemory = Objects.equals(strings.get(oldName), oldContent);
        boolean newNameUnused = !strings.containsKey(newName) && !existsInMemory.test(newName);
        return oldUntouchedInMemory && newNameUnused ? Side.DISK : Side.BOTH;
    }

    /// Among the given baseline entries, the one a disk entry most likely was taken from when neither key nor exact
    /// content match anymore: same type and at most one field besides the citation key differing, and only when
    /// exactly one candidate is that close.
    public Optional<String> closestOf(Collection<String> candidateIds, BibEntry remote) {
        EntrySnapshot snapshot = EntrySnapshot.view(remote);
        List<String> closest = candidateIds.stream()
                                           .filter(id -> isClose(entriesById.get(id), snapshot))
                                           .limit(2)
                                           .toList();
        return closest.size() == 1 ? Optional.of(closest.getFirst()) : Optional.empty();
    }

    private static boolean isClose(@Nullable EntrySnapshot candidate, EntrySnapshot snapshot) {
        return candidate != null && differsInAtMostOneField(candidate, snapshot);
    }

    /// Compares every unmatched addition with every candidate, so it stops at the second difference and copies nothing.
    private static boolean differsInAtMostOneField(EntrySnapshot one, EntrySnapshot other) {
        if (!one.type().equals(other.type())) {
            return false;
        }
        int differences = one.comments().equals(other.comments()) ? 0 : 1;
        for (Map.Entry<Field, String> field : one.fields().entrySet()) {
            if (field.getKey() != InternalField.KEY_FIELD && !field.getValue().equals(other.fields().get(field.getKey())) && ++differences > 1) {
                return false;
            }
        }
        for (Field field : other.fields().keySet()) {
            if (field != InternalField.KEY_FIELD && !one.fields().containsKey(field) && ++differences > 1) {
                return false;
            }
        }
        return true;
    }

    /// `null` stands for "absent" on that side.
    private static <T> Side sideOf(@Nullable T base, @Nullable T local, @Nullable T remote) {
        boolean localChanged = !Objects.equals(base, local);
        boolean remoteChanged = !Objects.equals(base, remote);
        if (localChanged && remoteChanged) {
            return Side.BOTH;
        }
        return remoteChanged ? Side.DISK : Side.MEMORY;
    }

    // Advancing the baseline after a scan or a review: an item whose disk version was applied, or judged and declined,
    // has the disk version as its ancestor from then on. What memory still holds differently is an unsaved edit, not
    // an external change.

    /// A baseline to advance item by item, leaving this one as it is.
    public LibraryBaseline copy() {
        return new LibraryBaseline(new HashMap<>(entriesById), new HashMap<>(metaData), preamble, new HashMap<>(strings), citationKeyPatterns);
    }

    /// The disk version of the entry with the given in-memory id becomes its ancestor.
    public void recordEntry(String entryId, BibEntry disk) {
        entriesById.put(entryId, EntrySnapshot.of(disk));
    }

    /// The entry is gone from disk.
    public void forgetEntry(String entryId) {
        entriesById.remove(entryId);
    }

    /// The disk metadata becomes the ancestor, except for the groups, which are judged on their own.
    public void recordMetaData(MetaData disk) {
        record(serialize(disk, citationKeyPatterns), key -> !isGroupKey(key));
    }

    /// The given group tree, as found on disk, becomes the ancestor of the groups.
    public void recordGroups(GroupTreeNode diskRoot) {
        MetaData groupsOnly = new MetaData();
        groupsOnly.setGroups(diskRoot);
        record(serialize(groupsOnly, citationKeyPatterns), LibraryBaseline::isGroupKey);
    }

    public void forgetGroups() {
        metaData.keySet().removeIf(LibraryBaseline::isGroupKey);
    }

    private void record(Map<String, String> serialized, Predicate<String> keys) {
        metaData.keySet().removeIf(keys);
        serialized.forEach((key, value) -> {
            if (keys.test(key)) {
                metaData.put(key, value);
            }
        });
    }

    private static boolean isGroupKey(String key) {
        return MetaData.GROUPSTREE.equals(key) || MetaData.GROUPSTREE_LEGACY.equals(key);
    }

    public void recordPreamble(@Nullable String disk) {
        preamble = disk;
    }

    /// @param content the string's content on disk, `null` when the string does not exist on disk
    public void recordString(String name, @Nullable String content) {
        if (content == null) {
            strings.remove(name);
        } else {
            strings.put(name, content);
        }
    }

    // Carrying over items from a previous baseline: an external change that was not applied must be seen against the
    // same ancestor next time, otherwise the current in-memory version would pass as the common ancestor.

    public void keepEntry(LibraryBaseline previous, String entryId) {
        EntrySnapshot base = previous.entriesById.get(entryId);
        if (base == null) {
            entriesById.remove(entryId);
        } else {
            entriesById.put(entryId, base);
        }
    }

    /// Keeps the previous settings; the groups are kept on their own ([#keepGroups]).
    public void keepSettings(LibraryBaseline previous) {
        record(previous.metaData, key -> !isGroupKey(key));
    }

    public void keepGroups(LibraryBaseline previous) {
        record(previous.metaData, LibraryBaseline::isGroupKey);
    }

    public void keepPreamble(LibraryBaseline previous) {
        preamble = previous.preamble;
    }

    public void keepString(LibraryBaseline previous, String name) {
        String base = previous.strings.get(name);
        if (base == null) {
            strings.remove(name);
        } else {
            strings.put(name, base);
        }
    }

    /// The encoding is not part of the serialized metadata (it is written as a file header instead), but it is part
    /// of what the two-way comparison reports.
    private static Map<String, String> serialize(MetaData metaData, GlobalCitationKeyPatterns citationKeyPatterns) {
        Map<String, String> serialized = new HashMap<>(MetaDataSerializer.getSerializedStringMap(metaData, citationKeyPatterns));
        serialized.put(ENCODING_KEY, metaData.getEncoding().map(Charset::name).orElse(""));
        // The synchronization setting itself is never synchronized: switching it on in memory must not be undone by
        // the older value in the file, nor must the file switch it off under a running synchronization
        serialized.remove(MetaData.SYNCHRONIZE_WITH_FILE);
        serialized.remove(MetaData.MERGE_CONFLICTED_COPIES);
        serialized.remove(MetaData.MERGED_CONFLICTED_COPY_VERSIONS);
        serialized.remove(MetaData.DELETED_COPY_ITEMS);
        return serialized;
    }
}
