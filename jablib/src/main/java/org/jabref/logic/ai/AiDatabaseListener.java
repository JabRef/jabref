package org.jabref.logic.ai;

import org.jabref.model.database.BibDatabaseContext;

public interface AiDatabaseListener {
    void setupDatabase(BibDatabaseContext databaseContext);
}
