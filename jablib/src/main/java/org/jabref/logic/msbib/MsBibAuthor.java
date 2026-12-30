package org.jabref.logic.msbib;

import org.jabref.logic.formatter.bibtexfields.RemoveEnclosingBracesFormatter;
import org.jabref.model.entry.Author;

public class MsBibAuthor {

    private static final RemoveEnclosingBracesFormatter REMOVE_BRACES_FORMATTER = new RemoveEnclosingBracesFormatter();

    private final String firstName;
    private final String middleName;
    private final Author author;
    private boolean isCorporate;

    public MsBibAuthor(Author author) {
        this.author = author;

        String[] names = author.getGivenName().orElse("").trim().split(" ", 2);
        this.firstName = names[0];
        this.middleName = names.length > 1 ? names[1].trim() : "";
    }

    public MsBibAuthor(Author author, boolean isCorporate) {
        this(author);
        this.isCorporate = isCorporate;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getMiddleName() {
        return middleName;
    }

    public String getLastName() {
        return REMOVE_BRACES_FORMATTER.format(author.getNamePrefixAndFamilyName());
    }

    public String getFirstLast() {
        return author.getGivenFamily(false);
    }

    public String getLastFirst() {
        return author.getFamilyGiven(false);
    }

    public boolean isCorporate() {
        return isCorporate;
    }
}
