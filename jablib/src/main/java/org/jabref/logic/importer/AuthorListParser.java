package org.jabref.logic.importer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.entry.Author;
import org.jabref.model.entry.AuthorList;

import org.jspecify.annotations.NonNull;

public class AuthorListParser {

    // Avoid partition where these values are contained
    private final static Set<String> AVOID_TERMS_IN_LOWER_CASE = Set.of(
            "jr", "sr", "jnr", "snr", "von", "zu", "van", "der");

    private static final int TOKEN_GROUP_LENGTH = 4; // number of entries for a token

    // the following are offsets of an entry in a group of entries for one token
    private static final int OFFSET_TOKEN = 0; // String -- token itself;

    private static final int OFFSET_TOKEN_ABBR = 1; // String -- token abbreviation;

    private static final int OFFSET_TOKEN_TERM = 2; // Character -- token terminator (either " " or
    // "-") comma)
    // Constant HashSet containing names of TeX special characters
    private static final Set<String> TEX_NAMES = Set.of(
            "aa", "ae", "l", "o", "oe", "i", "AA", "AE", "L", "O", "OE", "j");

    private static final Pattern STARTS_WITH_CAPITAL_LETTER_DOT_OR_DASH = Pattern.compile("^[A-Z](\\.[ -]| ?-)");

    private static final Pattern MULTIPLE_SPACE_PATTERN = Pattern.compile("\\s{2,}");

    private static final Pattern NEW_LINE_PATTERN = Pattern.compile("\\s*\\n\\s*");

    private static final Pattern ET_AL_SUFFIX = Pattern.compile("[,;\\s]++et\\s++al\\.?+$", Pattern.CASE_INSENSITIVE);

    private static final Pattern COMMA_SEPARATOR = Pattern.compile("\\s*+,\\s*+");

    private static final String EXTENDED_NAME_KEY = "[\\p{L}][\\p{L}\\p{N}_-]*";
    private static final Pattern EXTENDED_NAME_START = Pattern.compile("\\p{javaWhitespace}*\"?" + EXTENDED_NAME_KEY + "\\p{javaWhitespace}*=");
    private static final Pattern EXTENDED_NAME_IN_LIST = Pattern.compile("(?i)(?:^|;|\\p{javaWhitespace}+and\\p{javaWhitespace}+)" + EXTENDED_NAME_START.pattern());
    private static final Pattern EXTENDED_NAME_PART = Pattern.compile("(" + EXTENDED_NAME_KEY + ")\\s*=\\s*(.*)", Pattern.DOTALL);
    private static final Pattern NAME_LIST_OPTION = Pattern.compile(
            "(?i)(nohashothers|nosortothers|useprefix)\\s*=\\s*(true|false|0|1)(?=\\s+and\\s+)");
    private static final Pattern FINAL_OTHERS = Pattern.compile("(?i)\\p{javaWhitespace}*others$");
    private static final Pattern AND_SEPARATOR = Pattern.compile("(?i)and(?=\\p{javaWhitespace}|$)");

    /// the raw bibtex author/editor field
    private String original;
    /// index of the start in original, for example to point to 'abc' in 'abc xyz', tokenStart=2
    private int tokenStart;
    /// index of the end in original, for example to point to 'abc' in 'abc xyz', tokenEnd=5
    private int tokenEnd;
    /// end of token abbreviation (always: tokenStart < tokenAbbrEnd <= tokenEnd), only valid if getToken returns
    /// Token.WORD
    private int tokenAbbrEnd;
    /// either space of dash
    private char tokenTerm;
    /// true if upper-case token, false if lower-case
    private boolean tokenCase;
    private boolean malformedExtendedName;

    /// Builds a new array of strings with stringbuilder. Regarding to the name affixes.
    ///
    /// @return New string with correct separation
    private static StringBuilder buildWithAffix(Collection<Integer> indexArray, List<String> nameList) {
        StringBuilder stringBuilder = new StringBuilder();
        // avoidedTimes needs to be increased by the count of avoided terms for correct odd/even calculation
        int avoidedTimes = 0;
        for (int i = 0; i < nameList.size(); i++) {
            if (indexArray.contains(i)) {
                // We hit a name affix
                stringBuilder.append(nameList.get(i));
                stringBuilder.append(',');
                avoidedTimes++;
            } else {
                stringBuilder.append(nameList.get(i));
                if (((i + avoidedTimes) % 2) == 0) {
                    // Hit separation between last name and firstname --> comma has to be kept
                    stringBuilder.append(',');
                } else {
                    // Hit separation between full names (e.g., Ali Babar, M. and Dingsøyr, T.) --> semicolon has to be used
                    // Will be treated correctly by AuthorList.parse(authors);
                    stringBuilder.append(';');
                }
            }
        }
        return stringBuilder;
    }

    private record SimpleNormalFormResult(String authors, boolean andOthersPresent) {
    }

    public static boolean containsExtendedName(String listOfNames) {
        return listOfNames.indexOf('=') >= 0 && EXTENDED_NAME_IN_LIST.matcher(listOfNames).find();
    }

    private static SimpleNormalFormResult getSimpleNormalForm(String listOfNames, boolean containsExtendedSyntax) {
        if (containsExtendedSyntax) {
            return new SimpleNormalFormResult(listOfNames.strip(), false);
        }
        listOfNames = listOfNames.replace(" -", "-").trim();
        if (!listOfNames.contains(",") && (MULTIPLE_SPACE_PATTERN.matcher(listOfNames).find() || listOfNames.contains("\n"))) {
            listOfNames = NEW_LINE_PATTERN.matcher(listOfNames).replaceAll(" and ");
            listOfNames = MULTIPLE_SPACE_PATTERN.matcher(listOfNames).replaceAll(" and ");
        }

        // Handling of "and others"
        // Remove it from the list; it will be added at the very end of this method as special Author.OTHERS
        final String andOthersSuffix = " and others";
        final boolean andOthersPresent;
        Matcher etAlMatcher = ET_AL_SUFFIX.matcher(listOfNames);
        if (StringUtil.endsWithIgnoreCase(listOfNames, andOthersSuffix)) {
            andOthersPresent = true;
            listOfNames = listOfNames.substring(0, listOfNames.length() - andOthersSuffix.length()).stripTrailing();
        } else if (etAlMatcher.find()) {
            // Typeset bylines ("Smith, Doe, et al.") use "et al." where BibTeX expects "and others"
            andOthersPresent = true;
            listOfNames = listOfNames.substring(0, etAlMatcher.start());
            // "Z. Yao, D. S. Weld, et al.": without the "et al." nothing marks the commas as name separators
            String[] names = COMMA_SEPARATOR.split(listOfNames);
            if (!listOfNames.toUpperCase(Locale.ENGLISH).contains(" AND ")
                    && Arrays.stream(names).allMatch(name -> STARTS_WITH_CAPITAL_LETTER_DOT_OR_DASH.matcher(name).find())) {
                listOfNames = String.join(" and ", names);
            }
        } else {
            andOthersPresent = false;
        }

        return new SimpleNormalFormResult(checkNamesCommaSeparated(listOfNames), andOthersPresent);
    }

    /// Tries to get a simple BibTeX author list of the given string.
    ///
    /// This is an intermediate step in [#parse]. Since parse does not work in all cases,
    /// this method can be used to get more valid BibTeX.
    ///
    /// @return Optional.empty if there was no normalization.
    public static Optional<String> normalizeSimply(String listOfNames) {
        SimpleNormalFormResult simpleNormalForm = getSimpleNormalForm(listOfNames, containsExtendedName(listOfNames));
        String result = simpleNormalForm.authors;
        if (simpleNormalForm.andOthersPresent) {
            result += " and others";
        }
        if (result.equals(listOfNames)) {
            // No changes were done inside the method
            return Optional.empty();
        }
        return Optional.of(result);
    }

    /// Parses the String containing person names and returns a list of person information.
    ///
    /// @param listOfNames the String containing the person names to be parsed
    /// @return a parsed list of persons
    public AuthorList parse(@NonNull String listOfNames) {
        String source = listOfNames;
        boolean containsExtendedSyntax = containsExtendedName(source);
        SimpleNormalFormResult simpleNormalForm = getSimpleNormalForm(listOfNames, containsExtendedSyntax);
        listOfNames = simpleNormalForm.authors;
        boolean andOthersPresent = simpleNormalForm.andOthersPresent;

        // Handle case names in order lastname, firstname and separated by ","
        // E.g., Ali Babar, M., Dingsøyr, T., Lago, P., van der Vliet, H.
        final boolean authorsContainAND = listOfNames.toUpperCase(Locale.ENGLISH).contains(" AND ");
        final boolean authorsContainOpeningBrace = listOfNames.contains("{");
        final boolean authorsContainSemicolon = listOfNames.contains(";");
        final boolean authorsContainTwoOrMoreCommas = (listOfNames.length() - listOfNames.replace(",", "").length()) >= 2;
        if (!authorsContainAND && !authorsContainOpeningBrace && !authorsContainSemicolon && authorsContainTwoOrMoreCommas
                && !containsExtendedSyntax) {
            List<String> arrayNameList = Arrays.asList(listOfNames.split(","));

            // Delete spaces for correct case identification
            arrayNameList.replaceAll(String::trim);

            // Looking for space between pre- and lastname
            boolean spaceInAllParts = arrayNameList.stream().filter(name -> name.contains(" "))
                                                   .count() == arrayNameList.size();

            // We hit the comma name separator case
            // Usually the getAsLastFirstNamesWithAnd method would separate them if pre- and lastname are separated with "and"
            // If not, we check if spaces separate pre- and lastname
            if (spaceInAllParts) {
                listOfNames = listOfNames.replace(",", " and");
            } else {
                // Looking for name affixes to avoid
                // arrayNameList needs to reduce by the count off avoiding terms
                // valuePartsCount holds the count of name parts without the avoided terms

                int valuePartsCount = arrayNameList.size();
                // Holds the index of each term which needs to be avoided
                Collection<Integer> avoidIndex = new HashSet<>();

                for (int i = 0; i < arrayNameList.size(); i++) {
                    if (AVOID_TERMS_IN_LOWER_CASE.contains(arrayNameList.get(i).toLowerCase(Locale.ROOT))) {
                        avoidIndex.add(i);
                        valuePartsCount--;
                    }
                }

                if ((valuePartsCount % 2) == 0) {
                    // We hit the described special case with name affix like Jr
                    listOfNames = buildWithAffix(avoidIndex, arrayNameList).toString();
                }
            }
        }

        // initialization of parser
        original = listOfNames;
        tokenStart = 0;
        tokenEnd = 0;
        malformedExtendedName = false;
        String listOption = "";
        Author.UsePrefix listUsePrefix = Author.UsePrefix.UNSPECIFIED;
        if (containsExtendedSyntax) {
            Matcher option = NAME_LIST_OPTION.matcher(original);
            if (option.lookingAt()) {
                listOption = option.group();
                if ("useprefix".equalsIgnoreCase(option.group(1))) {
                    String value = option.group(2);
                    listUsePrefix = Author.UsePrefix.of("true".equalsIgnoreCase(value) || "1".equals(value));
                }
                tokenEnd = option.end();
                getToken();
            }
        }

        // Parse author by author
        List<Author> authors = new ArrayList<>(5); // 5 seems to be reasonable initial size
        while (tokenStart < original.length()) {
            if (containsExtendedSyntax && EXTENDED_NAME_START.matcher(original).region(tokenEnd, original.length()).lookingAt()) {
                authors.add(getExtendedAuthor());
            } else if (containsExtendedSyntax && !authors.isEmpty()
                    && FINAL_OTHERS.matcher(original).region(tokenEnd, original.length()).matches()) {
                authors.add(Author.OTHERS);
                break;
            } else {
                getAuthor().ifPresent(authors::add);
            }
        }

        if (andOthersPresent) {
            authors.add(Author.OTHERS);
        }

        if (listUsePrefix != Author.UsePrefix.UNSPECIFIED) {
            Author.UsePrefix inheritedPrefix = listUsePrefix;
            authors.replaceAll(author -> author.withListUsePrefix(inheritedPrefix));
        }
        return AuthorList.of(authors, listOption, malformedExtendedName ? Optional.of(source) : Optional.empty());
    }

    private Author getExtendedAuthor() {
        int nameStart = tokenEnd;
        int partStart = nameStart;
        int bracesLevel = 0;
        boolean quoted = false;
        Map<String, String> parts = new HashMap<>();
        Matcher separator = AND_SEPARATOR.matcher(original);
        for (; tokenEnd < original.length(); tokenEnd++) {
            char character = original.charAt(tokenEnd);
            if (character == '\\' && tokenEnd + 1 < original.length()) {
                tokenEnd++;
            } else if (character == '{') {
                bracesLevel++;
            } else if (character == '}') {
                if (bracesLevel == 0) {
                    malformedExtendedName = true;
                } else {
                    bracesLevel--;
                }
            } else if (bracesLevel == 0) {
                if (character == '"') {
                    quoted = !quoted;
                } else if (!quoted) {
                    if (character == ',') {
                        addExtendedNamePart(parts, original.substring(partStart, tokenEnd));
                        partStart = tokenEnd + 1;
                    } else if (character == ';' || ((character == 'a' || character == 'A')
                            && tokenEnd > nameStart && Character.isWhitespace(original.charAt(tokenEnd - 1))
                            && separator.region(tokenEnd, original.length()).lookingAt())) {
                        break;
                    }
                }
            }
        }
        malformedExtendedName |= quoted || bracesLevel != 0;
        addExtendedNamePart(parts, original.substring(partStart, tokenEnd));
        String sourceName = original.substring(nameStart, tokenEnd).strip();
        getToken();

        String given = parts.getOrDefault("given", "");
        String givenAbbreviated = parts.getOrDefault("given-i", "");
        if (givenAbbreviated.isEmpty() && !given.isEmpty()) {
            givenAbbreviated = new AuthorListParser().parse("Placeholder, " + given)
                                                     .getAuthor(0).getGivenNameAbbreviated().orElse("");
        }

        return new Author(given, givenAbbreviated, parts.getOrDefault("prefix", ""),
                parts.getOrDefault("family", ""), parts.getOrDefault("suffix", ""), parts, sourceName);
    }

    private void addExtendedNamePart(Map<String, String> parts, String part) {
        String assignment = part.strip();
        if (assignment.length() >= 2 && assignment.startsWith("\"") && assignment.endsWith("\"")) {
            assignment = assignment.substring(1, assignment.length() - 1);
        }
        Matcher matcher = EXTENDED_NAME_PART.matcher(assignment);
        if (matcher.matches()) {
            String key = matcher.group(1).toLowerCase(Locale.ROOT);
            if (!parts.containsKey(key)) {
                parts.put(key, matcher.group(2).strip());
                return;
            }
        }
        malformedExtendedName = true;
    }

    /// Handle cases names in order Firstname Lastname, separated by `","` and a final `", and "`
    /// E.g, `"I. Podadera, J. M. Carmona, A. Ibarra, and J. Molla"`
    ///
    /// @return the original or patched version of listOfNames
    private static String checkNamesCommaSeparated(String listOfNames) {
        int commandAndPos = listOfNames.lastIndexOf(", and ");
        if (commandAndPos >= 0) {
            String lastContainedName = listOfNames.substring(commandAndPos + ", and ".length());
            Matcher matcher = STARTS_WITH_CAPITAL_LETTER_DOT_OR_DASH.matcher(lastContainedName);
            if (matcher.find()) {
                String namesBeforeAndString = listOfNames.substring(0, commandAndPos);
                String[] namesBeforeAnd = namesBeforeAndString.split(", ");
                if (Arrays.stream(namesBeforeAnd).allMatch(name -> STARTS_WITH_CAPITAL_LETTER_DOT_OR_DASH.matcher(name).find())) {
                    // Format found
                    listOfNames = Arrays.stream(namesBeforeAnd).collect(Collectors.joining(" and ", "", " and " + lastContainedName));
                }
            }
        }
        return listOfNames;
    }

    /// Parses one author name and returns preformatted information.
    ///
    /// @return Preformatted author name; `Optional.empty()` if author name is empty.
    private Optional<Author> getAuthor() {
        List<Object> tokens = new ArrayList<>();
        int vonStart = -1;
        int lastStart = -1;
        int commaFirst = -1;
        int commaSecond = -1;

        // First step: collect tokens in 'tokens' Vector and calculate indices
        boolean continueLoop = true;
        while (continueLoop) {
            Token token = getToken();
            switch (token) {
                case EOF:
                case AND:
                    continueLoop = false;
                    break;
                case COMMA:
                    if (commaFirst < 0) {
                        commaFirst = tokens.size();
                    } else if (commaSecond < 0) {
                        commaSecond = tokens.size();
                    }
                    break;
                case WORD:
                    tokens.add(original.substring(tokenStart, tokenEnd));
                    tokens.add(original.substring(tokenStart, tokenAbbrEnd));
                    tokens.add(tokenTerm);
                    tokens.add(tokenCase);
                    if (commaFirst >= 0) {
                        break;
                    }
                    if (lastStart >= 0) {
                        break;
                    }
                    if (vonStart < 0) {
                        if (!tokenCase) {
                            int previousTermToken = (tokens.size() - TOKEN_GROUP_LENGTH - TOKEN_GROUP_LENGTH) + OFFSET_TOKEN_TERM;
                            if ((previousTermToken >= 0) && tokens.get(previousTermToken).equals('-')) {
                                // We are in a first name which contained a hyphen
                                break;
                            }

                            int thisTermToken = previousTermToken + TOKEN_GROUP_LENGTH;
                            if ((thisTermToken >= 0) && tokens.get(thisTermToken).equals('-')) {
                                // We are in a name which contained a hyphen
                                break;
                            }

                            vonStart = tokens.size() - TOKEN_GROUP_LENGTH;
                            break;
                        }
                    } else if (tokenCase) {
                        lastStart = tokens.size() - TOKEN_GROUP_LENGTH;
                        break;
                    }
                    break;
                default:
                    break;
            }
        }

        // Second step: split name into parts (here: calculate indices of parts in 'tokens' Vector)
        if (tokens.isEmpty()) {
            // no author information
            return Optional.empty();
        }

        // the following negatives indicate absence of the corresponding part
        int firstPartStart = -1;
        int vonPartStart = -1;
        int lastPartStart = -1;
        int jrPartStart = -1;
        int firstPartEnd;
        int vonPartEnd = 0;
        int lastPartEnd = 0;
        int jrPartEnd = 0;
        if (commaFirst < 0) { // no commas
            if (vonStart < 0) { // no 'von part'
                lastPartEnd = tokens.size();
                lastPartStart = tokens.size() - TOKEN_GROUP_LENGTH;
                int index = (tokens.size() - (2 * TOKEN_GROUP_LENGTH)) + OFFSET_TOKEN_TERM;
                if (index > 0) {
                    Character ch = (Character) tokens.get(index);
                    if (ch == '-') {
                        lastPartStart -= TOKEN_GROUP_LENGTH;
                    }
                }
                firstPartEnd = lastPartStart;
                if (firstPartEnd > 0) {
                    firstPartStart = 0;
                }
            } else { // 'von part' is present
                if (lastStart >= 0) {
                    lastPartEnd = tokens.size();
                    lastPartStart = lastStart;
                    vonPartEnd = lastPartStart;
                } else {
                    vonPartEnd = tokens.size();
                }
                vonPartStart = vonStart;
                firstPartEnd = vonPartStart;
                if (firstPartEnd > 0) {
                    firstPartStart = 0;
                }
            }
        } else {
            // commas are present: it affects only 'first part' and 'junior part'
            firstPartEnd = tokens.size();
            if (commaSecond < 0) {
                // one comma
                if (commaFirst < firstPartEnd) {
                    firstPartStart = commaFirst;
                }
            } else {
                // two or more commas
                if (commaSecond < firstPartEnd) {
                    firstPartStart = commaSecond;
                }
                jrPartEnd = commaSecond;
                if (commaFirst < jrPartEnd) {
                    jrPartStart = commaFirst;
                }
            }
            if (vonStart == 0) { // 'von part' is present
                if (lastStart < 0) {
                    vonPartEnd = commaFirst;
                } else {
                    lastPartEnd = commaFirst;
                    lastPartStart = lastStart;
                    vonPartEnd = lastPartStart;
                }
                vonPartStart = 0;
            } else { // no 'von part'
                lastPartEnd = commaFirst;
                if (lastPartEnd > 0) {
                    lastPartStart = 0;
                }
            }
        }

        if ((firstPartStart == -1) && (lastPartStart == -1) && (vonPartStart != -1)) {
            // There is no first or last name, but we have a von part. This is likely
            // to indicate a single-entry name without an initial capital letter, such
            // as "unknown".
            // We make the von part the last name, to facilitate handling by last-name formatters:
            lastPartStart = vonPartStart;
            lastPartEnd = vonPartEnd;
            vonPartStart = -1;
            vonPartEnd = -1;
        }

        // Third step: do actual splitting, construct Author object
        String firstPart = firstPartStart < 0 ? null : concatTokens(tokens, firstPartStart, firstPartEnd, OFFSET_TOKEN, false);
        String firstAbbr = firstPartStart < 0 ? null : concatTokens(tokens, firstPartStart, firstPartEnd, OFFSET_TOKEN_ABBR, true);
        String vonPart = vonPartStart < 0 ? null : concatTokens(tokens, vonPartStart, vonPartEnd, OFFSET_TOKEN, false);
        String lastPart = lastPartStart < 0 ? null : concatTokens(tokens, lastPartStart, lastPartEnd, OFFSET_TOKEN, false);
        String jrPart = jrPartStart < 0 ? null : concatTokens(tokens, jrPartStart, jrPartEnd, OFFSET_TOKEN, false);

        if ((commaFirst < 0) && (firstPart != null) && (lastPart != null) && lastPart.equals(lastPart.toUpperCase(Locale.ROOT)) && (lastPart.length() < 5)
                && (Character.UnicodeScript.of(lastPart.charAt(0)) != Character.UnicodeScript.HAN)) {
            // In case there is NO comma (e.g., Obama B) AND
            // the last part is a small string in complete upper case,
            // we interpret it as initial of the first name
            // This is the case for example in "Smith SH" which we think of as lastname=Smith and firstname=SH
            // The length < 5 constraint should allow for "Smith S.H." as input
            return Optional.of(new Author(lastPart, lastPart, vonPart, firstPart, jrPart));
        } else {
            return Optional.of(new Author(firstPart, firstAbbr, vonPart, lastPart, jrPart));
        }
    }

    /// Concatenates list of tokens from 'tokens' Vector. Tokens are separated by spaces or dashes, depending on stored
    /// in 'tokens'. Callers always ensure that start < end; thus, there exists at least one token to be concatenated.
    ///
    /// @param start    index of the first token to be concatenated in 'tokens' Vector (always divisible by TOKEN_GROUP_LENGTH).
    /// @param end      index of the first token not to be concatenated in 'tokens' Vector (always divisible by TOKEN_GROUP_LENGTH).
    /// @param offset   offset within token group (used to request concatenation of either full tokens or abbreviation).
    /// @param dotAfter `true`` -- add period after each token, `false` do not add.
    /// @return the result of concatenation.
    private String concatTokens(List<Object> tokens, int start, int end, int offset, boolean dotAfter) {
        StringBuilder result = new StringBuilder();
        // Here we always have start < end
        result.append((String) tokens.get(start + offset));
        if (dotAfter) {
            result.append('.');
        }
        int updatedStart = start + TOKEN_GROUP_LENGTH;
        while (updatedStart < end) {
            result.append(tokens.get((updatedStart - TOKEN_GROUP_LENGTH) + OFFSET_TOKEN_TERM));
            result.append((String) tokens.get(updatedStart + offset));
            if (dotAfter) {
                result.append('.');
            }
            updatedStart += TOKEN_GROUP_LENGTH;
        }
        return result.toString();
    }

    /// Parses the next token.
    ///
    /// The string being parsed is stored in global variable `original`, and position which parsing has to
    /// start from is stored in global variable
    /// `token_end`; thus, `token_end` has to be set
    /// to 0 before the first invocation. Procedure updates `token_end`; thus, subsequent invocations do not
    /// require any additional variable settings.
    ///
    /// The type of the token is returned; if it is `Token.WORD`, additional information is given in global
    /// variables `token_start`,
    /// `token_end`, `token_abbr`, `token_term`,
    /// and `token_case`; namely: `original.substring(token_start,token_end)` is the text of the
    /// token, `original.substring(token_start,token_abbr)` is the token abbreviation, `token_term`
    /// contains token terminator (space or dash), and `token_case` is `true`, if token is
    /// upper-case and `false` if token is lower-case.
    ///
    /// @return `Token.EOF` -- no more tokens, `Token.COMMA` --
    /// token is comma, `Token.AND` -- token is the word "and" (or "And", or "aND", etc.) or a semicolon,
    /// `Token.WORD` -- token is a word; additional information is given in global variables
    /// `token_start`, `token_end`,
    /// `token_abbr`, `token_term`, and
    /// `token_case`.
    private Token getToken() {
        tokenStart = tokenEnd;
        while (tokenStart < original.length()) {
            char c = original.charAt(tokenStart);
            if (!((c == '~') || (c == '-') || Character.isWhitespace(c))) {
                break;
            }
            tokenStart++;
        }
        tokenEnd = tokenStart;
        if (tokenStart >= original.length()) {
            return Token.EOF;
        }
        if (original.charAt(tokenStart) == ',') {
            tokenEnd++;
            return Token.COMMA;
        }
        // Semicolon is considered to separate names like "and"
        if (original.charAt(tokenStart) == ';') {
            tokenEnd++;
            return Token.AND;
        }
        tokenAbbrEnd = -1;
        tokenTerm = ' ';
        tokenCase = true;
        int bracesLevel = 0;
        int currentBackslash = -1;
        boolean firstLetterIsFound = false;
        while (tokenEnd < original.length()) {
            char c = original.charAt(tokenEnd);
            if (c == '{') {
                bracesLevel++;
            }

            if (firstLetterIsFound && (tokenAbbrEnd < 0) && ((bracesLevel == 0) || (c == '{'))) {
                tokenAbbrEnd = tokenEnd;
            }
            if ((c == '}') && (bracesLevel > 0)) {
                bracesLevel--;
            }
            if (!firstLetterIsFound && (currentBackslash < 0) && Character.isLetter(c)) {
                if (bracesLevel == 0) {
                    tokenCase = Character.getType(c) != Character.LOWERCASE_LETTER;
                } else {
                    // If this is a particle in braces, always treat it as if it starts with
                    // an upper case letter. Otherwise a name such as "{van den Bergen}, Hans"
                    // will not yield a proper last name:
                    tokenCase = true;
                }
                firstLetterIsFound = true;
            }
            if ((currentBackslash >= 0) && !Character.isLetter(c)) {
                if (!firstLetterIsFound) {
                    String texCmdName = original.substring(currentBackslash + 1, tokenEnd);
                    if (TEX_NAMES.contains(texCmdName)) {
                        tokenCase = Character.isUpperCase(texCmdName.charAt(0));
                        firstLetterIsFound = true;
                    }
                }
                currentBackslash = -1;
            }
            if (c == '\\') {
                currentBackslash = tokenEnd;
            }
            if ((bracesLevel == 0) && ((",;-".indexOf(c) != -1) || Character.isWhitespace(c))) {
                break;
            }
            tokenEnd++;
        }
        if (tokenAbbrEnd < 0) {
            tokenAbbrEnd = tokenEnd;
        }
        if ((tokenEnd < original.length()) && (original.charAt(tokenEnd) == '-')) {
            tokenTerm = '-';
        }
        if ("and".equalsIgnoreCase(original.substring(tokenStart, tokenEnd))) {
            return Token.AND;
        } else {
            return Token.WORD;
        }
    }

    // Token types (returned by getToken procedure)
    private enum Token {
        EOF,
        AND,
        COMMA,
        WORD
    }
}
