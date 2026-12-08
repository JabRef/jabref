package org.jabref.logic.integrity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jabref.logic.formatter.Formatter;
import org.jabref.logic.formatter.bibtexfields.EscapeDollarSignFormatter;
import org.jabref.logic.formatter.bibtexfields.EscapePercentSignFormatter;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.strings.LatexSpecialCharacters;
import org.jabref.logic.util.strings.LatexSpecialCharacters.LiteralIssue;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Reports unescaped special characters in LaTeX fields alongside the syntax checks in [LatexIntegrityChecker].
// [impl->req~entry-editor.latex-special-characters~6]
@NullMarked
public class LatexSpecialCharacterChecker implements EntryChecker {
    private static final Pattern STRING_REFERENCE = Pattern.compile("#([\\p{L}\\p{Nd}:_*+./'-]+)#");

    private final BibDatabase database;
    private final BooleanSupplier checkInlineUrls;

    public LatexSpecialCharacterChecker(BibDatabase database) {
        this(database, () -> false);
    }

    LatexSpecialCharacterChecker(BibDatabaseContext context) {
        this(context.getDatabase(), context::isBiblatexMode);
    }

    private LatexSpecialCharacterChecker(BibDatabase database, BooleanSupplier checkInlineUrls) {
        this.database = database;
        this.checkInlineUrls = checkInlineUrls;
    }

    @Override
    public List<IntegrityMessage> check(BibEntry entry) {
        List<IntegrityMessage> messages = new ArrayList<>();
        entry.getFieldMap().forEach((field, value) -> {
            if (!isCheckedField(field)) {
                return;
            }
            String resolved = database.resolveForStrings(value);
            Set<Integer> offsets = new LinkedHashSet<>();
            Map<LiteralIssue, Map<Character, Integer>> literalCounts = new LinkedHashMap<>();
            boolean reportInlineUrls = checkInlineUrls.getAsBoolean();
            LatexSpecialCharacters.forEachFieldIssue(resolved, offsets::add, (literalIssue, offset) -> {
                if (reportInlineUrls || literalIssue == LiteralIssue.KEY_PERCENT) {
                    literalCounts.computeIfAbsent(literalIssue, _ -> new LinkedHashMap<>()).merge(resolved.charAt(offset), 1, Integer::sum);
                }
            });
            reportUndefinedStrings(resolved, offsets, entry, field, messages);

            Map<Character, Integer> counts = new LinkedHashMap<>();
            offsets.forEach(offset -> counts.merge(resolved.charAt(offset), 1, Integer::sum));
            counts.forEach((character, count) -> messages.add(new IntegrityMessage(message(character, count), entry, field, getFixer(character))));
            literalCounts.forEach((literalIssue, issueCounts) -> issueCounts.forEach((character, count) -> messages.add(new IntegrityMessage(literalMessage(literalIssue, character, count), entry, field, literalIssue == LiteralIssue.INLINE_URL_CHARACTER ? getFixer(character) : null))));
        });
        return messages;
    }

    private static @Nullable Formatter getFixer(char character) {
        return switch (character) {
            case '%' ->
                    new EscapePercentSignFormatter();
            case '$' ->
                    new EscapeDollarSignFormatter();
            default ->
                    null;
        };
    }

    private static void reportUndefinedStrings(String value, Set<Integer> offsets, BibEntry entry, Field field, List<IntegrityMessage> messages) {
        Matcher references = STRING_REFERENCE.matcher(value);
        int nextStart = 0;
        while (references.find(nextStart)) {
            nextStart = references.end();
            if (!offsets.contains(references.start()) || !offsets.contains(nextStart - 1)) {
                nextStart--;
                continue;
            }
            String label = references.group(1);
            if (BibtexString.startsWithAsciiDigit(label)) {
                continue;
            }

            messages.add(new IntegrityMessage(Localization.lang("Undefined BibTeX string '%0'", label), entry, field));
            for (int offset = references.start(); offset < nextStart; offset++) {
                offsets.remove(offset);
            }
        }
    }

    static boolean isCheckedField(Field field) {
        return isLatexTextField(field) && field != InternalField.KEY_FIELD;
    }

    static boolean isLatexTextField(Field field) {
        return FieldFactory.isLatexField(field) && field != StandardField.GROUPS && field != StandardField.OWNER && field != StandardField.PDF && field != StandardField.PS;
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

    private static String literalMessage(LiteralIssue issue, char character, int count) {
        return switch (issue) {
            case INLINE_URL_CHARACTER ->
                    Localization.lang("Found %0 unescaped '%1' in inline URLs", count, character);
            case INLINE_URL_DELIMITER ->
                    Localization.lang("Use braces or '|' instead of '%0' as an inline URL delimiter", character);
            case KEY_PERCENT ->
                    Localization.lang("Percent signs in citation, reference, or label keys (%0). Rename the keys and update their references", count);
        };
    }
}
