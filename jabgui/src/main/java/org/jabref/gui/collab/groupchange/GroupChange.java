package org.jabref.gui.collab.groupchange;

import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.logic.bibtex.comparator.GroupDiff;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableGroupTreeChange;

public final class GroupChange extends DatabaseChange {
    private final GroupDiff groupDiff;

    public GroupChange(GroupDiff groupDiff, BibDatabaseContext databaseContext, DatabaseChangeResolverFactory databaseChangeResolverFactory) {
        super(databaseContext, databaseChangeResolverFactory);
        this.groupDiff = groupDiff;
        setChangeName(groupDiff.newGroupRoot().isEmpty() ? Localization.lang("Removed all groups")
                                                         : Localization.lang("Modified groups tree"));
    }

    @Override
    public void applyChange(CompoundEdit undoEdit) {
        MetaData metaData = databaseContext.getMetaData();
        undoEdit.applyEdit(new UndoableGroupTreeChange(metaData, metaData.getGroups(), groupDiff.newGroupRoot()));
    }

    public GroupDiff getGroupDiff() {
        return groupDiff;
    }
}
