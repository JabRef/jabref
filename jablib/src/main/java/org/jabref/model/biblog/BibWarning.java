package org.jabref.model.biblog;

import org.jabref.model.entry.field.Field;

/// Represents a warning message parsed from a BibTeX .blg file.
/// e.g. [SeverityType] -- [Message] in [EntryKey]
///
/// @param field the affected field, [org.jabref.model.entry.field.InternalField#KEY_FIELD] if the warning is not about a specific field
public record BibWarning(
        SeverityType severityType,
        String message,
        Field field,
        String entryKey) {
}
