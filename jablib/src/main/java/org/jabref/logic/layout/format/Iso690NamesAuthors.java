package org.jabref.logic.layout.format;

import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;

import org.jabref.logic.layout.LayoutFormatter;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.entry.Author;
import org.jabref.model.entry.AuthorList;

public class Iso690NamesAuthors implements LayoutFormatter {

    @Override
    public String format(String s) {
        if (StringUtil.isBlank(s)) {
            return "";
        }

        List<Author> authors = AuthorList.parse(s).getAuthors();
        StringJoiner formatted = new StringJoiner(", ");
        for (int i = 0; i < authors.size(); i++) {
            Author author = authors.get(i);
            StringJoiner name = new StringJoiner(", ");
            // ISO 690 formats family names in uppercase to distinguish them from given names (e.g. "SMITH, Sandra").
            String family = author.getNamePrefixAndFamilyName().toUpperCase(Locale.ROOT);
            if (!family.isEmpty()) {
                name.add(family);
            }
            author.getNameSuffix().ifPresent(name::add);
            author.getGivenName().ifPresent(name::add);

            // Per ISO 690 (https://www.iso.org/standard/72642.html), the final two creators are joined using
            // the bibliography language's conjunction; JabRef's ISO 690 templates use Spanish (" y ").
            if ((i == authors.size() - 1) && (i > 0)) {
                return formatted + " y " + name;
            }
            formatted.add(name.toString());
        }
        return formatted.toString();
    }
}
