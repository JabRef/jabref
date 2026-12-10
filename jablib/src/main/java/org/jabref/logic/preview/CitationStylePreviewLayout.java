package org.jabref.logic.preview;

import java.util.List;

import org.jabref.logic.citationstyle.CitationStyle;
import org.jabref.logic.citationstyle.CitationStyleGenerator;
import org.jabref.logic.citationstyle.CitationStyleOutputFormat;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;

public record CitationStylePreviewLayout(
        CitationStyle citationStyle,
        BibEntryTypesManager bibEntryTypesManager) implements PreviewLayout {

    @Override
    public String generatePreview(BibEntry entry, BibDatabaseContext databaseContext) {
        if (!citationStyle.hasBibliography()) {
            // style has no bibliography formatting instructions - fall back to citation
            return CitationStyleGenerator.generateCitation(List.of(entry), citationStyle.getSource(), CitationStyleOutputFormat.HTML, databaseContext, bibEntryTypesManager);
        }
        return CitationStyleGenerator.generateBibliography(List.of(entry), citationStyle.getSource(), CitationStyleOutputFormat.HTML, databaseContext, bibEntryTypesManager).getFirst();
    }

    @Override
    public String getDisplayName() {
        return citationStyle.getTitle();
    }

    @Override
    public String getText() {
        return citationStyle.getSource();
    }

    public String getFilePath() {
        return citationStyle.getFilePath();
    }

    @Override
    public String getName() {
        return citationStyle.getTitle();
    }

    @Override
    public String getPersistenceKey() {
        return getFilePath();
    }

    @Override
    public String getShortTitle() {
        return citationStyle.getShortTitle();
    }
}
