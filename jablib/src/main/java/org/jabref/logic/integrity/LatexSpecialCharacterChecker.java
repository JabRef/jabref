package org.jabref.logic.integrity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.strings.LatexSpecialCharacters;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;

/// Reports unescaped special characters in LaTeX fields alongside the syntax checks in [LatexIntegrityChecker].
// [impl->req~entry-editor.latex-special-characters~2]
@NullMarked
public class LatexSpecialCharacterChecker implements EntryChecker {
    private final BibDatabase database;

    public LatexSpecialCharacterChecker(BibDatabase database) {
        this.database = database;
    }

    @Override
    public List<IntegrityMessage> check(BibEntry entry) {
        List<IntegrityMessage> messages = new ArrayList<>();
        entry.getFieldMap().forEach((field, value) -> {
            if (!isCheckedField(field)) {
                return;
            }
            String resolved = database.resolveForStrings(value);
            Map<Character, Integer> counts = new LinkedHashMap<>();
            LatexSpecialCharacters.forEachUnescaped(resolved, offset -> counts.merge(resolved.charAt(offset), 1, Integer::sum));
            counts.forEach((character, count) -> messages.add(new IntegrityMessage(message(character, count), entry, field)));
        });
        return messages;
    }

    private static boolean isCheckedField(Field field) {
        return FieldFactory.isLatexField(field)
                && field != StandardField.PDF
                && field != StandardField.PS
                && field != InternalField.KEY_FIELD;
    }

    private static String message(char character, int count) {
        return switch (character) {
            case '%' ->
                    Localization.lang("Found %0 unescaped '%'", count);
            case '&' ->
                    Localization.lang("Found %0 unescaped '&'", count);
            default ->
                    Localization.lang("Found %0 unescaped '%1'", count, character);
        };
    }
}
