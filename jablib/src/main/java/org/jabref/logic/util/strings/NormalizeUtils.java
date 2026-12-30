package org.jabref.logic.util.strings;

import java.text.Normalizer;

public final class NormalizeUtils {

    /// Normalizes text using Unicode normalization form NFKC
    /// (Compatibility Decomposition, followed by Canonical Composition)
    public static String toNFKC(String input) {
        return Normalizer.normalize(input, Normalizer.Form.NFKC);
    }

    /// Normalizes text by removing diacritical marks
    public static String normalize(String input) {
        return Normalizer.normalize(input, Normalizer.Form.NFD)
                         .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
    }
}
