/*
 * > [!IMPORTANT]
 * > This project does not accept fully AI-generated pull requests. AI tools may only be used for assistance. You must understand and take responsibility for every change you submit.
 * >
 * > Read and follow:
 * > • [AGENTS.md](./AGENTS.md)
 * > • [CONTRIBUTING.md](./CONTRIBUTING.md)
 */
package org.jabref.logic.layout.format;

import java.util.Optional;
import java.util.regex.Pattern;

import org.jabref.logic.formatter.bibtexfields.NormalizePagesFormatter;
import org.jabref.logic.util.strings.NormalizeUtils;

import com.google.common.base.CharMatcher;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
enum PageRangeFormatter {
    FIRST,
    LAST;

    private static final Pattern PAGE_SEPARATOR = Pattern.compile("[ \\-\\u2013\\u2014]+");
    private static final NormalizePagesFormatter PAGE_NORMALIZER = new NormalizePagesFormatter();

    String format(@Nullable String pages) {
        String normalizedPages = PAGE_NORMALIZER.format(NormalizeUtils.toNFKC(pages).orElse(""));
        String[] pageParts = PAGE_SEPARATOR.split(normalizedPages);
        if (pageParts.length == 2) {
            return this == FIRST ? pageParts[0] : pageParts[1];
        }
        if (this == FIRST) {
            if (pageParts.length == 1 && normalizedPages.endsWith("--")) {
                // Keep the original spelling of an incomplete range.
                return Optional.ofNullable(pages).map(CharMatcher.whitespace()::trimFrom).orElse("");
            }
            return normalizedPages;
        }
        return pageParts.length == 0 ? "" : pageParts[0];
    }
}
