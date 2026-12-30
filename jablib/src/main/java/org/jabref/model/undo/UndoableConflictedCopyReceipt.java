package org.jabref.model.undo;

import java.util.ArrayList;
import java.util.List;

import org.jabref.model.metadata.MetaData;

import org.jspecify.annotations.NullMarked;

/// Records the decision on a copy in the same journal step as its accepted changes.
@NullMarked
public record UndoableConflictedCopyReceipt(MetaData metaData, List<String> removedReceipts, List<String> addedReceipts) implements BibChange {

    public UndoableConflictedCopyReceipt {
        removedReceipts = List.copyOf(removedReceipts);
        addedReceipts = List.copyOf(addedReceipts);
    }

    @Override
    public UndoableConflictedCopyReceipt inverted() {
        return new UndoableConflictedCopyReceipt(metaData, addedReceipts, removedReceipts);
    }

    @Override
    public ApplyResult apply() {
        List<String> receipts = new ArrayList<>(metaData.getMergedConflictedCopyVersions());
        receipts.removeAll(removedReceipts);
        addedReceipts.stream().filter(receipt -> !receipts.contains(receipt)).forEach(receipts::add);
        metaData.setMergedConflictedCopyVersions(receipts);
        return ApplyResult.SUCCESS;
    }
}
