package org.jabref.logic.citationkeypattern;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Scanner;
import java.util.StringJoiner;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jabref.logic.formatter.Formatter;
import org.jabref.logic.formatter.Formatters;
import org.jabref.logic.formatter.bibtexfields.NormalizeNamesFormatter;
import org.jabref.logic.formatter.bibtexfields.RemoveEnclosingBracesFormatter;
import org.jabref.logic.formatter.casechanger.Word;
import org.jabref.logic.integrity.PagesChecker;
import org.jabref.logic.layout.format.RemoveLatexCommandsFormatter;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.Author;
import org.jabref.model.entry.AuthorList;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.Keyword;
import org.jabref.model.entry.KeywordList;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.strings.LatexToUnicodeAdapter;

import com.google.common.annotations.VisibleForTesting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// This class provides methods to expand bracketed expressions, such as
/// `[year]_[author]_[firstpage]`, using information from a provided BibEntry. The above-mentioned expression would yield
/// `2017_Kitsune_123` when expanded using the BibTeX entry `@Article{ authors = {O. Kitsune}, year = {2017},
/// pages={123-6}}`.
///
/// The embedding in JabRef is explained at <a href="https://docs.jabref.org/setup/citationkeypatterns">Customize the citation key generator</a>.
///
public class BracketedPattern {
    private static final Logger LOGGER = LoggerFactory.getLogger(BracketedPattern.class);

    /// The maximum number of characters in the first author's last name.
    private static final int CHARS_OF_FIRST = 5;

    /// The maximum number of name abbreviations that can be used. If there are more authors, `MAX_ALPHA_AUTHORS - 1` name abbreviations will be displayed, and a + sign will be appended at the end.
    private static final int MAX_ALPHA_AUTHORS = 4;

    private static final Pattern DIGITS_PATTERN = Pattern.compile("\\d+");
    private static final Pattern PAGE_NUMBER_PATTERN = Pattern.compile(PagesChecker.PAGE_NUMBER);

    /// Matches everything that is not an uppercase ASCII letter. The intended use is to remove all lowercase letters
    private static final Pattern NOT_CAPITAL_CHARACTER = Pattern.compile("[^A-Z]");

    /// Matches uppercase english letters between "({" and "})", which should be used to abbreviate the name of an institution

    private static final Pattern INLINE_ABBREVIATION = Pattern.compile("(?<=\\(\\{)[A-Z]+(?=}\\))");

    /// Matches with "dep"/"dip", case-insensitive
    private static final Pattern DEPARTMENTS = Pattern.compile("^d[ei]p.*", Pattern.CASE_INSENSITIVE);

    private static final Pattern WHITESPACE = Pattern.compile("\\p{javaWhitespace}");

    private static final RemoveEnclosingBracesFormatter ENCLOSING_BRACES_FORMATTER = new RemoveEnclosingBracesFormatter();

    private enum Institution {
        SCHOOL,
        DEPARTMENT,
        UNIVERSITY,
        TECHNOLOGY;

        /// Matches "uni" followed by "v" or "b", at the start of a string or after a space, case insensitive
        private static final Pattern UNIVERSITIES = Pattern.compile("^uni(v|b|$).*", Pattern.CASE_INSENSITIVE);

        /// Matches with "tech", case-insensitive
        private static final Pattern TECHNOLOGICAL_INSTITUTES = Pattern.compile("^tech.*", Pattern.CASE_INSENSITIVE);

        /// Matches with "dep"/"dip"/"lab", case insensitive
        private static final Pattern DEPARTMENTS_OR_LABS = Pattern.compile("^(d[ei]p|lab).*", Pattern.CASE_INSENSITIVE);

        /// Find which types of institutions have words in common with the given name parts.
        ///
        /// @param nameParts a list of words that constitute parts of an institution's name.
        /// @return set containing all types that matches
        public static EnumSet<Institution> findTypes(List<String> nameParts) {
            EnumSet<Institution> parts = EnumSet.noneOf(Institution.class);
            // Deciding about a part type…
            for (String namePart : nameParts) {
                if (UNIVERSITIES.matcher(namePart).matches()) {
                    parts.add(Institution.UNIVERSITY);
                } else if (TECHNOLOGICAL_INSTITUTES.matcher(namePart).matches()) {
                    parts.add(Institution.TECHNOLOGY);
                } else if (StandardField.SCHOOL.getName().equalsIgnoreCase(namePart)) {
                    parts.add(Institution.SCHOOL);
                } else if (DEPARTMENTS_OR_LABS.matcher(namePart).matches()) {
                    parts.add(Institution.DEPARTMENT);
                }
            }

            if (parts.contains(Institution.TECHNOLOGY)) {
                parts.remove(Institution.UNIVERSITY); // technology institute isn't university :-)
            }

            return parts;
        }
    }

    private final String pattern;

    public BracketedPattern() {
        this.pattern = "";
    }

    public BracketedPattern(String pattern) {
        this.pattern = pattern;
    }

    @Override
    public String toString() {
        return this.getClass().getName() + "[pattern=" + pattern + "]";
    }

    public String expand(BibEntry bibentry) {
        return expandBrackets(this.pattern, expandBracketContent(';', bibentry));
    }

    /// Expands the current pattern using the given bibentry and database. ";" is used as keyword delimiter.
    ///
    /// @param bibentry The bibentry to expand.
    /// @param database The database to use for string-lookups and cross-refs.
    /// @return The expanded pattern. The empty string is returned, if it could not be expanded.
    public String expand(BibEntry bibentry, BibDatabase database) {
        Character keywordDelimiter = ';';
        return expand(bibentry, keywordDelimiter, database);
    }

    /// Expands the current pattern using the given bibentry, keyword delimiter, and database.
    ///
    /// @param bibentry         The bibentry to expand.
    /// @param keywordDelimiter The keyword delimiter to use.
    /// @param database         The database to use for string-lookups and cross-refs.
    /// @return The expanded pattern. The empty string is returned, if it could not be expanded.
    public String expand(BibEntry bibentry, Character keywordDelimiter, BibDatabase database) {
        return expandBrackets(this.pattern, keywordDelimiter, bibentry, database);
    }

    /// Expands a pattern
    ///
    /// @param pattern          The pattern to expand
    /// @param keywordDelimiter The keyword delimiter to use
    /// @param entry            The bibEntry to use for expansion
    /// @param database         The database for field resolving.
    /// @return The expanded pattern. Not null.
    public static String expandBrackets(String pattern, Character keywordDelimiter, BibEntry entry, BibDatabase database) {
        return expandBrackets(pattern, expandBracketContent(keywordDelimiter, entry, database));
    }

    /// Utility method creating a function taking the string representation of the content of a bracketed expression and
    /// expanding it.
    ///
    /// @param keywordDelimiter The keyword delimiter to use
    /// @param entry            The [BibEntry] to use for expansion
    /// @param database         The [BibDatabase] for field resolving.
    /// @return a function accepting a bracketed expression and returning the result of expanding it
    public static Function<String, String> expandBracketContent(Character keywordDelimiter, BibEntry entry, BibDatabase database) {
        return expandBracketContent(keywordDelimiter, field -> entry.getResolvedFieldOrAlias(field, database));
    }

    /// Same as [#expandBracketContent(Character, BibEntry, BibDatabase)], but uses the fields as they are stored in the entry:
    /// BibTeX strings (including month strings such as `#jul#`) are not resolved and no fields are inherited.
    public static Function<String, String> expandBracketContent(Character keywordDelimiter, BibEntry entry) {
        return expandBracketContent(keywordDelimiter, field -> getUnresolvedField(entry, field));
    }

    private static Function<String, String> expandBracketContent(Character keywordDelimiter, Function<Field, Optional<String>> fieldResolver) {
        return (String bracket) -> {
            List<String> fieldParts = parseFieldAndModifiers(bracket);
            // check whether there is a modifier on the end such as
            // ":lower":
            String expandedPattern = getFieldValue(fieldParts.getFirst(), keywordDelimiter, fieldResolver);
            if (fieldParts.size() > 1) {
                // apply modifiers:
                expandedPattern = applyModifiers(expandedPattern, fieldParts, 1, expandBracketContent(keywordDelimiter, fieldResolver));
            }
            return expandedPattern;
        };
    }

    private static Optional<String> getUnresolvedField(BibEntry entry, Field field) {
        if ((InternalField.TYPE_HEADER == field) || (InternalField.OBSOLETE_TYPE_HEADER == field)) {
            return Optional.of(entry.getType().getDisplayName());
        }
        if (InternalField.KEY_FIELD == field) {
            return entry.getCitationKey();
        }
        return entry.getFieldOrAlias(field);
    }

    /// Expands a pattern.
    ///
    /// @param pattern               The pattern to expand
    /// @param bracketContentHandler A function taking the string representation of the content of a bracketed pattern and expanding it
    /// @return The expanded pattern. Not null.
    public static String expandBrackets(String pattern, Function<String, String> bracketContentHandler) {
        StringBuilder expandedPattern = new StringBuilder();
        pattern = pattern.replace("\\\"", "\u0A17");
        // The parser dispatches on single characters only, so each character forms a token of its own.
        Iterator<String> parsedPattern = Arrays.asList(pattern.split("")).iterator();

        while (parsedPattern.hasNext()) {
            String token = parsedPattern.next();
            switch (token) {
                case "\"" ->
                        appendQuote(expandedPattern, parsedPattern);
                case "[" -> {
                    String fieldMarker = contentBetweenBrackets(parsedPattern, pattern);
                    expandedPattern.append(bracketContentHandler.apply(fieldMarker));
                }
                case "\\" -> {
                    if (parsedPattern.hasNext()) {
                        expandedPattern.append(parsedPattern.next());
                    } else {
                        LOGGER.warn("Found a \"\\\" that is not part of an escape sequence");
                    }
                }
                default ->
                        expandedPattern.append(token);
            }
        }

        return expandedPattern.toString().replace("\u0A17", "\\\"");
    }

    /// Returns the content enclosed between brackets, including enclosed quotes, and excluding the paired enclosing brackets.
    /// There may be brackets in it.
    /// Intended to be used by [BracketedPattern#expandBrackets(String, Character, BibEntry, BibDatabase)] when a [
    /// is encountered, and has been consumed, by the tokenizer.
    ///
    /// @param pattern   pattern used by `expandBrackets`, used for logging
    /// @param tokenizer the tokenizer producing the tokens
    /// @return the content enclosed by brackets
    private static String contentBetweenBrackets(Iterator<String> tokenizer, final String pattern) {
        StringBuilder bracketContent = new StringBuilder();
        boolean foundClosingBracket = false;
        int subBrackets = 0;
        // make sure to read until the paired ']'
        while (tokenizer.hasNext() && !foundClosingBracket) {
            String token = tokenizer.next();
            // If the beginning of a quote is found, append the content
            switch (token) {
                case "\"" ->
                        appendQuote(bracketContent, tokenizer);
                case "]" -> {
                    if (subBrackets == 0) {
                        foundClosingBracket = true;
                    } else {
                        subBrackets--;
                        bracketContent.append(token);
                    }
                }
                case "[" -> {
                    subBrackets++;
                    bracketContent.append(token);
                }
                default ->
                        bracketContent.append(token);
            }
        }

        if (!foundClosingBracket) {
            LOGGER.warn("Missing closing bracket ']' in '{}'", pattern);
        } else if (bracketContent.isEmpty()) {
            LOGGER.warn("Found empty brackets \"[]\" in '{}'", pattern);
        }
        return bracketContent.toString();
    }

    /// Appends the content between, and including, two \" to the provided `StringBuilder`. Intended to be
    /// used by [BracketedPattern#expandBrackets(String, Character, BibEntry, BibDatabase)] when a \" is
    /// encountered by the tokenizer.
    ///
    /// @param stringBuilder the `StringBuilder` to which tokens will be appended
    /// @param tokenizer     the tokenizer producing the tokens
    private static void appendQuote(StringBuilder stringBuilder, Iterator<String> tokenizer) {
        stringBuilder.append("\"");  // We know that the previous token was \"
        String token = "";
        while (tokenizer.hasNext() && !"\"".equals(token)) {
            token = tokenizer.next();
            stringBuilder.append(token);
        }
    }

    /// Evaluates the given pattern to the given bibentry and database
    ///
    /// @param entry            The entry to get the field value from
    /// @param pattern          A pattern string (such as auth, pureauth, authorLast)
    /// @param keywordDelimiter The de
    /// @param database         The database to use for field resolving.
    /// @return String containing the evaluation result. Empty string if the pattern cannot be resolved.
    public static String getFieldValue(BibEntry entry, String pattern, Character keywordDelimiter, BibDatabase database) {
        return getFieldValue(pattern, keywordDelimiter, field -> entry.getResolvedFieldOrAlias(field, database));
    }

    private static String getFieldValue(String pattern, Character keywordDelimiter, Function<Field, Optional<String>> fieldResolver) {
        try {
            if (pattern.startsWith("auth") || pattern.startsWith("pureauth")) {
                // result the author
                String unparsedAuthors = fieldResolver.apply(StandardField.AUTHOR).orElse("");

                if (pattern.startsWith("pure")) {
                    // "pure" is used in the context of authors to resolve to authors only and not fallback to editors
                    // The other functionality of the pattern "ForeIni", ... is the same
                    // Thus, remove the "pure" prefix so the remaining code in this section functions correctly
                    //
                    pattern = pattern.substring(4);
                } else if (unparsedAuthors.isEmpty()) {
                    // special feature: A pattern starting with "auth" falls back to the editor
                    unparsedAuthors = fieldResolver.apply(StandardField.EDITOR).orElse("");
                }

                AuthorList authorList = createAuthorList(unparsedAuthors);

                // Gather all author-related checks, so we don't
                // have to check all the time.
                switch (pattern) {
                    case "auth":
                        return firstAuthor(authorList);
                    case "authForeIni":
                        return firstAuthorForenameInitials(authorList);
                    case "authFirstFull":
                        return firstAuthorVonAndLast(authorList);
                    case "authors":
                        return allAuthors(authorList);
                    case "authorsAlpha":
                        return authorsAlpha(authorList);
                    case "authorsAlphaLNI":
                        return authorsAlphaLNI(authorList);
                    case "authorLast":
                        return lastAuthor(authorList);
                    case "authorLastForeIni":
                        return lastAuthorForenameInitials(authorList);
                    case "authorIni":
                        return oneAuthorPlusInitials(authorList);
                    case "auth.auth.ea":
                        return authAuthEa(authorList);
                    case "auth.etal":
                        return authEtal(authorList, ".", ".etal");
                    case "authEtAl":
                        return authEtal(authorList, "", "EtAl");
                    case "authshort":
                        return authShort(authorList);
                }

                if (pattern.matches("authIni[\\d]+")) {
                    int num = Integer.parseInt(pattern.substring(7));
                    return authIniN(authorList, num);
                } else if (pattern.matches("auth[\\d]+_[\\d]+")) {
                    String[] nums = pattern.substring(4).split("_");
                    return authNofMth(authorList, Integer.parseInt(nums[0]),
                            Integer.parseInt(nums[1]));
                } else if (pattern.matches("auth\\d+")) {
                    // authN. First N chars of the first author's last name.
                    int num = Integer.parseInt(pattern.substring(4));
                    return authN(authorList, num);
                } else if (pattern.matches("authors\\d+")) {
                    return nAuthors(authorList, Integer.parseInt(pattern.substring(7)));
                } else {
                    // This "auth" business was a dead end, so just
                    // use it literally:
                    return fieldResolver.apply(FieldFactory.parseField(pattern)).orElse("");
                }
            } else if (pattern.startsWith("ed")) {
                // Gather all markers starting with "ed" here, so we
                // don't have to check all the time.
                String unparsedEditors = fieldResolver.apply(StandardField.EDITOR).orElse("");
                AuthorList editorList = createAuthorList(unparsedEditors);

                switch (pattern) {
                    case "edtr":
                        return firstAuthor(editorList);
                    case "edtrForeIni":
                        return firstAuthorForenameInitials(editorList);
                    case "editors":
                        return allAuthors(editorList);
                    case "editorLast":
                        return lastAuthor(editorList); // Last author's last name
                    case "editorLastForeIni":
                        return lastAuthorForenameInitials(editorList);
                    case "editorIni":
                        return oneAuthorPlusInitials(editorList);
                    case "edtr.edtr.ea":
                        return authAuthEa(editorList);
                    case "edtrshort":
                        return authShort(editorList);
                }

                if (pattern.matches("edtrIni[\\d]+")) {
                    int num = Integer.parseInt(pattern.substring(7));
                    return authIniN(editorList, num);
                } else if (pattern.matches("edtr[\\d]+_[\\d]+")) {
                    String[] nums = pattern.substring(4).split("_");
                    return authNofMth(editorList,
                            Integer.parseInt(nums[0]),
                            Integer.parseInt(nums[1]));
                } else if (pattern.matches("edtr\\d+")) {
                    String fa = firstAuthor(editorList);
                    int num = Integer.parseInt(pattern.substring(4));
                    if (num > fa.length()) {
                        num = fa.length();
                    }
                    return fa.substring(0, num);
                } else {
                    // This "ed" business was a dead end, so just
                    // use it literally:
                    return fieldResolver.apply(FieldFactory.parseField(pattern)).orElse("");
                }
            } else if ("firstpage".equals(pattern)) {
                return firstPage(fieldResolver.apply(StandardField.PAGES).orElse(""));
            } else if ("pageprefix".equals(pattern)) {
                return pagePrefix(fieldResolver.apply(StandardField.PAGES).orElse(""));
            } else if ("lastpage".equals(pattern)) {
                return lastPage(fieldResolver.apply(StandardField.PAGES).orElse(""));
            } else if ("title".equals(pattern)) {
                return camelizeSignificantWordsInTitle(fieldResolver.apply(StandardField.TITLE).orElse(""));
            } else if ("fulltitle".equals(pattern)) {
                return fieldResolver.apply(StandardField.TITLE).orElse("");
            } else if ("shorttitle".equals(pattern)) {
                return getTitleWords(3,
                        removeSmallWords(fieldResolver.apply(StandardField.TITLE).orElse("")));
            } else if ("shorttitleINI".equals(pattern)) {
                return keepLettersAndDigitsOnly(
                        applyModifiers(getTitleWordsWithSpaces(3, fieldResolver.apply(StandardField.TITLE).orElse("")),
                                List.of("abbr"), 0, Function.identity()));
            } else if ("veryshorttitle".equals(pattern)) {
                return getTitleWords(1,
                        removeSmallWords(fieldResolver.apply(StandardField.TITLE).orElse("")));
            } else if (pattern.matches("camel[\\d]+")) {
                int num = Integer.parseInt(pattern.substring(5));
                return getCamelizedTitle_N(fieldResolver.apply(StandardField.TITLE).orElse(""), num);
            } else if ("camel".equals(pattern)) {
                return getCamelizedTitle(fieldResolver.apply(StandardField.TITLE).orElse(""));
            } else if ("shortyear".equals(pattern)) {
                String yearString = fieldResolver.apply(StandardField.YEAR).orElse("");
                if (yearString.isEmpty()) {
                    return yearString;
                    // In press/in preparation/submitted
                } else if (yearString.startsWith("in") || yearString.startsWith("sub")) {
                    return "IP";
                } else if (yearString.length() > 2) {
                    return yearString.substring(yearString.length() - 2);
                } else {
                    return yearString;
                }
            } else if ("entrytype".equals(pattern)) {
                return fieldResolver.apply(InternalField.TYPE_HEADER).orElse("");
            } else if (pattern.matches("keyword\\d+")) {
                // according to LabelPattern.php, it returns keyword number n
                int num = Integer.parseInt(pattern.substring(7));
                KeywordList separatedKeywords = KeywordList.parse(fieldResolver.apply(StandardField.KEYWORDS).orElse(""), keywordDelimiter);
                if (num == 0 || separatedKeywords.size() < num) {
                    return "";
                } else {
                    // num counts from 1 to n, but index in arrayList count from 0 to n-1
                    return separatedKeywords.get(num - 1).toString();
                }
            } else if (pattern.matches("keywords\\d*")) {
                // return all keywords, not separated
                int num;
                if (pattern.length() > 8) {
                    num = Integer.parseInt(pattern.substring(8));
                } else {
                    num = Integer.MAX_VALUE;
                }
                KeywordList separatedKeywords = KeywordList.parse(fieldResolver.apply(StandardField.KEYWORDS).orElse(""), keywordDelimiter);
                StringBuilder sb = new StringBuilder();
                int i = 0;
                for (Keyword keyword : separatedKeywords) {
                    // remove all spaces
                    sb.append(keyword.toString().replaceAll("\\s+", ""));

                    i++;
                    if (i >= num) {
                        break;
                    }
                }
                return sb.toString();
            } else {
                // we haven't seen any special demands
                return fieldResolver.apply(FieldFactory.parseField(pattern)).orElse("");
            }
        } catch (NullPointerException | NumberFormatException ex) {
            LOGGER.debug("Could not expand bracketed expression '{}'", pattern, ex);
            return "";
        }
    }

    /// Parses the provided string to an [AuthorList], which are then formatted by [LatexToUnicodeAdapter].
    /// Afterward, any institutions are formatted into an institution key.
    ///
    /// @param unparsedAuthors a string representation of authors or editors
    /// @return an [AuthorList] consisting of authors and institution keys with resolved latex.
    private static AuthorList createAuthorList(String unparsedAuthors) {
        return AuthorList.parse(unparsedAuthors).getAuthors().stream()
                         .map(author -> {
                             // If the author is an institution, use an institution key instead of the full name
                             String lastName = author.getFamilyName()
                                                     .map(lastPart -> isInstitution(author) ?
                                                                      generateInstitutionKey(lastPart) :
                                                                      LatexToUnicodeAdapter.format(lastPart))
                                                     .orElse(null);
                             return new Author(
                                     author.getGivenName().map(LatexToUnicodeAdapter::format).orElse(null),
                                     author.getGivenNameAbbreviated().map(LatexToUnicodeAdapter::format).orElse(null),
                                     author.getNamePrefix().map(LatexToUnicodeAdapter::format).orElse(null),
                                     lastName,
                                     author.getNameSuffix().map(LatexToUnicodeAdapter::format).orElse(null));
                         })
                         .collect(AuthorList.collect());
    }

    /// Checks if an author is an institution which can get a citation key from [#generateInstitutionKey(String)].
    ///
    /// @param author the checked author
    /// @return true if only the last name is present and it contains at least one whitespace character.
    private static boolean isInstitution(Author author) {
        return author.getGivenName().isEmpty() && author.getGivenNameAbbreviated().isEmpty() && author.getNameSuffix().isEmpty()
                && author.getNamePrefix().isEmpty() && author.getFamilyName().isPresent()
                && WHITESPACE.matcher(author.getFamilyName().get()).find();
    }

    /// Applies modifiers to a label generated based on a field marker.
    ///
    /// @param label                The generated label.
    /// @param parts                String array containing the modifiers.
    /// @param offset               The number of initial items in the modifiers array to skip.
    /// @param expandBracketContent a function to expand the content in the parentheses.
    /// @return The modified label.
    static String applyModifiers(final String label, final List<String> parts, final int offset, Function<String, String> expandBracketContent) {
        String resultingLabel = label;
        for (int j = offset; j < parts.size(); j++) {
            String modifier = parts.get(j);

            if ("abbr".equals(modifier)) {
                // Abbreviate - that is,
                StringBuilder abbreviateSB = new StringBuilder();
                String[] words = resultingLabel.replaceAll("[\\{\\}']", "")
                                               .split("[\\(\\) \r\n\"]");
                for (String word : words) {
                    if (!word.isEmpty()) {
                        abbreviateSB.append(word.charAt(0));
                    }
                }
                resultingLabel = abbreviateSB.toString();
            } else if (NormalizeNamesFormatter.KEY.equals(modifier)) {
                resultingLabel = AuthorList.parse(resultingLabel).getAsLastFirstNamesWithAnd(false);
            } else {
                Optional<Formatter> formatter = Formatters.getFormatterForModifier(modifier);
                if (formatter.isPresent()) {
                    resultingLabel = formatter.get().format(resultingLabel);
                } else if (!modifier.isEmpty() && (modifier.length() >= 2) && (modifier.charAt(0) == '(') && modifier.endsWith(")")) {
                    // Alternate text modifier in parentheses. Should be inserted if the label is empty
                    if (label.isEmpty() && (modifier.length() > 2)) {
                        resultingLabel = expandBrackets(modifier.substring(1, modifier.length() - 1), expandBracketContent);
                    }
                } else {
                    LOGGER.warn("Key generator warning: unknown modifier '{}'.", modifier);
                }
            }
        }

        return resultingLabel;
    }

    /// Determines "number" words out of the "title" field in the given BibTeX entry
    public static String getTitleWords(int number, String title) {
        return getTitleWordsWithSpaces(number, title);
    }

    /// Removes any '-', unnecessary whitespace and latex commands formatting
    private static String formatTitle(String title) {
        String ss = new RemoveLatexCommandsFormatter().format(title);
        StringBuilder stringBuilder = new StringBuilder();
        StringBuilder current;
        int piv = 0;

        while (piv < ss.length()) {
            current = new StringBuilder();
            // Get the next word:
            while ((piv < ss.length()) && !Character.isWhitespace(ss.charAt(piv))
                    && (ss.charAt(piv) != '-')) {
                current.append(ss.charAt(piv));
                piv++;
            }
            piv++;
            // Check if it is ok:
            String word = current.toString().trim();
            if (word.isEmpty()) {
                continue;
            }

            // If we get here, the word was accepted.
            if (!stringBuilder.isEmpty()) {
                stringBuilder.append(' ');
            }
            stringBuilder.append(word);
        }

        return stringBuilder.toString();
    }

    /// Capitalises and concatenates the words out of the "title" field in the given BibTeX entry
    public static String getCamelizedTitle(String title) {
        return keepLettersAndDigitsOnly(camelizeTitle(title));
    }

    private static String camelizeTitle(String title) {
        StringBuilder stringBuilder = new StringBuilder();
        String formattedTitle = formatTitle(title);

        try (Scanner titleScanner = new Scanner(formattedTitle)) {
            while (titleScanner.hasNext()) {
                String word = titleScanner.next();

                // Camelize the word
                word = word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1);

                if (!stringBuilder.isEmpty()) {
                    stringBuilder.append(' ');
                }
                stringBuilder.append(word);
            }
        }

        return stringBuilder.toString();
    }

    /// Capitalises and concatenates the words out of the "title" field in the given BibTeX entry, to a maximum of N words.
    public static String getCamelizedTitle_N(String title, int number) {
        return keepLettersAndDigitsOnly(camelizeTitle_N(title, number));
    }

    private static String camelizeTitle_N(String title, int number) {
        StringBuilder stringBuilder = new StringBuilder();
        String formattedTitle = formatTitle(title);

        try (Scanner titleScanner = new Scanner(formattedTitle)) {
            while (titleScanner.hasNext()) {
                String word = titleScanner.next();

                // Camelize the word
                word = word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1);

                if (!stringBuilder.isEmpty()) {
                    stringBuilder.append(' ');
                }
                stringBuilder.append(word);
            }
        }

        String camelString = stringBuilder.toString();

        return getSomeWords(number, camelString);
    }

    /// Capitalises the significant words of the "title" field in the given BibTeX entry
    public static String camelizeSignificantWordsInTitle(String title) {
        StringJoiner stringJoiner = new StringJoiner(" ");
        String formattedTitle = formatTitle(title);

        try (Scanner titleScanner = new Scanner(formattedTitle)) {
            while (titleScanner.hasNext()) {
                String word = titleScanner.next();

                // Camelize the word if it is significant
                boolean camelize = !Word.SMALLER_WORDS.contains(word.toLowerCase(Locale.ROOT));

                // We want to capitalize significant words and the first word of the title
                if (camelize || (stringJoiner.length() == 0)) {
                    word = word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1);
                } else {
                    word = word.substring(0, 1).toLowerCase(Locale.ROOT) + word.substring(1);
                }

                stringJoiner.add(word);
            }
        }

        return stringJoiner.toString();
    }

    public static String removeSmallWords(String title) {
        String formattedTitle = formatTitle(title);

        try (Scanner titleScanner = new Scanner(formattedTitle)) {
            return titleScanner.tokens()
                               .filter(Predicate.not(
                                       Word::isSmallerWord))
                               .collect(Collectors.joining(" "));
        }
    }

    private static String getTitleWordsWithSpaces(int number, String title) {
        String formattedTitle = formatTitle(title);

        return getSomeWords(number, formattedTitle);
    }

    private static String getSomeWords(int number, String string) {
        try (Scanner titleScanner = new Scanner(string)) {
            return titleScanner.tokens()
                               .limit(number)
                               .collect(Collectors.joining(" "));
        }
    }

    private static String keepLettersAndDigitsOnly(String in) {
        return in.codePoints()
                 .filter(Character::isLetterOrDigit)
                 .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                 .toString();
    }

    /// Gets the last name of the first author/editor
    ///
    /// @param authorList an [AuthorList]
    /// @return the surname of an author/editor or the von part if no lastname is present or ""  if no author was found or both firstname+lastname are empty
    /// This method is guaranteed to never return null.
    private static String firstAuthor(AuthorList authorList) {
        return authorList.getAuthors().stream()
                         .findFirst()
                         .flatMap(author -> author.getFamilyName().isPresent() ? author.getFamilyName() : author.getNamePrefix())
                         .orElse("");
    }

    /// Gets the first name initials of the first author/editor
    ///
    /// @param authorList an [AuthorList]
    /// @return the first name initial of an author/editor or "" if no author was found This method is guaranteed to
    /// never return null.
    private static String firstAuthorForenameInitials(AuthorList authorList) {
        return authorList.getAuthors().stream()
                         .findFirst()
                         .flatMap(Author::getGivenNameAbbreviated)
                         .map(s -> s.substring(0, 1))
                         .orElse("");
    }

    /// Gets the von part and the last name of the first author/editor. No spaces are returned.
    ///
    /// @param authorList an [AuthorList]
    /// @return the von part and surname of an author/editor or "" if no author was found. This method is guaranteed to
    /// never return null.
    private static String firstAuthorVonAndLast(AuthorList authorList) {
        return authorList.isEmpty() ? "" :
               authorList.getAuthor(0).getNamePrefixAndFamilyName().replace(" ", "");
    }

    /// Gets the last name of the last author/editor
    ///
    /// @param authorList an [AuthorList]
    /// @return the surname of an author/editor
    @VisibleForTesting
    static String lastAuthor(AuthorList authorList) {
        if (authorList.isEmpty()) {
            return "";
        }
        return authorList.getAuthors().get(authorList.getNumberOfAuthors() - 1).getFamilyName().orElse("");
    }

    /// Gets the forename initials of the last author/editor
    ///
    /// @param authorList an [AuthorList]
    /// @return the forename initial of an author/editor or "" if no author was found This method is guaranteed to never
    /// return null.
    private static String lastAuthorForenameInitials(AuthorList authorList) {
        if (authorList.isEmpty()) {
            return "";
        }
        return authorList.getAuthor(authorList.getNumberOfAuthors() - 1).getGivenNameAbbreviated().map(s -> s.substring(0, 1))
                         .orElse("");
    }

    /// Gets the last name of all authors/editors.
    /// Pattern `[authors]`.
    ///
    /// `and others` is converted to `EtAl`
    ///
    /// @param authorList an [AuthorList]
    /// @return the surname of all authors/editors
    static String allAuthors(AuthorList authorList) {
        return joinAuthorsOnLastName(authorList, authorList.getNumberOfAuthors(), "", "EtAl");
    }

    /// Returns the authors according to the BibTeX-alpha-Style
    ///
    /// @param authorList an [AuthorList]
    /// @return the initials of all authors' names
    public static String authorsAlpha(AuthorList authorList) {
        if (authorList.getNumberOfAuthors() == 0) {
            return "";
        }

        StringBuilder alphaStyle = new StringBuilder();
        int maxAuthors;
        final boolean maxAuthorsExceeded;
        if (authorList.getNumberOfAuthors() <= MAX_ALPHA_AUTHORS) {
            maxAuthors = authorList.getNumberOfAuthors();
            maxAuthorsExceeded = false;
        } else {
            maxAuthors = MAX_ALPHA_AUTHORS - 1;
            maxAuthorsExceeded = true;
        }

        if (authorList.getNumberOfAuthors() == 1) {
            String[] firstAuthor = authorList.getAuthor(0).getNamePrefixAndFamilyName()
                                             .replaceAll("\\s+", " ").trim().split(" ");
            // take first letter of any "prefixes" (e.g. van der Aalst -> vd)
            for (int j = 0; j < (firstAuthor.length - 1); j++) {
                alphaStyle.append(firstAuthor[j], 0, 1);
            }
            // append last part of last name completely
            alphaStyle.append(firstAuthor[firstAuthor.length - 1], 0,
                    Math.min(3, firstAuthor[firstAuthor.length - 1].length()));
        } else {
            boolean andOthersPresent = authorList.getAuthor(maxAuthors - 1).equals(Author.OTHERS);
            if (andOthersPresent) {
                maxAuthors--;
            }
            List<String> vonAndLastNames = authorList.getAuthors().stream()
                                                     .limit(maxAuthors)
                                                     .map(Author::getNamePrefixAndFamilyName)
                                                     .toList();
            for (String vonAndLast : vonAndLastNames) {
                // replace all whitespaces by " "
                // split the lastname at " "
                String[] nameParts = vonAndLast.replaceAll("\\s+", " ").trim().split(" ");
                for (String part : nameParts) {
                    // use first character of each part of lastname
                    alphaStyle.append(part, 0, 1);
                }
            }
            if (andOthersPresent || maxAuthorsExceeded) {
                alphaStyle.append("+");
            }
        }
        return alphaStyle.toString();
    }

    /// Returns the authors according to the <a href="https://github.com/michel-kraemer/citeproc-java">BibTeX LNI template</a>
    /// Examples: <a href="https://github.com/gi-ev/biblatex-lni/blob/main/basic-test-en.tex">Examples from the template</a>
    /// Also see discussion at the <a href="https://github.com/JabRef/jabref/pull/11614">pull request that introduced this</a>.
    ///
    /// @param authorList an [AuthorList]
    /// @return the initials of all authors' names
    public static String authorsAlphaLNI(AuthorList authorList) {
        StringBuilder alphaStyle = new StringBuilder();
        int numberOfAuthors = authorList.getNumberOfAuthors();
        boolean andOthersPresent = numberOfAuthors > 1 &&
                authorList.getAuthor(numberOfAuthors - 1).equals(Author.OTHERS);

        if (numberOfAuthors == 1 || andOthersPresent) {
            // Single author or "and others" case
            String lastName = authorList.getAuthor(0).getFamilyName().orElse("");
            String formattedName = ENCLOSING_BRACES_FORMATTER.format(lastName);
            if (!formattedName.equals(lastName)) {
                // Inequality => braces were removed, indicating an organization
                alphaStyle.append(getOrganizationInitials(formattedName));
            } else {
                alphaStyle.append(lastName, 0, Math.min(2, lastName.length()));
            }
        } else {
            int maxAuthors = Math.min(numberOfAuthors, MAX_ALPHA_AUTHORS);
            for (int i = 0; i < maxAuthors; i++) {
                String lastName = authorList.getAuthor(i).getFamilyName().orElse("");
                alphaStyle.append(lastName, 0, 1);
                if (alphaStyle.length() >= 4) {
                    // Stop after 4 authors
                    break;
                }
            }
        }
        return alphaStyle.toString();
    }

    private static String getOrganizationInitials(String orgName) {
        StringBuilder initials = new StringBuilder();
        for (String part : orgName.split("\\s+")) {
            if (!part.isEmpty() && Character.isUpperCase(part.charAt(0))) {
                initials.append(part.charAt(0));
            }
        }
        return initials.toString();
    }

    /// Creates a string with all last names separated by a `delimiter`. If the number of authors are larger than
    /// `maxAuthors`, replace all excess authors with `suffix`.
    ///
    /// @param authorList the list of authors
    /// @param maxAuthors the maximum number of authors in the string
    /// @param delimiter  delimiter separating the last names of the authors
    /// @param suffix     to replace excess authors with. Also used to replace `and others`.
    /// @return a string consisting of authors' last names separated by a `delimiter` and with any authors excess of
    /// `maxAuthors` replaced with `suffix`
    public static String joinAuthorsOnLastName(AuthorList authorList, int maxAuthors, String delimiter, final String suffix) {
        final String finalSuffix = authorList.getNumberOfAuthors() > maxAuthors ? suffix : "";
        return authorList.getAuthors().stream()
                         .map(author -> {
                             if (author.equals(Author.OTHERS)) {
                                 if (suffix.startsWith(delimiter)) {
                                     return Optional.of(suffix.substring(delimiter.length()));
                                 } else {
                                     return Optional.of(suffix);
                                 }
                             } else {
                                 return author.getFamilyName();
                             }
                         })
                         .flatMap(Optional::stream)
                         .limit(maxAuthors)
                         .collect(Collectors.joining(delimiter, "", finalSuffix));
    }

    /// Gets the surnames of the first N authors and appends EtAl if there are more than N authors
    ///
    /// @param authorList an [AuthorList]
    /// @param n          the number of desired authors
    /// @return Gets the surnames of the first N authors and appends EtAl if there are more than N authors
    private static String nAuthors(AuthorList authorList, int n) {
        return joinAuthorsOnLastName(authorList, n, "", "EtAl");
    }

    /// Gets the first part of the last name of the first author/editor, and appends the last name initial of the
    /// remaining authors/editors. Maximum 5 characters
    ///
    /// @param authorList an [AuthorList]
    /// @return the surname of all authors/editors
    static String oneAuthorPlusInitials(AuthorList authorList) {
        if (authorList.isEmpty()) {
            return "";
        }

        StringBuilder authorSB = new StringBuilder();
        // authNofMth start index at 1 instead of 0
        authorSB.append(authNofMth(authorList, CHARS_OF_FIRST, 1));
        for (int i = 2; i <= authorList.getNumberOfAuthors(); i++) {
            authorSB.append(authNofMth(authorList, 1, i));
        }
        return authorSB.toString();
    }

    static String authAuthEa(AuthorList authorList) {
        return joinAuthorsOnLastName(authorList, 2, ".", ".ea");
    }

    /// auth.etal, authEtAl, ... format
    static String authEtal(AuthorList authorList, String delim, String append) {
        if (authorList.isEmpty()) {
            return "";
        }
        if ((authorList.getNumberOfAuthors() <= 2)
                && ((authorList.getNumberOfAuthors() == 1) || !authorList.getAuthor(1).equals(Author.OTHERS))) {
            // in case 1 or two authors, just name them
            // exception: If the second author is "and others", then do the appendix handling (in the other branch)
            return joinAuthorsOnLastName(authorList, 2, delim, "");
        } else {
            return authorList.getAuthor(0).getFamilyName().orElse("") + append;
        }
    }

    /// The first N characters of the Mth author's or editor's last name. M starts counting from 1.
    /// In case the Mth author is [Author#OTHERS], `+` is returned.
    private static String authNofMth(AuthorList authorList, int n, int m) {
        // have m counting from 0
        int mminusone = m - 1;

        if ((authorList.getNumberOfAuthors() <= mminusone) || (n < 0) || (mminusone < 0)) {
            return "";
        }

        Author lastAuthor = authorList.getAuthor(mminusone);
        if (lastAuthor.equals(Author.OTHERS)) {
            return "+";
        }
        // Normalize the family name the same way citation keys are cleaned (e.g., ö -> oe)
        // before truncating, so that [authN] yields N characters of the final key form.
        String lastName = lastAuthor.getFamilyName()
                                    .map(name -> CitationKeyGenerator.removeUnwantedCharacters(name, "-`ʹ:!;?^$"))
                                    .orElse("");
        return lastName.length() > n ? lastName.substring(0, n) : lastName;
    }

    /// First N chars of the first author's last name.
    private static String authN(AuthorList authorList, int num) {
        return authNofMth(authorList, num, 1);
    }

    /// authshort format
    static String authShort(AuthorList authorList) {
        StringBuilder author = new StringBuilder();
        final int numberOfAuthors = authorList.getNumberOfAuthors();

        if (numberOfAuthors == 1) {
            author.append(authorList.getAuthor(0).getFamilyName().orElse(""));
        } else if (numberOfAuthors >= 2) {
            for (int i = 0; (i < numberOfAuthors) && (i < 3); i++) {
                author.append(authNofMth(authorList, 1, i + 1));
            }
            if (numberOfAuthors > 3) {
                author.append('+');
            }
        }

        return author.toString();
    }

    /// authIniN format
    ///
    /// @param authorList The authors to format.
    /// @param n          The maximum number of characters this string will be long. A negative number or zero will lead to "" be returned.
    static String authIniN(AuthorList authorList, int n) {
        if ((n <= 0) || authorList.isEmpty()) {
            return "";
        }

        final int numberOfAuthors = authorList.getNumberOfAuthors();
        final boolean lastAuthorIsOthers = authorList.getAuthor(numberOfAuthors - 1).equals(Author.OTHERS);
        if (n >= numberOfAuthors && lastAuthorIsOthers) {
            final int limit = Math.min(n - 1, numberOfAuthors - 1);
            // special handling if the last author is "Others"
            // This gets the single char "+" only
            AuthorList allButOthers = AuthorList.of(
                    authorList.getAuthors()
                              .stream()
                              .limit(limit)
                              .toList());
            return authIniN(allButOthers, n - 1) + "+";
        }

        StringBuilder author = new StringBuilder();

        int charsAll = n / numberOfAuthors;
        for (int i = 0; i < numberOfAuthors; i++) {
            if (i < (n % numberOfAuthors)) {
                author.append(authNofMth(authorList, charsAll + 1, i + 1));
            } else {
                author.append(authNofMth(authorList, charsAll, i + 1));
            }
        }

        if (author.length() <= n) {
            return author.toString();
        } else {
            return author.substring(0, n);
        }
    }

    /// Split the pages field into separate numbers and return the lowest
    ///
    /// @param pages (may not be null) a pages string such as 42--111 or 7,41,73--97, 43+ or iv--xx
    /// @return the first page number or "" if no number is found in the string
    /// @throws NullPointerException if pages is null
    public static String firstPage(String pages) {
        return getPageNumberTokens(pages).stream()
                                         .min(pageTokenComparator())
                                         .orElse("");
    }

    private static List<String> getPageNumberTokens(String pages) {
        Matcher matcher = PAGE_NUMBER_PATTERN.matcher(pages);
        List<String> tokens = new ArrayList<>();
        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        return tokens;
    }

    private static Comparator<String> pageTokenComparator() {
        return Comparator.comparing(token -> {
            if (DIGITS_PATTERN.matcher(token).matches()) {
                return new BigInteger(token);
            }
            return BigInteger.valueOf(romanToInteger(token));
        });
    }

    private static int romanToInteger(String s) {
        String roman = s.toUpperCase();
        int value = 0;
        for (int i = 0; i < roman.length(); i++) {
            int currentValue = romanDigitToInteger(roman.charAt(i));

            if (i + 1 < roman.length()) {
                int nextValue = romanDigitToInteger(roman.charAt(i + 1));
                if (currentValue >= nextValue) {
                    value += currentValue;
                } else {
                    value -= currentValue;
                }
            } else {
                value += currentValue;
            }
        }
        return value;
    }

    private static int romanDigitToInteger(char romanDigit) {
        return switch (romanDigit) {
            case 'I' ->
                    1;
            case 'V' ->
                    5;
            case 'X' ->
                    10;
            case 'L' ->
                    50;
            case 'C' ->
                    100;
            case 'D' ->
                    500;
            case 'M' ->
                    1000;
            default ->
                    throw new NumberFormatException("Not a Roman digit: " + romanDigit);
        };
    }

    /// Return the non-digit prefix of pages
    ///
    /// @param pages (may not be null) a pages string such as 42--111 or 7,41,73--97, 43+ or iv--xx
    /// @return the non-digit prefix of pages (like "L" of L7) or "" if no non-digit prefix is found in the string
    /// @throws NullPointerException if pages is null.
    public static String pagePrefix(String pages) {
        Matcher decimalMatcher = Pattern.compile(PagesChecker.DECIMAL_NUMBER).matcher(pages);
        Matcher romanMatcher = Pattern.compile(PagesChecker.ROMAN_NUMBER).matcher(pages);

        boolean foundDecimal = decimalMatcher.find();
        int decimalStart = foundDecimal ? decimalMatcher.start() : -1; // -1 forces to choose the next roman if exists

        boolean foundRoman = romanMatcher.find();
        int romanStart = foundRoman ? romanMatcher.start() : -1; // -1 forces to choose the next decimal if exists

        if (foundDecimal) {
            if (!foundRoman || decimalStart <= romanStart) {
                return pages.substring(0, decimalStart);
            }

            if (romanMatcher.end() == decimalStart) {
                return pages.substring(0, decimalStart);
            }

            return pages.substring(0, romanStart);
        }

        if (foundRoman) {
            return pages.substring(0, romanStart);
        }
        return "";
    }

    /// Split the pages field into separate numbers and return the highest
    ///
    /// @param pages (may not be null) a pages string such as 42--111 or 7,41,73--97, 43+ or iv--xx
    /// @return the first page number or "" if no number is found in the string
    /// @throws NullPointerException if pages is null.
    public static String lastPage(String pages) {
        List<String> tokens = getPageNumberTokens(pages);

        return tokens.stream()
                     .max(pageTokenComparator().thenComparingInt(tokens::indexOf))
                     .orElse("");
    }

    /// Parse a field marker with modifiers, possibly containing a parenthesised modifier, as well as escaped colons and
    /// parentheses.
    ///
    /// @param arg The argument string.
    /// @return An array of strings representing the parts of the marker
    protected static List<String> parseFieldAndModifiers(String arg) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean escaped = false;
        int inParenthesis = 0;
        for (int i = 0; i < arg.length(); i++) {
            char currentChar = arg.charAt(i);
            if ((currentChar == ':') && !escaped && (inParenthesis == 0)) {
                parts.add(current.toString());
                current = new StringBuilder();
            } else if ((currentChar == '(') && !escaped) {
                inParenthesis++;
                current.append(currentChar);
            } else if ((currentChar == ')') && !escaped && (inParenthesis > 0)) {
                inParenthesis--;
                current.append(currentChar);
            } else if (currentChar == '\\') {
                if (escaped) {
                    escaped = false;
                    // Only : needs to be escaped
                    // " -> regex("...", "...") - escaping should be passed through to the regex parser
                    // : -> :abc:def
                    current.append('\\');
                    current.append('\\');
                } else {
                    escaped = true;
                }
            } else if (escaped) {
                if (currentChar != ':') {
                    // Only : needs to be escaped
                    current.append('\\');
                }
                current.append(currentChar);
                escaped = false;
            } else {
                current.append(currentChar);
            }
        }
        parts.add(current.toString());
        return parts;
    }

    ///
    /// An author or editor may be an institution not a person. In that case the key generator builds very long keys,
    /// e.g.: for &ldquo;The Attributed Graph Grammar System (AGG)&rdquo; -> &ldquo;TheAttributedGraphGrammarSystemAGG&rdquo;.
    ///
    ///
    ///
    /// An institution name should be inside `{}` brackets. If the institution name includes its abbreviation
    /// this abbreviation should be in `{}` brackets. For the previous example the value should look like:
    /// `{The Attributed Graph Grammar System ({AGG})}`.
    ///
    ///
    ///
    /// If an institution includes its abbreviation, i.e. "...({XYZ})", first such abbreviation should be used as the key
    /// value part of such author.
    ///
    ///
    ///
    /// If an institution does not include its abbreviation the key should be generated from its name in the following
    /// way:
    ///
    ///
    ///
    /// The institution value can contain: institution name, part of the institution, address, etc. These values should
    /// be comma separated. Institution name and possible part of the institution should be in the beginning, while
    /// address and secondary information should be in the end.
    ///
    ///
    /// Each part is examined separately:
    /// 1. We remove all tokens of a part which are one of the defined ignore words (the, press), which end with a dot
    ///    (ltd., co., ...) and which first character is lowercase (of, on, di, ...).
    /// 2. We detect the types of the part: university, technology institute,
    ///    department, school, rest
    ///     - University: `"Uni[NameOfTheUniversity]"`
    ///     - Department: If the institution value contains more than one comma separated part, the department will be an
    ///       abbreviation of all words beginning with the uppercase letter except of words:
    ///       `d[ei]p.*`, school, faculty
    ///     - School: same as department
    ///     - Rest: If there are less than 3 tokens in such part than the result
    ///       is a concatenation of those tokens. Otherwise, the result will be built
    ///       from the first letter in each token.
    ///
    /// Parts are concatenated together in the following way:
    ///
    /// - If there is a university part use it otherwise use the rest part.
    /// - If there is a school part append it.
    /// - If there is a department part and it is not same as school part
    /// append it.
    ///
    ///
    /// Rest part is only the first part which do not match any other type. All
    /// other parts (address, ...) are ignored.
    ///
    /// @param content the institution to generate a Bibtex key for
    /// @return the institution key, "" in the case of a failure
    ///
    @VisibleForTesting
    static String generateInstitutionKey(String content) {
        if (content.isBlank()) {
            return "";
        }
        Matcher matcher = INLINE_ABBREVIATION.matcher(content);
        if (matcher.find()) {
            return LatexToUnicodeAdapter.format(matcher.group());
        }

        String result = LatexToUnicodeAdapter.format(content);

        // Special characters can't be allowed past this point because the citation key generator might replace them with multiple mixed-case characters
        result = StringUtil.replaceSpecialCharacters(result);

        String[] institutionNameTokens = result.split(",");

        // Key parts
        String university = null;
        String department = null;
        String school = null;
        String rest = null;

        for (int index = 0; index < institutionNameTokens.length; index++) {
            List<String> tokenParts = getValidInstitutionNameParts(institutionNameTokens[index]);
            EnumSet<Institution> tokenTypes = Institution.findTypes(tokenParts);

            if (tokenTypes.contains(Institution.UNIVERSITY)) {
                StringBuilder universitySB = new StringBuilder();
                // University part looks like: Uni[NameOfTheUniversity]
                universitySB.append("Uni");
                for (String k : tokenParts) {
                    if (!"uni".regionMatches(true, 0, k, 0, 3)) {
                        universitySB.append(k);
                    }
                }
                university = universitySB.toString();
                // If university is detected than the previous part is suggested
                // as department
                if ((index > 0) && (department == null)) {
                    department = institutionNameTokens[index - 1];
                }
            } else if ((tokenTypes.contains(Institution.SCHOOL)
                    || tokenTypes.contains(Institution.DEPARTMENT))
                    && (institutionNameTokens.length > 1)) {
                // School is an abbreviation of all the words beginning with a
                // capital letter excluding: department, school and faculty words.
                StringBuilder schoolSB = new StringBuilder();
                StringBuilder departmentSB = new StringBuilder();
                for (String k : tokenParts) {
                    if (noOtherInstitutionKeyWord(k)) {
                        if (tokenTypes.contains(Institution.SCHOOL)) {
                            schoolSB.append(NOT_CAPITAL_CHARACTER.matcher(k).replaceAll(""));
                        }
                        // Explicitly defined department part is build the same way as school
                        if (tokenTypes.contains(Institution.DEPARTMENT)) {
                            departmentSB.append(NOT_CAPITAL_CHARACTER.matcher(k).replaceAll(""));
                        }
                    }
                }
                if (tokenTypes.contains(Institution.SCHOOL)) {
                    school = schoolSB.toString();
                }
                if (tokenTypes.contains(Institution.DEPARTMENT)) {
                    department = departmentSB.toString();
                }
            } else if (rest == null) {
                // A part not matching university, department nor school
                if (tokenParts.size() >= 3) {
                    // If there are more than 3 parts, only keep the first character of each word
                    final int[] codePoints = tokenParts.stream()
                                                       .filter(Predicate.not(String::isBlank))
                                                       .mapToInt(s -> s.codePointAt(0))
                                                       .toArray();
                    rest = new String(codePoints, 0, codePoints.length);
                } else {
                    rest = String.join("", tokenParts);
                }
            }
        }

        // Putting parts together.
        return (university == null ? Objects.toString(rest, "") : university)
                + (school == null ? "" : school)
                + ((department == null) || (department.equals(school)) ? "" : department);
    }

    /// Helper method for [BracketedPattern#generateInstitutionKey(String)]. Checks that the word is not an
    /// institution keyword and has an uppercase first letter, except univ/tech key word.
    ///
    /// @param word to check
    private static boolean noOtherInstitutionKeyWord(String word) {
        return !DEPARTMENTS.matcher(word).matches()
                && !StandardField.SCHOOL.getName().equalsIgnoreCase(word)
                && !"faculty".equalsIgnoreCase(word)
                && !NOT_CAPITAL_CHARACTER.matcher(word).replaceAll("").isEmpty();
    }

    private static List<String> getValidInstitutionNameParts(String name) {
        List<String> nameParts = new ArrayList<>();
        List<String> ignore = Arrays.asList("press", "the");

        // Cleanup: remove unnecessary words.
        for (String part : name.replaceAll("\\{[A-Z]+}", "").split("[ \\-_]")) {
            if ((!part.isEmpty() // remove empty
                    && !ignore.contains(part.toLowerCase(Locale.ENGLISH)) // remove ignored words
                    && (part.charAt(part.length() - 1) != '.')
                    && Character.isUpperCase(part.charAt(0)))
                    || ((part.length() >= 3) && "uni".equalsIgnoreCase(part.substring(0, 3)))) {
                nameParts.add(part);
            }
        }
        return nameParts;
    }
}
