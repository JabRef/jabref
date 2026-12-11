package org.jabref.logic.formatter.bibtexfields;

import java.util.regex.Matcher;

import org.jabref.logic.formatter.Formatter;
import org.jabref.logic.l10n.Localization;

import org.jspecify.annotations.NonNull;

public class EscapePercentSignFormatter extends Formatter {

    @Override
    public String getName() {
        return Localization.lang("Escape percent sign");
    }

    @Override
    public String getKey() {
        return "escapePercentSign";
    }

    @Override
    public String format(@NonNull String value) {
        return value.replaceAll("(?<!\\\\)%", Matcher.quoteReplacement("\\%"));
    }

    @Override
    public String getDescription() {
        return Localization.lang("Escape percent sign");
    }

    @Override
    public String getExampleInput() {
        return "Text%with%percent%sign";
    }
}
