package org.jabref.logic.texparser;

import java.util.Collection;
import java.util.Comparator;
import java.util.regex.Pattern;

import org.jabref.model.texparser.Citation;

public class LatexCitationKeyUpdater {

    private static final Pattern PROTECTED_TEXT =
            Pattern.compile("\\\\\\\\|\\\\%|%.*|\\\\verb(?![a-zA-Z])\\*?([^\\s])(?:.*?\\1|.*$)");

    private static final Pattern TOKENS = Pattern.compile(
            PROTECTED_TEXT.pattern()
                    + "|\\R|\\\\begin\\{(?<env>verbatim\\*?)\\}",
            Pattern.MULTILINE);

    public String updateLine(String line,
                             Collection<Citation> citations,
                             String oldKey,
                             String newKey) {

        StringBuilder updatedLine = new StringBuilder(line);

        citations.stream()
                 .sorted(Comparator.comparingInt(Citation::colStart)
                                   .reversed())
                 .forEach(citation -> {
                     int start = citation.colStart();
                     int end = citation.colEnd();

                     if (line.equals(citation.lineText())
                             && start >= 0 && end >= start
                             && end <= line.length()
                             && !oldKey.isBlank()
                             && line.substring(start, end).strip().equals(oldKey)) {

                         int keyStart = line.indexOf(oldKey, start);

                         updatedLine.replace(keyStart,
                                 keyStart + oldKey.length(), newKey);
                     }
                 });

        return updatedLine.toString();
    }

    public String updateCitationKey(String document, String oldKey, String newKey) {
        var matcher = TOKENS.matcher(document);
        StringBuilder output = new StringBuilder();
        int start = 0;

        while (matcher.find(start)) {
            output.append(updateSegment(
                    document.substring(start, matcher.start()),
                    oldKey, newKey));

            int end = matcher.end();

            if (matcher.group("env") != null) {
                String closing = "\\end{" + matcher.group("env") + "}";
                int pos = document.indexOf(closing, end);

                end = pos < 0
                      ? document.length()
                      : pos + closing.length();
            }

            output.append(document, matcher.start(), end);
            start = end;
        }

        return output.append(updateSegment(
                document.substring(start), oldKey, newKey)).toString();
    }

    private String updateSegment(String text, String oldKey, String newKey) {
        var result = new DefaultLatexParser().parse(text);

        return updateLine(text, result.getCitations().values(),
                oldKey, newKey);
    }
}
