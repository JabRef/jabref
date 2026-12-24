package org.jabref.logic.layout.format;

import org.jabref.logic.layout.LayoutFormatter;

/// Formatter that returns the last page from the "pages" field, if set.
///
/// For instance, if the pages field is set to "345-360" or "345--360",
/// this formatter will return "360".
/// Leading and trailing whitespace is ignored, so " 345-360" also
/// returns "360".
public class LastPage implements LayoutFormatter {

    @Override
    public String format(String s) {
        return PageRangeFormatter.LAST.format(s);
    }
}
