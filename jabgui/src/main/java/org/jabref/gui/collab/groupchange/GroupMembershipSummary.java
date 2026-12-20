package org.jabref.gui.collab.groupchange;

import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.logic.l10n.Localization;

import org.jspecify.annotations.NullMarked;

@NullMarked
final class GroupMembershipSummary {
    private GroupMembershipSummary() {
    }

    static String counts(GroupMembershipDiff change) {
        return Localization.lang("%0 — Saved library: %1 → Backup: %2", change.groupPath(), change.originalCount(), change.newCount());
    }

    static String difference(GroupMembershipDiff change) {
        int additions = change.added().size() + change.addedToLibrary().size();
        int removals = change.removed().size() + change.removedFromLibrary().size();
        if (removals > 0 && additions > 0) {
            return Localization.lang("%0, %1", removed(removals), added(additions));
        }
        return removals > 0 ? removed(removals) : added(additions);
    }

    private static String removed(int count) {
        return count == 1 ? Localization.lang("1 entry removed") : Localization.lang("%0 entries removed", count);
    }

    private static String added(int count) {
        return count == 1 ? Localization.lang("1 entry added") : Localization.lang("%0 entries added", count);
    }
}
