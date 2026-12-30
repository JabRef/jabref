package org.jabref.gui.groups;

import java.util.List;

import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.NullMarked;

/// Entries whose Search group membership is ready for the table to use.
@NullMarked
public record SearchGroupMembershipUpdatedEvent(List<BibEntry> entries) {
}
