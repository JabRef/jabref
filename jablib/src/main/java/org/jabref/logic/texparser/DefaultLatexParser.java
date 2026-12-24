package org.jabref.logic.texparser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.LineNumberReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.channels.ClosedChannelException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jabref.model.texparser.LatexParserResult;
import org.jabref.model.texparser.LatexParserResults;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DefaultLatexParser implements LatexParser {

    private static final Logger LOGGER = LoggerFactory.getLogger(DefaultLatexParser.class);
    private static final String TEX_EXT = ".tex";
    private static final String BIB_EXT = ".bib";

    /// It is allowed to add new cite commands for pattern matching. Some valid examples: "citep", "[cC]ite", and
    /// "[cC]ite(author|title|year|t|p)?".
    private static final String[] CITE_COMMANDS = {
            "[cC]ite(alt|alp|author|authorfull|date|num|p|t|text|title|url|year|yearpar)?",
            "([aA]|[aA]uto|fnote|foot|footfull|full|no|[nN]ote|[pP]aren|[pP]note|[tT]ext|[sS]mart|super)cite([s*]?)",
            "footcitetext", "(block|text)cquote"
    };
    private static final String CITATION_KEYS_GROUP = "keys";
    private static final Pattern CITE_PATTERN = Pattern.compile(
            "\\\\(%s)\\*?(?:\\[(?:[^\\]]*)\\]){0,2}\\{(?<%s>[^\\}]*)\\}(?:\\{[^\\}]*\\})?".formatted(
                    String.join("|", CITE_COMMANDS), CITATION_KEYS_GROUP));

    private static final String BIBLIOGRAPHY_GROUP = "bib";
    private static final Pattern BIBLIOGRAPHY_PATTERN = Pattern.compile(
            "\\\\(?:bibliography|addbibresource)\\{(?<%s>[^\\}]*)\\}".formatted(BIBLIOGRAPHY_GROUP));

    private static final String INCLUDE_GROUP = "file";
    private static final Pattern INCLUDE_PATTERN = Pattern.compile(
            "\\\\(?:include|input)\\{(?<%s>[^\\}]*)\\}".formatted(INCLUDE_GROUP));

    private static final String CITATION_KEY_INSIDE_GROUP = "key";
    private static final Pattern CITATION_KEY_INSIDE_PATTERN = Pattern.compile("(?<%s>[^,]+)".formatted(CITATION_KEY_INSIDE_GROUP), Pattern.CASE_INSENSITIVE);

    private static final Pattern PROTECTED_TEXT = Pattern.compile("\\\\\\\\|\\\\%|%.*|\\\\verb(?![a-zA-Z])\\*?([^\\s])(?:.*?\\1|.*$)");

    private static final Pattern PROTECTED_REGIONS = Pattern.compile(
            PROTECTED_TEXT.pattern()
                    + "|\\\\begin\\{(?<env>verbatim\\*?|lstlisting\\*?|minted|Verbatim)\\}",
            Pattern.MULTILINE);
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");

    @Override
    public LatexParserResult parse(String citeString) {
        Path path = Path.of("");
        LatexParserResult result = new LatexParserResult(path);
        matchCitations(path, citeString, result);
        return result;
    }

    @Override
    public Optional<LatexParserResult> parse(Path latexFile) {
        if (!Files.exists(latexFile)) {
            LOGGER.error("File does not exist: {}", latexFile);
            return Optional.empty();
        }

        LatexParserResult latexParserResult = new LatexParserResult(latexFile);

        try (InputStream inputStream = Files.newInputStream(latexFile);
             Reader reader = new InputStreamReader(inputStream, StandardCharsets.UTF_8);
             LineNumberReader lineNumberReader = new LineNumberReader(reader)) {
            StringBuilder document = new StringBuilder();
            for (String line = lineNumberReader.readLine(); line != null; line = lineNumberReader.readLine()) {
                document.append(line).append('\n');
                // Skip comments and blank lines.
                if (line.isBlank() || line.trim().charAt(0) == '%') {
                    continue;
                }
                matchBibFile(latexFile, line, latexParserResult);
                matchNestedFile(latexFile, line, latexParserResult);
            }
            matchCitations(latexFile, document.toString(), latexParserResult);
        } catch (ClosedChannelException _) {
            // User changed the underlying LaTeX file
            // We ignore this error and just continue with parsing
            LOGGER.info("Parsing has been interrupted");
        } catch (IOException | UncheckedIOException e) {
            // Some weird error during reading
            // We ignore this error and just continue with parsing
            LOGGER.info("Error while parsing file {}", latexFile, e);
        }

        return Optional.of(latexParserResult);
    }

    @Override
    public LatexParserResults parse(List<Path> latexFiles) {
        LatexParserResults results = new LatexParserResults();
        latexFiles.forEach(file -> parse(file).ifPresent(result -> results.add(file, result)));
        return results;
    }

    /// Preserve character offsets while hiding comments and literal code from the citation matcher.
    private static String maskProtectedText(String document) {
        StringBuilder masked = new StringBuilder(document);
        Matcher matcher = PROTECTED_REGIONS.matcher(document);
        int end = 0;
        while (matcher.find(end)) {
            end = matcher.end();
            if (matcher.group("env") != null) {
                String closing = "\\end{" + matcher.group("env") + "}";
                int position = document.indexOf(closing, end);
                end = position < 0 ? document.length() : position + closing.length();
            }
            for (int i = matcher.start(); i < end; i++) {
                masked.setCharAt(i, ' ');
            }
        }
        return masked.toString();
    }

    private void matchCitations(Path file, String document, LatexParserResult result) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        Matcher breaks = LINE_BREAK.matcher(document);
        while (breaks.find()) {
            starts.add(breaks.end());
        }
        String[] lines = LINE_BREAK.split(document, -1);
        String masked = maskProtectedText(document);
        Matcher commands = CITE_PATTERN.matcher(masked);
        while (commands.find()) {
            Matcher keys = CITATION_KEY_INSIDE_PATTERN.matcher(masked)
                                                       .region(commands.start(CITATION_KEYS_GROUP), commands.end(CITATION_KEYS_GROUP));
            while (keys.find()) {
                int start = keys.start();
                int end = keys.end();
                if (keys.group().isBlank()) {
                    continue;
                }
                // Keep single-line spacing for existing callers. Trim only multiline spans.
                if (LINE_BREAK.matcher(document).region(start, end).find() || !document.regionMatches(start, masked, start, end - start)) {
                    while (start < end && Character.isWhitespace(masked.charAt(start))) {
                        start++;
                    }
                    while (end > start && Character.isWhitespace(masked.charAt(end - 1))) {
                        end--;
                    }
                }
                int index = Collections.binarySearch(starts, start);
                int row = index >= 0 ? index : -index - 2;
                int column = start - starts.get(row);
                int limit = end - starts.get(row);
                if (limit <= lines[row].length() && document.regionMatches(start, masked, start, end - start)) {
                    result.addKey(document.substring(start, end), file, row + 1, column, limit, lines[row]);
                }
            }
        }
    }

    /// Find BIB files along a specific line and store them.
    private void matchBibFile(Path file, String line, LatexParserResult latexParserResult) {
        Matcher bibliographyMatch = BIBLIOGRAPHY_PATTERN.matcher(line);

        while (bibliographyMatch.find()) {
            for (String bibString : bibliographyMatch.group(BIBLIOGRAPHY_GROUP).split(",")) {
                bibString = bibString.trim();
                Path bibFile = file.getParent().resolve(
                        bibString.endsWith(BIB_EXT)
                        ? bibString
                        : "%s%s".formatted(bibString, BIB_EXT)).normalize();

                if (Files.exists(bibFile)) {
                    latexParserResult.addBibFile(bibFile);
                }
            }
        }
    }

    /// Find inputs and includes along a specific line and store them for parsing later.
    private void matchNestedFile(Path texFile, String line, LatexParserResult latexParserResult) {
        Matcher includeMatch = INCLUDE_PATTERN.matcher(line);

        while (includeMatch.find()) {
            String filenamePassedToInclude = includeMatch.group(INCLUDE_GROUP);
            String texFileName = filenamePassedToInclude.endsWith(TEX_EXT)
                                 ? filenamePassedToInclude
                                 : "%s%s".formatted(filenamePassedToInclude, TEX_EXT);
            Path nestedFile = texFile.getParent().resolve(texFileName).normalize();
            if (Files.exists(nestedFile)) {
                latexParserResult.addNestedFile(nestedFile);
            }
        }
    }
}
