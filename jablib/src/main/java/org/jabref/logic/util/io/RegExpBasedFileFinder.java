package org.jabref.logic.util.io;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Stream;

import org.jabref.logic.citationkeypattern.BracketedPattern;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.Date;
import org.jabref.model.entry.Month;
import org.jabref.model.entry.field.StandardField;

import com.google.common.base.Strings;

class RegExpBasedFileFinder implements FileFinder {

    private static final String EXT_MARKER = "__EXTENSION__";

    private static final Pattern EXT_MARKER_PATTERN = Pattern.compile(EXT_MARKER);
    private static final Pattern ESCAPE_PATTERN = Pattern.compile("([^\\\\])\\\\([^\\\\])");

    private static final Pattern DATE_MARKER_PATTERN = Pattern.compile("(?<!\\\\)\\[(?i:date)\\]");
    private static final Pattern WINDOWS_DRIVE_PATTERN = Pattern.compile("^.:$");

    private final String regExp;
    private final Character keywordDelimiter;
    private final BibDatabase library;

    /// @param regExp  The expression deciding which names are acceptable.
    /// @param library The library for resolving strings and inherited fields.
    RegExpBasedFileFinder(String regExp, Character keywordDelimiter, BibDatabase library) {
        this.regExp = regExp;
        this.keywordDelimiter = keywordDelimiter;
        this.library = library;
    }

    /// Creates a pattern that matches the file name with any bracketed patterns expanded.
    /// [impl->req~logic.externalfiles.regex.resolved-fields~1]
    ///
    /// @throws IOException if the expanded filename expression is invalid
    private Pattern createFileNamePattern(String fileName, String extensionRegExp, BibEntry entry) throws IOException {
        // Protect the extension marker so that it isn't treated as a bracketed pattern
        String filePart = fileName.replace("[extension]", EXT_MARKER);

        // We need to supply a custom function to deal with the content of a bracketed expression and expandBracketContent is the default function
        Function<String, String> expandBracket = BracketedPattern.expandBracketContent(keywordDelimiter, entry, library);
        // but, we want to post-process the expanded content so that it can be used as a regex for finding a file name
        Function<String, String> bracketToFileNameRegex = expandBracket.andThen(RegExpBasedFileFinder::toFileNameRegex);

        String expandedBracketAsFileNameRegex = BracketedPattern.expandBrackets(filePart, bracketToFileNameRegex);

        String fileNamePattern = EXT_MARKER_PATTERN.matcher(expandedBracketAsFileNameRegex)
                                                   .replaceAll(extensionRegExp)
                                                   .replace("\\\\", "\\");
        try {
            return Pattern.compile('^' + fileNamePattern + '$', Pattern.CASE_INSENSITIVE);
        } catch (PatternSyntaxException e) {
            throw new IOException("There is a syntax error in the regular expression %s used to search for files".formatted(fileNamePattern), e);
        }
    }

    /// Helper method for both exact matching (if the file name were not created by JabRef) and cleaned file name matching.
    ///
    /// @param expandedContent the expanded content of a bracketed expression
    /// @return a String representation of a regex matching the expanded content and the expanded content cleaned for file name use
    private static String toFileNameRegex(String expandedContent) {
        String cleanedContent = FileNameCleaner.cleanFileName(expandedContent);
        // One capturing group per alternative keeps the group numbers for backreferences in user-defined expressions.
        return expandedContent.equals(cleanedContent) ? quote(expandedContent) :
               "(?:(" + quote(expandedContent) + ")|(" + quote(cleanedContent) + "))";
    }

    /// Quotes the content without producing consecutive backslashes, which [#createFileNamePattern] collapses.
    /// [Pattern#quote] produces them if the content contains `\E`.
    private static String quote(String content) {
        return "\\Q" + content.replace("\\", "\\E\\x5C\\Q") + "\\E";
    }

    /// Matches filenames against the regular expression after expanding entry fields and BibTeX strings.
    /// For `[date]`, matches at the most specific available date take priority across all search roots.
    ///
    /// @param entry       The entry to search for.
    /// @param directories The root directories to search.
    /// @param extensions  The extensions accepted by the `[extension]` marker.
    /// @return All matching paths, or an empty list when no files match.
    /// @throws IOException if reading a directory fails or the expanded filename expression is invalid
    @Override
    public List<Path> findAssociatedFiles(BibEntry entry, List<Path> directories, List<String> extensions) throws IOException {
        String extensionRegExp = '(' + String.join("|", extensions) + ')';
        List<BibEntry> candidates = new ArrayList<>();
        if (DATE_MARKER_PATTERN.matcher(regExp).find()) {
            for (String date : getDateFallbackCandidates(entry)) {
                candidates.add(new BibEntry(entry).withField(StandardField.DATE, date));
            }
        }
        candidates.add(entry);

        FileNameSearch search = new FileNameSearch(candidates, extensionRegExp);
        for (Path directory : directories) {
            findFiles(directory, regExp, search);
        }
        return search.matches;
    }

    /// Uses the expanded date if it is nonempty, or builds one from resolved year, month, and day fields.
    /// For a range, uses the start date. Returns candidates from most to least specific.
    /// For example, `2021-07-07` produces `2021-07-07`, `2021-07`, and `2021`.
    private List<String> getDateFallbackCandidates(BibEntry entry) {
        // The date alias can synthesize a date before its month macro has been resolved.
        String startDate = entry.getField(StandardField.DATE)
                                .map(library::resolveForStrings)
                                .filter(value -> !value.isEmpty())
                                .or(() -> getDateFromFields(entry))
                                .or(() -> entry.getResolvedFieldOrAlias(StandardField.DATE, library))
                                .orElse("");
        if (startDate.isEmpty()) {
            return List.of();
        }

        int rangeSeparator = startDate.indexOf('/');
        if (rangeSeparator >= 0) {
            startDate = startDate.substring(0, rangeSeparator);
        }

        String[] parts = startDate.split("-");
        List<String> candidates = new ArrayList<>();
        for (int i = parts.length; i >= 1; i--) {
            candidates.add(String.join("-", Arrays.copyOfRange(parts, 0, i)));
        }
        return candidates;
    }

    /// Assembles a partial date from resolved fields and normalizes days and recognized months to two digits.
    /// [impl->req~logic.externalfiles.regex.date-month-normalization~1]
    private Optional<String> getDateFromFields(BibEntry entry) {
        String year = entry.getResolvedFieldOrAlias(StandardField.YEAR, library).orElse("");
        if (year.isEmpty()) {
            return Optional.empty();
        }

        String month = entry.getResolvedFieldOrAlias(StandardField.MONTH, library).orElse("");
        if (month.isEmpty()) {
            return Optional.of(year);
        }

        // Built-in month strings take precedence, because a library may redefine `#nov#` to a localized name such as
        // "marraskuu", which would be parsed as March. Inherited months only fall back to them through the date alias.
        String normalizedMonth = entry.getField(StandardField.MONTH)
                                      .flatMap(value -> Month.getMonthByShortName(value.replace("#", "")))
                                      .or(() -> Month.parse(month))
                                      .or(() -> entry.getResolvedFieldOrAlias(StandardField.DATE, library)
                                                     .flatMap(Date::parse)
                                                     .flatMap(Date::getMonth))
                                      .map(Month::getTwoDigitNumber)
                                      .orElse(month);
        String yearAndMonth = year + "-" + normalizedMonth;
        String day = entry.getResolvedFieldOrAlias(StandardField.DAY, library).orElse("");
        return Optional.of(day.isEmpty() ? yearAndMonth : yearAndMonth + "-" + Strings.padStart(day, 2, '0'));
    }

    /// Visits the directories selected by `*` (direct children) and `**` (all descendants),
    /// and matches the final component as a filename regular expression.
    private void findFiles(Path directory, String file, FileNameSearch search) throws IOException {
        String fileName = file;
        Path currentDirectory;
        if (fileName.startsWith("/")) {
            currentDirectory = Path.of(".");
            fileName = fileName.substring(1);
        } else {
            currentDirectory = directory;
        }

        // Escape handling...
        Matcher m = ESCAPE_PATTERN.matcher(fileName);
        StringBuilder s = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(s, m.group(1) + '/' + m.group(2));
        }
        m.appendTail(s);
        fileName = s.toString();
        String[] fileParts = fileName.split("/");

        if (fileParts.length == 0) {
            return;
        }

        for (int index = 0; index < (fileParts.length - 1); index++) {
            String dirToProcess = fileParts[index];

            if (WINDOWS_DRIVE_PATTERN.matcher(dirToProcess).matches()) {
                currentDirectory = Path.of(dirToProcess + '/');
                continue;
            }
            switch (dirToProcess) {
                case "." -> {
                    // Stay in current directory
                }
                case ".." -> {
                    // getParent() only removes the last name and returns null for paths such as "." or "C:/"
                    currentDirectory = currentDirectory.resolve("..").normalize();
                }
                case "*",
                     "**" -> {
                    String restOfFileString = StringUtil.join(fileParts, "/", index + 1, fileParts.length);
                    int depth = "*".equals(dirToProcess) ? 1 : Integer.MAX_VALUE;
                    Path rootDirectory = currentDirectory;
                    try (Stream<Path> pathStream = Files.find(rootDirectory, depth,
                            (path, attributes) -> !rootDirectory.equals(path)
                                    && (attributes.isDirectory() || (attributes.isSymbolicLink() && Files.isDirectory(path))))) {
                        List<Path> subDirs = pathStream.toList();
                        for (Path subDir : subDirs) {
                            findFiles(subDir, restOfFileString, search);
                        }
                    } catch (UncheckedIOException ioe) {
                        throw ioe.getCause();
                    }
                }
            } // End process directory information
        }

        search.matchFiles(currentDirectory, fileParts[fileParts.length - 1]);
    }

    private final class FileNameSearch {
        private final List<BibEntry> candidates;
        private final String extensionRegExp;
        private final Map<String, List<Pattern>> patternsByExpression = new HashMap<>();
        private final List<Path> matches = new ArrayList<>();
        private int bestCandidate;

        private FileNameSearch(List<BibEntry> candidates, String extensionRegExp) {
            this.candidates = candidates;
            this.extensionRegExp = extensionRegExp;
            bestCandidate = candidates.size() - 1;
        }

        private void matchFiles(Path directory, String fileNameExpression) throws IOException {
            if (!patternsByExpression.containsKey(fileNameExpression)) {
                List<Pattern> newPatterns = new ArrayList<>(bestCandidate + 1);
                for (int i = 0; i <= bestCandidate; i++) {
                    newPatterns.add(createFileNamePattern(fileNameExpression, extensionRegExp, candidates.get(i)));
                }
                patternsByExpression.put(fileNameExpression, newPatterns);
            }

            List<Pattern> patterns = patternsByExpression.get(fileNameExpression);
            try (Stream<Path> paths = Files.walk(directory, 1, FileVisitOption.FOLLOW_LINKS)) {
                // The walk starts with the directory itself, and a root directory has no file name
                paths.filter(path -> !path.equals(directory))
                     .forEach(path -> matchFile(path, patterns));
            } catch (UncheckedIOException exception) {
                throw exception.getCause();
            }
        }

        // [impl->req~logic.externalfiles.regex.date-specificity~1]
        private void matchFile(Path path, List<Pattern> patterns) {
            String fileName = path.getFileName().toString();
            for (int candidate = 0; candidate <= bestCandidate; candidate++) {
                if (patterns.get(candidate).matcher(fileName).matches()) {
                    // A more specific date wins even when its file is in a later directory.
                    if (candidate < bestCandidate) {
                        matches.clear();
                        bestCandidate = candidate;
                    }
                    matches.add(path);
                    return;
                }
            }
        }
    }
}
