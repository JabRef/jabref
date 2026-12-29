package org.jabref.logic.layout.format;

import java.util.Locale;

import org.jabref.logic.layout.LayoutFormatter;

/// Convert the contents to upper case.
public class ToUpperCase implements LayoutFormatter {

    @Override
    public String format(String fieldText) {
        return fieldText.toUpperCase(Locale.ROOT);
    }
}
