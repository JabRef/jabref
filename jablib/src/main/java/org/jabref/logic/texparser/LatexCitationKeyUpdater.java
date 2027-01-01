package org.jabref.logic.texparser;

import java.util.Collection;
import java.util.Comparator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jabref.model.texparser.Citation;

public class LatexCitationKeyUpdater {

    private static final Pattern LINE_BREAK = Pattern.compile("\\R");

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
        var citations = new DefaultLatexParser().parse(document).getCitations().values();
        var byLine = citations.stream().collect(Collectors.groupingBy(Citation::line));
        var breaks = LINE_BREAK.matcher(document);
        StringBuilder output = new StringBuilder();
        int start = 0;
        int lineNumber = 1;
        while (true) {
            boolean hasBreak = breaks.find();
            int end = hasBreak ? breaks.start() : document.length();
            String line = document.substring(start, end);
            var matches = byLine.get(lineNumber);
            output.append(matches == null ? line : updateLine(line, matches, oldKey, newKey));
            if (!hasBreak) {
                return output.toString();
            }
            output.append(breaks.group());
            start = breaks.end();
            lineNumber++;
        }
    }
}
