package org.jabref.logic.search;

import com.ibm.icu.text.Normalizer2;
import com.ibm.icu.text.UnicodeSet;
import com.ibm.icu.text.UnicodeSetSpanner;
import org.jspecify.annotations.NullMarked;

/// Removes nonspacing accents while preserving unrelated characters and default-ignorable marks.
@NullMarked
public final class AccentFolding {

    // Include Arabic maddah and hamza explicitly alongside the combining diacritic blocks.
    private static final UnicodeSet ACCENTS = new UnicodeSet("""
            [[[
                [:block=Combining Diacritical Marks:]
                [:block=Combining Diacritical Marks Extended:]
                [:block=Combining Diacritical Marks Supplement:]
                [:block=Combining Diacritical Marks for Symbols:]
                [:block=Combining Half Marks:]
                \u0653-\u0655
            ]&[:Mn:]]-[:Default_Ignorable_Code_Point:]]
            """).freeze();
    private static final Normalizer2 NFD = Normalizer2.getNFDInstance();
    private static final UnicodeSetSpanner ACCENT_REMOVER = new UnicodeSetSpanner(ACCENTS);

    private AccentFolding() {
    }

    public static boolean isAscii(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0x7f) {
                return false;
            }
        }
        return true;
    }

    public static boolean hasAccents(String text) {
        return !isAscii(text) && ACCENTS.containsSome(NFD.normalize(text));
    }

    public static String fold(String text) {
        StringBuilder folded = null;
        int unchangedStart = 0;
        for (int start = 0; start < text.length(); ) {
            int codePoint = text.codePointAt(start);
            int end = start + Character.charCount(codePoint);
            String replacement = null;
            if (codePoint > 0x7f) {
                if (ACCENTS.contains(codePoint)) {
                    replacement = "";
                } else {
                    // Preserve canonical decompositions unrelated to accents, such as Hangul syllables.
                    String decomposed = NFD.getDecomposition(codePoint);
                    if (decomposed != null && ACCENTS.containsSome(decomposed)) {
                        replacement = ACCENT_REMOVER.deleteFrom(decomposed);
                    }
                }
            }
            if (replacement != null) {
                if (folded == null) {
                    folded = new StringBuilder(text.length());
                }
                folded.append(text, unchangedStart, start).append(replacement);
                unchangedStart = end;
            }
            start = end;
        }
        return folded == null ? text : folded.append(text, unchangedStart, text.length()).toString();
    }
}
