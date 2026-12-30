package org.jabref.model;

import java.util.List;

import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;

/// Interpreted version of JabRefClipBoardData
/// Also used in a non-clipboard case at internal transfers at JabRef
public record TransferInformation(
        BibDatabaseContext bibDatabaseContext,
        TransferMode transferMode,
        List<BibEntry> sourceEntries
) {
    public TransferInformation(BibDatabaseContext bibDatabaseContext, TransferMode transferMode) {
        this(bibDatabaseContext, transferMode, List.of());
    }
}
