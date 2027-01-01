package org.jabref.model.entry.event;

/// This enum represents the context EntriesEvents were sent from.
public enum EntriesEventSource {
    /// An existing entry being replaced while preserving citation links in other entries.
    /// The removal of the old version is followed by the insertion of the new version, which has the same
    /// shared identity (see [org.jabref.model.undo.UndoableReplaceEntry]).
    ENTRY_REPLACEMENT,
    LOCAL,
    /// A local file import that assigns its own selected groups.
    LOCAL_FILE_IMPORT,
    SHARED,
    UNDO,
    CLEANUP_TIMESTAMP,
    SAVE_ACTION
}
