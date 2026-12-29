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
import org.jabref.model.entry.Month;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;

class RegExpBasedFileFinder implements FileFinder {

    private static final String EXT_MARKER = "__EXTENSION__";

    private static final Pattern ESCAPE_PATTERN = Pattern.compile("([^\\\\])\\\\([^\\\\])");

    private static final Pattern DATE_MARKER_PATTERN = Pattern.compile("(?<!\\\\)\\[(?i:date)\\]");

    private final String regExp;
    private final Character keywordDelimiter;
    private final BibDatabase database;

    /// @param regExp   The expression deciding which names are acceptable.
    /// @param database The database for resolving strings and inherited fields.
    RegExpBasedFileFinder(String regExp, Character keywordDelimiter, BibDatabase database) {
        this.regExp = regExp;
        this.keywordDelimiter = keywordDelimiter;
        this.database = database;
    }

    /// Creates a pattern that matches the file name with any bracketed patterns expanded.
    ///
    /// @throws IOException throws an IOException if a PatternSyntaxException occurs
    private Pattern createFileNamePattern(String fileName, String extensionRegExp, BibEntry entry) throws IOException {
        // Protect the extension marker so that it isn't treated as a bracketed pattern
        String filePart = fileName.replace("[extension]", EXT_MARKER);

        // We need to supply a custom function to deal with the content of a bracketed expression and expandBracketContent is the default function
        Function<String, String> expandBracket = BracketedPattern.expandBracketContent(keywordDelimiter, entry, database);
        // but, we want to post-process the expanded content so that it can be used as a regex for finding a file name
        Function<String, String> bracketToFileNameRegex = expandBracket.andThen(RegExpBasedFileFinder::toFileNameRegex);

        String expandedBracketAsFileNameRegex = BracketedPattern.expandBrackets(filePart, bracketToFileNameRegex);

        String fileNamePattern = expandedBracketAsFileNameRegex
                .replaceAll(EXT_MARKER, extensionRegExp) // Replace the extension marker
                .replaceAll("\\\\\\\\", "\\\\");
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
        return expandedContent.equals(cleanedContent) ? Pattern.quote(expandedContent) :
               "(" + Pattern.quote(expandedContent) + ")|(" + Pattern.quote(cleanedContent) + ")";
    }

    /// Method for searching for files using regexp. A list of extensions and directories can be
    /// given.
    ///
    /// @param entry       The entry to search for.
    /// @param extensions  The extensions that are acceptable.
    /// @param directories The root directories to search.
    /// @return A list of files paths matching the given criteria.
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

    /// Builds date candidates for `[DATE]` pattern matching, ordered from most to least specific.
    ///
    /// Uses the `date` field if present. Otherwise, constructs a date from the `year`, `month`, and `day` fields.
    /// BibTeX month strings (e.g., `#jul#`) are normalized to two-digit numbers via [Month#parse(String)].
    ///
    /// For example, a date of `2021-07-07` produces `["2021-07-07", "2021-07", "2021"]`.
    ///
    /// @param entry the bibliography entry to extract date information from
    /// @return date candidates in decreasing specificity, or an empty list if no date information is available
    private List<String> getDateFallbackCandidates(BibEntry entry) {
        // The date alias can synthesize a date before its month macro has been resolved.
        Optional<String> date = entry.getField(StandardField.DATE).map(database::resolveForStrings).or(() -> {
                                         Optional<String> year = entry.getResolvedFieldOrAlias(StandardField.YEAR, database);
                                         if (year.isEmpty()) {
                                             return Optional.empty();
                                         }
                                         Optional<String> month = entry.getResolvedFieldOrAlias(StandardField.MONTH, database)
                                                                       .map(value -> Month.parse(value).map(Month::getTwoDigitNumber).orElse(value));
                                         Optional<String> day = entry.getResolvedFieldOrAlias(StandardField.DAY, database);
                                         if (month.isPresent() && day.isPresent()) {
                                             return Optional.of(year.get() + "-" + month.get() + "-" + day.get());
                                         }
                                         return month.map(s -> year.get() + "-" + s).or(() -> year);
                                     })
                                     // Handle date ranges (e.g. "2021-01-01/2021-12-31") — use only the start date
                                     .map(d -> d.contains("/") ? d.substring(0, d.indexOf('/')) : d);

        if (date.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> candidates = new ArrayList<>();
        String[] parts = date.get().split("-");
        for (int i = parts.length; i >= 1; i--) {
            candidates.add(String.join("-", Arrays.copyOfRange(parts, 0, i)));
        }
        return candidates;
    }

    /// Searches the given directory and filename pattern for a file for the
    /// BibTeX entry.
    ///
    /// Used to fix:
    ///
    /// http://sourceforge.net/tracker/index.php?func=detail&aid=1503410&group_id=92314&atid=600309
    ///
    /// Requirements:
    ///
    /// - Be able to find the associated PDF in a set of given directories.
    /// - Be able to return a relative path or absolute path.
    /// - Be fast.
    /// - Allow for flexible naming schemes in the PDFs.
    ///
    /// Syntax scheme for file:
    ///
    /// - * Any subDir
    /// - ** Any subDir (recursive)
    /// - [key] Key from BibTeX file and database
    /// - .* Anything else is taken to be a Regular expression.
    ///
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

            if (dirToProcess.matches("^.:$")) { // Windows Drive Letter
                currentDirectory = Path.of(dirToProcess + '/');
                continue;
            }
            switch (dirToProcess) {
                case "." -> {
                    // Stay in current directory
                }
                case ".." -> {
                    currentDirectory = currentDirectory.getParent();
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

    @NullMarked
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
            List<Pattern> patterns = patternsByExpression.get(fileNameExpression);
            if (patterns == null) {
                patterns = new ArrayList<>(bestCandidate + 1);
                for (int i = 0; i <= bestCandidate; i++) {
                    patterns.add(createFileNamePattern(fileNameExpression, extensionRegExp, candidates.get(i)));
                }
                patternsByExpression.put(fileNameExpression, patterns);
            }

            List<Pattern> candidatePatterns = patterns;
            try (Stream<Path> paths = Files.walk(directory, 1, FileVisitOption.FOLLOW_LINKS)) {
                paths.forEach(path -> matchFile(path, candidatePatterns));
            } catch (UncheckedIOException exception) {
                throw exception.getCause();
            }
        }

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
