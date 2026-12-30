package org.jabref.model.entry;

import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jabref.architecture.AllowedToUseLogic;
import org.jabref.logic.formatter.bibtexfields.RemoveEnclosingBracesFormatter;
import org.jabref.logic.formatter.bibtexfields.RemoveWordEnclosingAndOuterEnclosingBracesFormatter;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.strings.LatexToUnicodeAdapter;

import org.jspecify.annotations.Nullable;

/// This is an immutable class that keeps information regarding single author. It is just a container for the information, with very simple methods to access it.
///
/// Current usage: only methods `getLastOnly`, `getFirstLast`, and `getLastFirst` are used; all other methods are provided for completeness.
@AllowedToUseLogic("because it needs to use formatter")
public class Author {

    /// The BibLaTeX `useprefix` option. Display and sorting treat an unspecified option differently
    /// (see [#includesPrefixInDisplay()] and [#includesPrefixInSorting()]), so it must stay distinguishable from `EXCLUDE`.
    public enum UsePrefix {
        INCLUDE,
        EXCLUDE,
        UNSPECIFIED;

        public static UsePrefix of(boolean usePrefix) {
            return usePrefix ? INCLUDE : EXCLUDE;
        }
    }

    /// Object indicating the `others` author. This is a BibTeX feature mostly rendered in "et al." in LaTeX.
    /// Example: `authors = {Oliver Kopp and others}`. This is then appearing as "Oliver Kopp et al.".
    /// In the context of BibTeX key generation, this is "Kopp+" (`+` for "et al.") and not "KO".
    public static final Author OTHERS = new Author(null, null, null, "others", null);

    public static final RemoveWordEnclosingAndOuterEnclosingBracesFormatter FORMATTER = new RemoveWordEnclosingAndOuterEnclosingBracesFormatter();

    private static final Set<String> EXTENDED_NAME_KEYS = Set.of(
            "family", "family-i", "given", "given-i", "prefix", "prefix-i", "suffix", "suffix-i");

    private static final RemoveEnclosingBracesFormatter ENCLOSING_BRACES_FORMATTER = new RemoveEnclosingBracesFormatter();

    private final @Nullable String givenName;
    private final @Nullable String givenNameWithOriginalPunctuation;
    private final @Nullable String givenNameAbbreviated;
    private final @Nullable String namePrefix;
    private final @Nullable String familyName;
    private final @Nullable String nameSuffix;
    private final Map<String, String> extendedNameParts;
    private final @Nullable String extendedNameSource;
    private final UsePrefix nameUsePrefix;
    private final UsePrefix listUsePrefix;
    private final boolean latexFree;
    private @Nullable Author latexFreeAuthor;

    /// Creates the Author object. If any part of the name is absent, `null` must be passed; otherwise other methods may return erroneous results.
    ///
    /// In case only the last part is passed, enclosing braces are
    ///
    /// @param givenName            the first name of the author (may consist of several tokens, like "Charles Louis Xavier Joseph" in "Charles Louis Xavier Joseph de la Vall{\'e}e Poussin")
    /// @param givenNameAbbreviated the abbreviated first name of the author (may consist of several tokens, like "C. L. X. J." in "Charles Louis Xavier Joseph de la Vall{\'e}e Poussin"). It is a responsibility of the caller to create a reasonable abbreviation of the first name.
    /// @param namePrefix           the von part of the author's name (may consist of several tokens, like "de la" in "Charles Louis Xavier Joseph de la Vall{\'e}e Poussin")
    /// @param familyName           the last name of the author (may consist of several tokens, like "Vall{\'e}e Poussin" in "Charles Louis Xavier Joseph de la Vall{\'e}e Poussin")
    /// @param nameSuffix           the junior part of the author's name (may consist of several tokens, like "Jr. III" in "Smith, Jr. III, John")
    public Author(@Nullable String givenName, @Nullable String givenNameAbbreviated, @Nullable String namePrefix, @Nullable String familyName, @Nullable String nameSuffix) {
        this(givenName, givenNameAbbreviated, namePrefix, familyName, nameSuffix, Map.of());
    }

    /// Retains the original labeled values, including name-level options and explicit initials,
    /// separately from the normalized name parts used for display.
    public Author(@Nullable String givenName, @Nullable String givenNameAbbreviated,
                  @Nullable String namePrefix, @Nullable String familyName, @Nullable String nameSuffix,
                  Map<String, String> extendedNameParts) {
        this(givenName, givenNameAbbreviated, namePrefix, familyName, nameSuffix, extendedNameParts, null);
    }

    public Author(@Nullable String givenName, @Nullable String givenNameAbbreviated,
                  @Nullable String namePrefix, @Nullable String familyName, @Nullable String nameSuffix,
                  Map<String, String> extendedNameParts, @Nullable String extendedNameSource) {
        this(givenName, givenNameAbbreviated, namePrefix, familyName, nameSuffix, extendedNameParts, extendedNameSource, UsePrefix.UNSPECIFIED, false);
    }

    private Author(@Nullable String givenName, @Nullable String givenNameAbbreviated,
                   @Nullable String namePrefix, @Nullable String familyName, @Nullable String nameSuffix,
                   Map<String, String> extendedNameParts, @Nullable String extendedNameSource,
                   UsePrefix listUsePrefix, boolean latexFree) {
        this.extendedNameParts = Map.copyOf(extendedNameParts);
        this.extendedNameSource = extendedNameSource;
        this.nameUsePrefix = extendedNameParts.containsKey("useprefix")
                             ? getExtendedNameValue("useprefix").map(Author::parseUsePrefix).orElse(UsePrefix.UNSPECIFIED)
                             : UsePrefix.UNSPECIFIED;
        this.listUsePrefix = listUsePrefix;
        this.latexFree = latexFree;
        boolean keepBracesAtLastPart = StringUtil.isBlank(givenName) && StringUtil.isBlank(givenNameAbbreviated) && StringUtil.isBlank(namePrefix) && !StringUtil.isBlank(familyName) && StringUtil.isBlank(nameSuffix);

        this.givenNameWithOriginalPunctuation = formatUnlessBlank(givenName);
        this.givenName = addDotIfAbbreviation(givenNameWithOriginalPunctuation);
        this.givenNameAbbreviated = formatUnlessBlank(givenNameAbbreviated);
        this.namePrefix = formatUnlessBlank(namePrefix);
        // We do not remove braces here to keep institutions protected
        // https://github.com/JabRef/jabref/issues/10031
        this.familyName = keepBracesAtLastPart ? familyName : formatUnlessBlank(familyName);
        this.nameSuffix = formatUnlessBlank(nameSuffix);
    }

    private Author(Author author, UsePrefix listUsePrefix) {
        this.givenName = author.givenName;
        this.givenNameWithOriginalPunctuation = author.givenNameWithOriginalPunctuation;
        this.givenNameAbbreviated = author.givenNameAbbreviated;
        this.namePrefix = author.namePrefix;
        this.familyName = author.familyName;
        this.nameSuffix = author.nameSuffix;
        this.extendedNameParts = author.extendedNameParts;
        this.extendedNameSource = author.extendedNameSource;
        this.nameUsePrefix = author.nameUsePrefix;
        this.listUsePrefix = listUsePrefix;
        this.latexFree = author.latexFree;
    }

    /// Applies the list option as a default while preserving the name's original storage representation.
    public Author withListUsePrefix(UsePrefix usePrefix) {
        return equals(OTHERS) ? this : new Author(this, usePrefix);
    }

    private static @Nullable String formatUnlessBlank(@Nullable String namePart) {
        return ((namePart == null) || namePart.isBlank()) ? null : FORMATTER.format(namePart);
    }

    public static @Nullable String addDotIfAbbreviation(@Nullable String name) {
        if ((name == null) || name.isEmpty()) {
            return name;
        }
        // If only one character (uppercase letter), add a dot and return immediately:
        if ((name.length() == 1) && Character.isLetter(name.charAt(0)) &&
                Character.isUpperCase(name.charAt(0))) {
            return name + ".";
        }

        StringBuilder sb = new StringBuilder();
        char lastChar = name.charAt(0);
        for (int i = 0; i < name.length(); i++) {
            if (i > 0) {
                lastChar = name.charAt(i - 1);
            }
            char currentChar = name.charAt(i);
            sb.append(currentChar);

            if (currentChar == '.') {
                // A.A. -> A. A.
                if (((i + 1) < name.length()) && Character.isUpperCase(name.charAt(i + 1))) {
                    sb.append(' ');
                }
            }

            boolean currentIsUppercaseLetter = Character.isLetter(currentChar) && Character.isUpperCase(currentChar);
            if (!currentIsUppercaseLetter) {
                // No uppercase letter, hence nothing to do
                continue;
            }

            boolean lastIsLowercaseLetter = Character.isLetter(lastChar) && Character.isLowerCase(lastChar);
            if (lastIsLowercaseLetter) {
                // previous character was lowercase (probably an acronym like JabRef) -> don't change anything
                continue;
            }

            if ((i + 1) >= name.length()) {
                // Current character is last character in input, so append dot
                sb.append('.');
                continue;
            }

            char nextChar = name.charAt(i + 1);
            if ('-' == nextChar) {
                // A-A -> A.-A.
                sb.append(".");
                continue;
            }
            if ('.' == nextChar) {
                // Dot already there, so nothing to do
                continue;
            }

            // AA -> A. A.
            // Only append ". " if the rest of the 'word' is uppercase
            boolean nextWordIsUppercase = true;
            char furtherChar = Character.MIN_VALUE;
            for (int j = i + 1; j < name.length(); j++) {
                furtherChar = name.charAt(j);
                if (Character.isWhitespace(furtherChar) || (furtherChar == '-') || (furtherChar == '~') || (furtherChar == '.')) {
                    // end of word
                    break;
                }

                boolean furtherIsUppercaseLetter = Character.isLetter(furtherChar) && Character.isUpperCase(furtherChar);
                if (!furtherIsUppercaseLetter) {
                    nextWordIsUppercase = false;
                    break;
                }
            }
            if (nextWordIsUppercase) {
                if (Character.isWhitespace(furtherChar)) {
                    sb.append(".");
                } else {
                    sb.append(". ");
                }
            }
        }

        return sb.toString().trim();
    }

    @Override
    public int hashCode() {
        return Objects.hash(givenNameAbbreviated, givenName, nameSuffix, familyName, namePrefix, extendedNameParts, listUsePrefix);
    }

    /// Compare this object with the given one.
    ///
    /// @return `true` iff the other object is an Author and all fields are `Objects.equals`.
    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }

        if (other instanceof Author that) {
            return Objects.equals(givenName, that.givenName)
                    && Objects.equals(givenNameAbbreviated, that.givenNameAbbreviated)
                    && Objects.equals(namePrefix, that.namePrefix)
                    && Objects.equals(familyName, that.familyName)
                    && Objects.equals(nameSuffix, that.nameSuffix)
                    && extendedNameParts.equals(that.extendedNameParts)
                    && listUsePrefix == that.listUsePrefix;
        }

        return false;
    }

    /// Returns immutable labeled BibLaTeX values; conventional names have no labeled values.
    public Map<String, String> getExtendedNameParts() {
        return extendedNameParts;
    }

    /// Returns the name-level prefix option, falling back to the name-list option.
    public UsePrefix getUsePrefix() {
        return nameUsePrefix != UsePrefix.UNSPECIFIED ? nameUsePrefix : listUsePrefix;
    }

    /// Unspecified keeps JabRef's display convention of showing the prefix.
    public boolean includesPrefixInDisplay() {
        return getUsePrefix() != UsePrefix.EXCLUDE;
    }

    /// Unspecified follows BibLaTeX, which sorts without the prefix.
    public boolean includesPrefixInSorting() {
        return getUsePrefix() == UsePrefix.INCLUDE;
    }

    /// Maps values outside the BibLaTeX boolean vocabulary to `UNSPECIFIED`, keeping them detectable via [#getInvalidUsePrefix()].
    private static UsePrefix parseUsePrefix(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "true",
                 "1" ->
                    UsePrefix.INCLUDE;
            case "false",
                 "0" ->
                    UsePrefix.EXCLUDE;
            default ->
                    UsePrefix.UNSPECIFIED;
        };
    }

    /// Returns the original invalid value so validation can report it without losing source data.
    public Optional<String> getInvalidUsePrefix() {
        return Optional.ofNullable(extendedNameParts.get("useprefix"))
                       .filter(_ -> nameUsePrefix == UsePrefix.UNSPECIFIED);
    }

    /// Returns explicitly supplied initials, without generating initials or changing punctuation.
    public Optional<String> getExplicitGivenNameInitials() {
        return getExtendedNameValue("given-i");
    }

    private Optional<String> getExtendedNameValue(String key) {
        return Optional.ofNullable(extendedNameParts.get(key))
                       .map(String::strip)
                       .map(ENCLOSING_BRACES_FORMATTER::format)
                       .map(String::strip);
    }

    /// Serializes a name without discarding BibLaTeX options, explicit initials or protected values.
    /// Display formatters should continue to use [#getFamilyGiven(boolean)] or [#getGivenFamily(boolean)].
    public String getAsBibtex() {
        return Objects.requireNonNullElseGet(extendedNameSource, this::formatBibtex);
    }

    private String formatBibtex() {
        if (extendedNameParts.isEmpty()) {
            return getConventionalFamilyGiven(false);
        }
        // Keep the standard parts together when there is no source spelling to preserve.
        return extendedNameParts.entrySet().stream()
                                .sorted(Comparator.comparing((Map.Entry<String, String> part) -> !EXTENDED_NAME_KEYS.contains(part.getKey()))
                                                  .thenComparing(Map.Entry::getKey))
                                .map(part -> part.getKey() + "=" + part.getValue())
                                .collect(Collectors.joining(", "));
    }

    /// Returns the first name of the author stored in this object ("First").
    ///
    /// @return first name of the author (may consist of several tokens)
    public Optional<String> getGivenName() {
        return Optional.ofNullable(givenName);
    }

    /// Returns the given name before normalizing punctuation and spacing between initials.
    public Optional<String> getGivenNameWithOriginalPunctuation() {
        return Optional.ofNullable(givenNameWithOriginalPunctuation);
    }

    /// Returns the abbreviated first name of the author stored in this object ("F.").
    ///
    /// @return abbreviated first name of the author (may consist of several tokens)
    public Optional<String> getGivenNameAbbreviated() {
        return Optional.ofNullable(givenNameAbbreviated);
    }

    /// Returns the von part of the author's name stored in this object ("von", "name prefix").
    ///
    /// @return von part of the author's name (may consist of several tokens)
    public Optional<String> getNamePrefix() {
        return Optional.ofNullable(namePrefix);
    }

    /// Returns the last name of the author stored in this object ("Last").
    ///
    /// @return last name of the author (may consist of several tokens)
    public Optional<String> getFamilyName() {
        return Optional.ofNullable(familyName);
    }

    /// Returns the name suffix ("junior") part of the author's name stored in this object ("Jr").
    ///
    /// @return junior part of the author's name (may consist of several tokens) or null if the author does not have a Jr. Part
    public Optional<String> getNameSuffix() {
        return Optional.ofNullable(nameSuffix);
    }

    /// Returns von-part followed by last name ("von Last"). If both fields were specified as `null`, the empty string `""` is returned.
    ///
    /// @return 'von Last'
    public String getNamePrefixAndFamilyName() {
        if (namePrefix == null) {
            return Objects.requireNonNullElse(familyName, "");
        }
        return familyName == null ? namePrefix : namePrefix + ' ' + familyName;
    }

    /// Returns the family-name label for display. Explicit `useprefix=false` excludes the prefix;
    /// absent or invalid options retain the existing prefix-inclusive display convention.
    // [impl->req~ui.names.display-extended~1]
    public String getFamilyNameForDisplay() {
        if (!includesPrefixInDisplay()) {
            return getFamilyName().orElse("");
        }
        return getNamePrefixAndFamilyNameForDisplay();
    }

    /// Returns the family name with its prefix, respecting punctuation that attaches the two parts.
    public String getNamePrefixAndFamilyNameForDisplay() {
        if (extendedNameParts.isEmpty()) {
            return getNamePrefixAndFamilyName();
        }
        String family = getFamilyName().orElse("");
        return getNamePrefix()
                .map(prefix -> prefix + ((family.isEmpty() || prefix.endsWith("'") || prefix.endsWith("’")) ? "" : " ") + family)
                .orElse(family);
    }

    private Optional<String> getGivenNameForDisplay(boolean abbreviated) {
        if (!abbreviated) {
            return getGivenName();
        }
        // A latexFree Author keeps the original metadata for serialization; decode only the display value.
        return getExplicitGivenNameInitials()
                .map(initials -> latexFree ? LatexToUnicodeAdapter.format(initials) : initials)
                .or(this::getGivenNameAbbreviated);
    }

    private static String joinDisplayParts(String... parts) {
        return Stream.of(parts).filter(part -> !part.isEmpty()).collect(Collectors.joining(" "));
    }

    /// Returns the author's name in form 'von Last, Jr., First' with the first name full or abbreviated depending on parameter.
    /// Extended names with `useprefix=false` use 'Last, Jr., First von'; explicit given initials override generated initials.
    ///
    /// @param abbr `true` - abbreviate first name, `false` - do not abbreviate
    /// @return 'von Last, Jr., First' (if `abbr==false`) or 'von Last, Jr., F.' (if `abbr==true`)
    public String getFamilyGiven(boolean abbr) {
        if (!extendedNameParts.isEmpty() || listUsePrefix != UsePrefix.UNSPECIFIED) {
            StringJoiner result = new StringJoiner(", ");
            String family = getFamilyNameForDisplay();
            if (!family.isEmpty()) {
                result.add(family);
            }
            getNameSuffix().ifPresent(result::add);
            String given = getGivenNameForDisplay(abbr).orElse("");
            if (!includesPrefixInDisplay()) {
                given = joinDisplayParts(given, getNamePrefix().orElse(""));
            }
            if (!given.isEmpty()) {
                result.add(given);
            }
            return result.toString();
        }
        return getConventionalFamilyGiven(abbr);
    }

    private String getConventionalFamilyGiven(boolean abbr) {
        StringBuilder res = new StringBuilder(getNamePrefixAndFamilyName());
        getNameSuffix().ifPresent(jr -> res.append(", ").append(jr));
        if (abbr) {
            getGivenNameAbbreviated().ifPresent(firstA -> res.append(", ").append(firstA));
        } else {
            getGivenName().ifPresent(first -> res.append(", ").append(first));
        }
        return res.toString();
    }

    /// Returns the author's name in form 'First von Last, Jr.' with the first name full or abbreviated depending on parameter.
    /// Prefixes remain part of the full name regardless of `useprefix`; explicit given initials override generated initials.
    ///
    /// @param abbr `true` - abbreviate first name, `false` - do not abbreviate
    /// @return 'First von Last, Jr.' (if `abbr==false`) or 'F. von Last, Jr.' (if `abbr==true`)
    public String getGivenFamily(boolean abbr) {
        if (!extendedNameParts.isEmpty()) {
            StringJoiner result = new StringJoiner(", ");
            String name = joinDisplayParts(getGivenNameForDisplay(abbr).orElse(""), getNamePrefixAndFamilyNameForDisplay());
            if (!name.isEmpty()) {
                result.add(name);
            }
            getNameSuffix().ifPresent(result::add);
            return result.toString();
        }
        StringBuilder res = new StringBuilder();
        if (abbr) {
            getGivenNameAbbreviated().map(firstA -> firstA + ' ').ifPresent(res::append);
        } else {
            getGivenName().map(first -> first + ' ').ifPresent(res::append);
        }
        res.append(getNamePrefixAndFamilyName());
        getNameSuffix().ifPresent(jr -> res.append(", ").append(jr));
        return res.toString();
    }

    @Override
    public String toString() {
        return "Author{" + "givenName='" + givenName + '\'' +
                ", givenNameAbbreviated='" + givenNameAbbreviated + '\'' +
                ", namePrefix='" + namePrefix + '\'' +
                ", familyName='" + familyName + '\'' +
                ", nameSuffix='" + nameSuffix + '\'' +
                '}';
    }

    /// Returns the name as "Last, Jr, F." omitting the von-part and removing starting braces.
    ///
    /// @return "Last, Jr, F." as described above or "" if all these parts are empty.
    public String getNameForAlphabetization() {
        StringBuilder res = new StringBuilder();
        if (includesPrefixInSorting()) {
            res.append(getNamePrefixAndFamilyNameForDisplay());
        } else {
            getFamilyName().ifPresent(res::append);
        }
        getNameSuffix().ifPresent(jr -> res.append(", ").append(jr));
        getGivenNameAbbreviated().ifPresent(firstA -> res.append(", ").append(firstA));
        while ((!res.isEmpty()) && (res.charAt(0) == '{')) {
            res.deleteCharAt(0);
        }
        return res.toString();
    }

    /// Returns a LaTeX-free version of this `Author`.
    public Author latexFree() {
        if (latexFree) {
            return this;
        }
        if (latexFreeAuthor == null) {
            String first = getGivenNameWithOriginalPunctuation().map(LatexToUnicodeAdapter::format).orElse(null);
            String givenNameAbbreviated = getGivenNameAbbreviated().map(LatexToUnicodeAdapter::format).orElse(null);
            String von = getNamePrefix().map(LatexToUnicodeAdapter::format).orElse(null);
            String last = getFamilyName().map(LatexToUnicodeAdapter::format).orElse(null);
            String jr = getNameSuffix().map(LatexToUnicodeAdapter::format).orElse(null);
            latexFreeAuthor = new Author(first, givenNameAbbreviated, von, last, jr, extendedNameParts, extendedNameSource, listUsePrefix, true);
        }
        return latexFreeAuthor;
    }
}
