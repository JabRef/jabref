package org.jabref.model.entry.event;

/// This enum represents the context EntriesEvents were sent from.
public enum EntriesEventSource {
    LOCAL,
    /// A local file import that assigns its own selected groups.
    LOCAL_FILE_IMPORT,
    SHARED,
    UNDO,
    CLEANUP_TIMESTAMP,
    SAVE_ACTION
}
