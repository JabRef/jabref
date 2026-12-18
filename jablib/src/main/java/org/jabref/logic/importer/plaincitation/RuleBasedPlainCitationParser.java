package org.jabref.logic.importer.plaincitation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.identifier.DOI;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.StandardEntryType;

/// Parse a plain citation using regex rules.
///
/// TODO: This class is similar to [org.jabref.logic.importer.fileformat.pdf.RuleBasedBibliographyPdfImporter], we need to unify them.
public class RuleBasedPlainCitationParser implements PlainCitationParser {
    private static final String AUTHOR_TAG = "[author_tag]";
    private static final String URL_TAG = "[url_tag]";
    private static final String YEAR_TAG = "[year_tag]";
    private static final String PAGES_TAG = "[pages_tag]";
    private static final String VOLUME_TAG = "[volume_tag]";
    private static final Pattern TAG_PATTERN = Pattern.compile("\\[\\w+_tag]");
    private static final String INITIALS_GROUP = "INITIALS";
    private static final String LASTNAME_GROUP = "LASTNAME";

    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?:^|[\\W])((ht|f)tp(s?):\\/\\/|www\\.)" +
                    "(([\\w\\-]+\\.)+?([\\w\\-.~]+\\/?)*" +
                    "[\\p{Alnum}.,%_=?&#\\-+()\\[\\]\\*$~@!:/{};']*)",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE | Pattern.DOTALL);

    private static final Pattern YEAR_PATTERN = Pattern.compile(
            "\\d{4}",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE | Pattern.DOTALL);

    /// e.g, Smith, J.
    private static final Pattern AUTHOR_PATTERN = Pattern.compile(
            "(?<" + LASTNAME_GROUP + ">\\p{Lu}\\w+),?\\s(?<" + INITIALS_GROUP + ">(\\p{Lu}\\.\\s){1,2})" +
                    "\\s*(and|,|\\.)*",
            Pattern.MULTILINE | Pattern.DOTALL);

    /// e.g, J., Smith
    private static final Pattern AUTHOR_PATTERN_2 = Pattern.compile(
            "(?<" + INITIALS_GROUP + ">(\\p{Lu}\\.\\s){1,2})(?<" + LASTNAME_GROUP + ">\\p{Lu}\\w+)" +
                    "\\s*(and|,|\\.)*",
            Pattern.MULTILINE | Pattern.DOTALL);

    /// Last name of an undotted author, possibly with several words, e.g., `Di Penta` or `Linares-Vásquez`.
    private static final String UNDOTTED_LASTNAME = "\\p{Lu}[\\p{L}\\p{M}'’´-]*(?:\\s\\p{Lu}[\\p{L}\\p{M}'’´-]*+){0,3}";
    private static final String UNDOTTED_INITIALS = "\\p{Lu}{1,3}";

    /// One "Lastname IN" author as used by Springer and Vancouver styles, e.g., `Di Penta M` or `German DM`.
    private static final Pattern UNDOTTED_AUTHOR_PATTERN = Pattern.compile(
            "(?<" + LASTNAME_GROUP + ">" + UNDOTTED_LASTNAME + ")\\s(?<" + INITIALS_GROUP + ">" + UNDOTTED_INITIALS + ")\\b");

    /// Undotted authors are only accepted as a list at the start of the citation, because elsewhere "Word ABC" is too ambiguous.
    /// The bounded repetitions keep the regex engine's recursion depth small on long input.
    private static final Pattern UNDOTTED_AUTHOR_LIST_PATTERN = Pattern.compile(
            "^\\s*" + UNDOTTED_LASTNAME + "\\s" + UNDOTTED_INITIALS + "\\b" +
                    "(?:\\s*,\\s*(?:and\\s+|&\\s*)?" + UNDOTTED_LASTNAME + "\\s" + UNDOTTED_INITIALS + "\\b){0,99}" +
                    "(?:\\s*,?\\s*et al\\.?)?");

    private static final Pattern PARENTHESIZED_YEAR_PATTERN = Pattern.compile("\\((\\d{4})[a-z]?\\)");

    private static final Pattern VOLUME_NUMBER_PATTERN = Pattern.compile("\\b(\\d{1,4})\\s?\\((\\d{1,4})\\)");

    private static final Pattern PAGE_RANGE_PATTERN = Pattern.compile("\\b(\\d+)\\s?[-‐‑–—]+\\s?(\\d+)\\b");

    private static final Pattern PAGES_PATTERN = Pattern.compile(
            "\\b(p.)?\\s?\\d+(-\\d+)?\\b",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE | Pattern.DOTALL);

    private static final Pattern STARTS_WITH_INITIALS_PATTERN = Pattern.compile(
            "^\\p{Lu}\\.");

    private static final String FULL_NAME_AUTHOR = "\\p{Lu}\\p{L}*,\\s+\\p{Lu}\\p{L}*";

    private static final Pattern FULL_NAME_AUTHOR_PATTERN = Pattern.compile(
            "(?<" + LASTNAME_GROUP + ">\\p{Lu}\\p{L}*),\\s+(?<" + INITIALS_GROUP + ">\\p{Lu}\\p{L}*)");

    private static final Pattern FULL_NAME_AUTHOR_LIST_PATTERN = Pattern.compile(
            "^\\s*" + FULL_NAME_AUTHOR + "(?:(?:\\s*&\\s*|\\s+and\\s+)" + FULL_NAME_AUTHOR + "){0,99}");

    private static final Pattern STANDALONE_NUMBER_PATTERN = Pattern.compile(
            "\\b\\d+\\b");

    private static final Pattern PROCEEDINGS_PATTERN = Pattern.compile(
            "\\b(?:Conference|Proceedings|Symposium|Workshop)\\b",
            Pattern.CASE_INSENSITIVE);

    private List<String> urls;
    private List<String> authors;
    private String year;
    private String pages;
    private String volume;
    private String number;
    private String title;
    private String doi;
    private boolean isArticle;
    private boolean isProceedings;
    private String journalOrPublisher;

    @Override
    public Optional<BibEntry> parsePlainCitation(String text) {
        urls = new ArrayList<>();
        authors = new ArrayList<>();
        year = "";
        pages = "";
        volume = "";
        number = "";
        title = "";
        doi = "";
        isArticle = true;
        isProceedings = false;
        journalOrPublisher = "";

        // DOI is extracted first so a "doi.org" link is recorded as a DOI
        // rather than being swallowed by the generic URL rule.
        String inputWithoutDoi = findDoi(text);
        String inputWithoutUrls = findUrls(inputWithoutDoi);
        String inputWithoutAuthors = findAuthors(inputWithoutUrls);
        String inputWithoutYear = findYear(inputWithoutAuthors);
        String inputWithoutVolume = findVolume(inputWithoutYear);
        String inputWithoutPages = findPages(inputWithoutVolume);
        String nonParsed = findParts(inputWithoutPages);
        return generateEntity(nonParsed);
    }

    private Optional<BibEntry> generateEntity(String input) {
        EntryType type;
        if (isProceedings) {
            type = StandardEntryType.InProceedings;
        } else {
            type = isArticle ? StandardEntryType.Article : StandardEntryType.Book;
        }
        BibEntry extractedEntity = new BibEntry(type);
        extractedEntity.setField(StandardField.AUTHOR, String.join(" and ", authors));
        extractedEntity.setField(StandardField.URL, String.join(", ", urls));
        extractedEntity.setField(StandardField.YEAR, year);
        extractedEntity.setField(StandardField.PAGES, pages);
        extractedEntity.setField(StandardField.VOLUME, volume);
        extractedEntity.setField(StandardField.NUMBER, number);
        extractedEntity.setField(StandardField.TITLE, title);
        if (!doi.isEmpty()) {
            extractedEntity.setField(StandardField.DOI, doi);
        }
        if (isProceedings) {
            extractedEntity.setField(StandardField.BOOKTITLE, journalOrPublisher);
        } else if (isArticle) {
            extractedEntity.setField(StandardField.JOURNAL, journalOrPublisher);
        } else {
            extractedEntity.setField(StandardField.PUBLISHER, journalOrPublisher);
        }
        extractedEntity.setField(StandardField.COMMENT, stripTags(input).replaceAll("^[\\s\\p{Punct}]+$", ""));
        return Optional.of(extractedEntity);
    }

    private String findUrls(String input) {
        Matcher matcher = URL_PATTERN.matcher(input);
        while (matcher.find()) {
            urls.add(input.substring(matcher.start(1), matcher.end()));
        }
        return fixSpaces(matcher.replaceAll(URL_TAG));
    }

    /// Extracts the first DOI found in `input`, stores its canonical form in [#doi],
    /// and returns `input` with the matched DOI (including any leading `doi:` or
    /// `https://doi.org/` prefix) removed so the remaining rules do not reparse it as a
    /// URL or title.
    ///
    /// The DOI is replaced with an empty string rather than a placeholder token: [#findParts]
    /// later infers the title and journal/publisher from the count of non-numeric segments, and a
    /// placeholder would skew that count because DOIs typically contain digits while a token like
    /// `[doi_tag]` would not.
    ///
    /// Called before [#findUrls] so a `doi.org` link is recorded as a DOI rather
    /// than being swallowed by the generic URL rule.
    ///
    /// @param input raw citation text
    /// @return the input with the DOI stripped, or the original input if no DOI was found
    private String findDoi(String input) {
        return DOI.findInText(input)
                  .map(parsed -> {
                      doi = parsed.asString();
                      return fixSpaces(DOI.replaceInText(input, ""));
                  })
                  .orElse(input);
    }

    private String findYear(String input) {
        Matcher matcher = YEAR_PATTERN.matcher(input);
        while (matcher.find()) {
            String yearCandidate = input.substring(matcher.start(), matcher.end());
            if (isPlausibleYear(yearCandidate)) {
                year = yearCandidate;
                // "(2017)" is replaced including its parentheses, so that they do not end up in the title
                String withoutParenthesizedYear = PARENTHESIZED_YEAR_PATTERN.matcher(input)
                                                                            .replaceAll(match -> match.group(1).equals(year) ? YEAR_TAG : Matcher.quoteReplacement(match.group()));
                return fixSpaces(withoutParenthesizedYear.replace(year, YEAR_TAG));
            }
        }
        return input;
    }

    private static boolean isPlausibleYear(String candidate) {
        int year = Integer.parseInt(candidate);
        return (year > 1700) && (year <= Calendar.getInstance().get(Calendar.YEAR));
    }

    private String findAuthors(String input) {
        Matcher startsWithInitials = STARTS_WITH_INITIALS_PATTERN.matcher(input);
        String currentInput;
        if (startsWithInitials.find()) {
            currentInput = findAuthorsByPattern(input, AUTHOR_PATTERN_2);
        } else {
            currentInput = findAuthorsByPattern(input, AUTHOR_PATTERN);
            currentInput = findAuthorsByPattern(currentInput, AUTHOR_PATTERN_2);
        }
        if (!authors.isEmpty()) {
            return currentInput;
        }
        Matcher fullNameList = FULL_NAME_AUTHOR_LIST_PATTERN.matcher(input);
        if (fullNameList.find()) {
            Matcher author = FULL_NAME_AUTHOR_PATTERN.matcher(fullNameList.group());
            while (author.find()) {
                authors.add(GenerateAuthor(author.group(LASTNAME_GROUP), author.group(INITIALS_GROUP)));
            }
            return fixSpaces(AUTHOR_TAG + " " + input.substring(fullNameList.end()));
        }
        Matcher list = UNDOTTED_AUTHOR_LIST_PATTERN.matcher(input);
        if (!list.find() || list.end() == 0) {
            return input;
        }
        Matcher author = UNDOTTED_AUTHOR_PATTERN.matcher(list.group());
        while (author.find()) {
            // "DM" -> "D. M.", so that BibTeX sees two initials instead of one first name
            authors.add(GenerateAuthor(author.group(LASTNAME_GROUP), author.group(INITIALS_GROUP).replaceAll("\\p{Lu}", "$0. ")));
        }
        return fixSpaces(AUTHOR_TAG + " " + input.substring(list.end()));
    }

    private String findAuthorsByPattern(String input, Pattern pattern) {
        Matcher matcher = pattern.matcher(input);
        while (matcher.find()) {
            authors.add(GenerateAuthor(matcher.group(LASTNAME_GROUP), matcher.group(INITIALS_GROUP)));
        }
        return fixSpaces(matcher.replaceAll(AUTHOR_TAG));
    }

    private String GenerateAuthor(String lastName, String initials) {
        return lastName + ", " + initials.trim();
    }

    private String findVolume(String input) {
        // Volume and number follow the title, so the last match wins over numbers inside the title
        return lastMatch(VOLUME_NUMBER_PATTERN, input)
                .map(match -> {
                    volume = match.group(1);
                    number = match.group(2);
                    return fixSpaces(input.substring(0, match.start()) + VOLUME_TAG + input.substring(match.end()));
                })
                .orElse(input);
    }

    private String findPages(String input) {
        Optional<MatchResult> range = lastMatch(PAGE_RANGE_PATTERN, input);
        if (range.isPresent()) {
            pages = range.get().group(1) + "--" + range.get().group(2);
            return fixSpaces(input.substring(0, range.get().start()) + PAGES_TAG + input.substring(range.get().end()));
        }
        Matcher matcher = PAGES_PATTERN.matcher(input);
        if (matcher.find()) {
            pages = input.substring(matcher.start(), matcher.end());
        }
        return fixSpaces(matcher.replaceFirst(PAGES_TAG));
    }

    private String fixSpaces(String input) {
        return input.replaceAll("[,.!?;:]", "$0 ")
                    .replaceAll("\\p{Lt}", " $0")
                    .replaceAll("\\s+", " ").trim();
    }

    private String findParts(String input) {
        ArrayList<String> lastParts = new ArrayList<>();
        int afterAuthorsIndex = input.lastIndexOf(AUTHOR_TAG);
        if (afterAuthorsIndex == -1) {
            return input;
        } else {
            afterAuthorsIndex += AUTHOR_TAG.length();
        }
        int delimiterIndex = input.lastIndexOf("//");
        if (delimiterIndex != -1) {
            lastParts.add(input.substring(afterAuthorsIndex, delimiterIndex)
                               .replace(YEAR_TAG, "")
                               .replace(PAGES_TAG, ""));
            lastParts.addAll(Arrays.asList(input.substring(delimiterIndex + 2).split(",|\\.")));
        } else {
            lastParts.addAll(Arrays.asList(input.substring(afterAuthorsIndex).split(",|\\.")));
        }
        lastParts.replaceAll(part -> stripTags(part).replaceAll("^[\\s:;,]+|[\\s:;,]+$", ""));
        lastParts.removeIf(String::isEmpty);
        int nonDigitParts = 0;
        for (String part : lastParts) {
            if (STANDALONE_NUMBER_PATTERN.matcher(part).find()) {
                break;
            }
            nonDigitParts++;
        }
        if (nonDigitParts > 0) {
            title = stripSurroundingQuotes(lastParts.getFirst());
        }
        if (nonDigitParts > 1) {
            journalOrPublisher = stripLeadingIn(lastParts.get(1));
            isProceedings = PROCEEDINGS_PATTERN.matcher(journalOrPublisher).find();
        }
        if (nonDigitParts > 2) {
            isArticle = false;
        }
        return fixSpaces(input);
    }

    private static Optional<MatchResult> lastMatch(Pattern pattern, String input) {
        return pattern.matcher(input).results().reduce((_, second) -> second);
    }

    private static String stripTags(String input) {
        return TAG_PATTERN.matcher(input).replaceAll("").replaceAll("\\s+", " ").trim();
    }

    private static String stripSurroundingQuotes(String input) {
        boolean quoted = input.length() >= 2
                && ((input.startsWith("\"") && input.endsWith("\""))
                || (input.startsWith("“") && input.endsWith("”")));
        if (quoted) {
            return input.substring(1, input.length() - 1).trim();
        }
        return input;
    }

    private static String stripLeadingIn(String input) {
        if (input.toLowerCase(Locale.ROOT).startsWith("in ")) {
            return input.substring(3).trim();
        }
        return input;
    }
}
