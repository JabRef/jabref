package org.jabref.logic.util.io;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiPredicate;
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
        Matcher dateMatcher = DATE_MARKER_PATTERN.matcher(this.regExp);
        if (dateMatcher.find()) {
            List<String> candidates = getDateFallbackCandidates(entry);
            for (String candidate : candidates) {
                BibEntry entryWithCandidate = new BibEntry(entry).withField(StandardField.DATE, candidate);
                List<Path> results = findFile(entryWithCandidate, directories, extensionRegExp);
                if (!results.isEmpty()) {
                    return results;
                }
            }
        }
        return findFile(entry, directories, extensionRegExp);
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
        Optional<String> year = entry.getField(StandardField.YEAR);
        Optional<String> month = entry.getField(StandardField.MONTH).map(rawMonth -> Month.parse(rawMonth).map(Month::getTwoDigitNumber).orElse(rawMonth));
        Optional<String> day = entry.getField(StandardField.DAY);

        Optional<String> date = entry.getField(StandardField.DATE).or(() -> {
                                         if (year.isEmpty()) {
                                             return Optional.empty();
                                         }
                                         if (month.isPresent() && day.isPresent()) {
                                             return Optional.of(year.get() + "-" + month.get() + "-" + day.get());
                                         }
                                         if (month.isPresent()) {
                                             return Optional.of(year.get() + "-" + month.get());
                                         }
                                         return year;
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
    /// @param entry non-null
    /// @param dirs  A set of root directories to start the search from. Paths are returned relative to these directories if relative is set to true. These directories will not be expanded or anything. Use the file attribute for this.
    /// @return Will return the first file found to match the given criteria or
    /// null if none was found.
    private List<Path> findFile(BibEntry entry, List<Path> dirs, String extensionRegExp) throws IOException {
        Map<String, Pattern> fileNamePatterns = new HashMap<>();
        List<Path> res = new ArrayList<>();
        for (Path directory : dirs) {
            res.addAll(findFile(entry, directory, regExp, extensionRegExp, fileNamePatterns));
        }
        return res;
    }

    /// The actual work-horse. Will find absolute filepaths starting from the
    /// given directory using the given regular expression string for search.
    private List<Path> findFile(BibEntry entry, Path directory, String file, String extensionRegExp, Map<String, Pattern> fileNamePatterns) throws IOException {
        List<Path> resultFiles = new ArrayList<>();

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
            return resultFiles;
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
                case "*" -> { // for all direct subdirs
                    String restOfFileString = StringUtil.join(fileParts, "/", index + 1, fileParts.length);

                    final Path rootDirectory = currentDirectory;
                    try (Stream<Path> pathStream = Files.walk(currentDirectory, 1)) {
                        List<Path> subDirs = pathStream
                                .filter(path -> isSubDirectory(rootDirectory, path))  // We only want to transverse directories (and not the current one; this is already done below)
                                .toList();

                        for (Path subDir : subDirs) {
                            resultFiles.addAll(findFile(entry, subDir, restOfFileString, extensionRegExp, fileNamePatterns));
                        }
                    } catch (UncheckedIOException ioe) {
                        throw ioe.getCause();
                    }
                }
                case "**" -> { // for all direct and indirect subdirs
                    String restOfFileString = StringUtil.join(fileParts, "/", index + 1, fileParts.length);

                    final Path rootDirectory = currentDirectory;
                    try (Stream<Path> pathStream = Files.walk(currentDirectory)) {
                        List<Path> subDirs = pathStream
                                .filter(path -> isSubDirectory(rootDirectory, path))  // We only want to transverse directories (and not the current one; this is already done below)
                                .toList();

                        for (Path subDir : subDirs) {
                            resultFiles.addAll(findFile(entry, subDir, restOfFileString, extensionRegExp, fileNamePatterns));
                        }
                    } catch (UncheckedIOException ioe) {
                        throw ioe.getCause();
                    }
                }
            } // End process directory information
        }

        // Last step: check if the given file can be found in this directory
        String fileNameExpression = fileParts[fileParts.length - 1];
        Pattern fileNamePattern = fileNamePatterns.get(fileNameExpression);
        if (fileNamePattern == null) {
            fileNamePattern = createFileNamePattern(fileNameExpression, extensionRegExp, entry);
            fileNamePatterns.put(fileNameExpression, fileNamePattern);
        }
        Pattern toMatch = fileNamePattern;
        BiPredicate<Path, BasicFileAttributes> matcher = (path, _) -> toMatch.matcher(path.getFileName().toString()).matches();
        try (Stream<Path> pathStream = Files.find(currentDirectory, 1, matcher, FileVisitOption.FOLLOW_LINKS)) {
            resultFiles.addAll(pathStream.toList());
        } catch (UncheckedIOException uncheckedIOException) {
            // Previously, an empty list were returned here on both IOException and UncheckedIOException
            throw uncheckedIOException.getCause();
        }
        return resultFiles;
    }

    private boolean isSubDirectory(Path rootDirectory, Path path) {
        return !rootDirectory.equals(path) && Files.isDirectory(path);
    }
}
