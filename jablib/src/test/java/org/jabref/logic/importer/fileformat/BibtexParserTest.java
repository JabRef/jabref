package org.jabref.logic.importer.fileformat;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import javafx.collections.FXCollections;

import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.citationkeypattern.AbstractCitationKeyPatterns;
import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.logic.citationkeypattern.DatabaseCitationKeyPatterns;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.cleanup.FieldFormatterCleanup;
import org.jabref.logic.cleanup.FieldFormatterCleanupActions;
import org.jabref.logic.exporter.BibDatabaseWriter;
import org.jabref.logic.exporter.BibWriter;
import org.jabref.logic.exporter.SaveConfiguration;
import org.jabref.logic.exporter.SelfContainedSaveConfiguration;
import org.jabref.logic.formatter.bibtexfields.EscapeAmpersandsFormatter;
import org.jabref.logic.formatter.bibtexfields.EscapeDollarSignFormatter;
import org.jabref.logic.formatter.bibtexfields.EscapeUnderscoresFormatter;
import org.jabref.logic.formatter.bibtexfields.LatexCleanupFormatter;
import org.jabref.logic.formatter.bibtexfields.NormalizeMonthFormatter;
import org.jabref.logic.formatter.bibtexfields.NormalizePagesFormatter;
import org.jabref.logic.formatter.casechanger.LowerCaseFormatter;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.ParseException;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.os.OS;
import org.jabref.model.TreeNode;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryType;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.Date;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.Month;
import org.jabref.model.entry.Season;
import org.jabref.model.entry.field.BibField;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldPriority;
import org.jabref.model.entry.field.FieldProperty;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.entry.field.OrFields;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.entry.types.UnknownEntryType;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.RegexKeywordGroup;
import org.jabref.model.groups.TexGroup;
import org.jabref.model.groups.WordKeywordGroup;
import org.jabref.model.metadata.SaveOrder;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/// Tests for reading whole bib files can be found at [org.jabref.logic.importer.fileformat.BibtexImporterTest]
///
/// Tests cannot be executed concurrently, because Localization is used at [BibtexParser#parseAndAddEntry(String)]
@SuppressWarnings("checkstyle:NoMultipleClosingBracesAtEndOfLine")
@ResourceLock("Localization.lang")
class BibtexParserTest {
    private static final String BIB_DESK_ROOT_GROUP_NAME = "BibDeskGroups";
    private ImportFormatPreferences importFormatPreferences;
    private BibtexParser parser;

    @BeforeEach
    void setUp() {
        importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(importFormatPreferences.bibEntryPreferences().getKeywordSeparator()).thenReturn(',');
        parser = new BibtexParser(importFormatPreferences);
    }

    @Test
    void parseWithNullThrowsNullPointerException() {
        Executable toBeTested = () -> parser.parse(null);
        assertThrows(NullPointerException.class, toBeTested);
    }

    @Test
    void fromStringRecognizesEntry() throws ParseException {
        List<BibEntry> result = parser
                .parseEntries("@article{test,author={Ed von Test}}");
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result);
    }

    @Test
    void fromStringReturnsEmptyListFromEmptyString() throws ParseException {
        Collection<BibEntry> parsed = parser.parseEntries("");
        assertEquals(List.of(), parsed);
    }

    @Test
    void fromStringReturnsEmptyListIfNoEntryRecognized() throws ParseException {
        Collection<BibEntry> parsed = parser
                .parseEntries("@@article@@{{{{{{}");
        assertEquals(List.of(), parsed);
    }

    @Test
    void singleFromStringRecognizesEntry() throws ParseException {
        Optional<BibEntry> parsed = BibtexParser.singleFromString(
                """
                        @article{canh05,  author = {Crowston, K. and Annabi, H.},
                          title = {Title A}}
                        """,
                importFormatPreferences);
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("canh05")
                .withField(StandardField.AUTHOR, "Crowston, K. and Annabi, H.")
                .withField(StandardField.TITLE, "Title A");
        assertEquals(Optional.of(expected), parsed);
    }

    @Test
    void singleFromStringRecognizesEntryInMultiple() throws ParseException {
        Optional<BibEntry> parsed = BibtexParser.singleFromString("""
                        @article{canh05, author = {Crowston, K. and Annabi, H.},
                            title = {Title A}}
                        @inProceedings{foo,  author={Norton Bar}}""",
                importFormatPreferences);
        assertTrue(parsed.get().getCitationKey().equals(Optional.of("canh05"))
                || parsed.get().getCitationKey().equals(Optional.of("foo")));
    }

    @Test
    void singleFromStringReturnsEmptyFromEmptyString() throws ParseException {
        Optional<BibEntry> parsed = BibtexParser.singleFromString("", importFormatPreferences);
        assertEquals(Optional.empty(), parsed);
    }

    @Test
    void singleFromStringReturnsEmptyIfNoEntryRecognized() throws ParseException {
        Optional<BibEntry> parsed = BibtexParser.singleFromString("@@article@@{{{{{{}", importFormatPreferences);
        assertEquals(Optional.empty(), parsed);
    }

    @Test
    void parseRecognizesEntry() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author={Ed von Test}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesFieldValuesInQuotationMarks() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author=\"Ed von Test\"}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesEntryOnlyWithKey() throws IOException {
        ParserResult result = parser.parse(Reader.of("@article{test}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesEntryWithWhitespaceAtBeginning() throws IOException {
        ParserResult result = parser
                .parse(Reader.of(" @article{test,author={Ed von Test}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withUserComments(" ")
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesEntryWithWhitespace() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article { test,author={Ed von Test}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesEntryWithNewlines() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article\n{\ntest,author={Ed von Test}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    // [utest->req~import.bibtex.key-leading-whitespace~1]
    @ParameterizedTest
    @ValueSource(strings = {"", " \t", "\n", "\r", "\r\n", "\n\n", "\r\n\r\n"})
    void parseRecognizesCitationKeyAfterLeadingWhitespace(String whitespace) throws IOException {
        ParserResult result = parser.parse(Reader.of("@inproceedings{" + whitespace + "somebody2023,\ntitle={...}\n}"));
        BibEntry expected = new BibEntry(StandardEntryType.InProceedings)
                .withCitationKey("somebody2023")
                .withField(StandardField.TITLE, "...");

        assertEquals(List.of(expected), result.getDatabase().getEntries());
        assertEquals(List.of(), result.warnings());
    }

    // [utest->req~import.bibtex.missing-key-recovery~1]
    @ParameterizedTest
    @MethodSource
    void parsePreservesFirstFieldWhenCitationKeyAndCommaAreMissing(String entry, String warning) throws IOException {
        ParserResult result = parser.parse(Reader.of(entry));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Ed von Test")
                .withField(StandardField.TITLE, "Test");

        assertEquals(List.of(expected), result.getDatabase().getEntries());
        assertEquals(List.of(warning), result.warnings());
    }

    private static Stream<Arguments> parsePreservesFirstFieldWhenCitationKeyAndCommaAreMissing() {
        return Stream.of(
                Arguments.of("@article{author={Ed von Test},title={Test}}", "Line 1: Found entry without citation key."),
                Arguments.of("@article{\nauthor = {Ed von Test},title={Test}}", "Line 2: Found entry without citation key."),
                Arguments.of("@article{\r\ntitle={Test},author={Ed von Test}}", "Line 2: Found entry without citation key."),
                Arguments.of("@article{\n\ntitle\t= {Test},author={Ed von Test}}", "Line 3: Found entry without citation key."),
                Arguments.of("@article{\r\nauthor\r\n= {Ed von Test},title={Test}}", "Line 2: Found entry without citation key."));
    }

    // [utest->req~import.bibtex.missing-key-recovery~1]
    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n"})
    void parseReportsLineForEachMissingCitationKey(String newline) throws IOException {
        String firstEntry = "@article{" + newline + "author" + newline + "={Ed von Test}}";
        String secondEntry = "@article{" + newline + "title={Test}}";
        ParserResult result = parser.parse(Reader.of(firstEntry + newline + secondEntry));

        assertEquals(List.of("Line 2: Found entry without citation key.", "Line 5: Found entry without citation key."), result.warnings().stream().sorted().toList());
        assertEquals(List.of(
                new BibEntry(StandardEntryType.Article).withField(StandardField.AUTHOR, "Ed von Test"),
                new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "Test")), result.getDatabase().getEntries());
    }

    // [utest->req~import.bibtex.missing-key-recovery~1]
    @Test
    void parsePreservesFirstFieldWithWhitespaceAtLookaheadLimit() throws IOException {
        ParserResult result = parser.parse(Reader.of("@article{\nauthor" + " ".repeat(1024) + "={Ed von Test},title={Test}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Ed von Test")
                .withField(StandardField.TITLE, "Test");

        assertEquals(List.of(expected), result.getDatabase().getEntries());
        assertEquals(List.of("Line 2: Found entry without citation key."), result.warnings());
    }

    // [utest->req~import.bibtex.missing-key-recovery~1]
    @ParameterizedTest
    @ValueSource(strings = {" ", "\t", "\r\n", "\n \t"})
    void parsePreservesFirstFieldWithWhitespaceBeyondLookaheadLimit(String whitespace) throws IOException {
        String entry = "@article{\nauthor" + whitespace.repeat(1025) + "={Ed von Test},title={Test}}";
        String followingEntry = "@article{next,title={Next entry}}";
        ParserResult result = parser.parse(Reader.of(entry + followingEntry));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Ed von Test")
                .withField(StandardField.TITLE, "Test");
        BibEntry expectedFollowingEntry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("next")
                .withField(StandardField.TITLE, "Next entry");

        assertEquals(List.of(expected, expectedFollowingEntry), result.getDatabase().getEntries());
        assertEquals(entry, result.getDatabase().getEntries().getFirst().getParsedSerialization());
        assertEquals(followingEntry, result.getDatabase().getEntries().get(1).getParsedSerialization());
        assertEquals(List.of("Line 2: Found entry without citation key."), result.warnings());
    }

    // [utest->req~import.bibtex.missing-key-recovery~1]
    @ParameterizedTest
    @CsvSource({"2047, 0", "2048, 0", "8192, 0", "2048, 4096"})
    void parsePreservesLongFirstFieldWhenCitationKeyAndCommaAreMissing(int fieldNameLength, int whitespaceLength) throws IOException {
        String fieldName = "x".repeat(fieldNameLength);
        String entry = "@article{\n" + fieldName + " ".repeat(whitespaceLength) + "={Value},title={Test}}";
        ParserResult result = parser.parse(Reader.of(entry));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withField(new UnknownField(fieldName), "Value")
                .withField(StandardField.TITLE, "Test");

        assertEquals(List.of(expected), result.getDatabase().getEntries());
        assertEquals(entry, result.getDatabase().getEntries().getFirst().getParsedSerialization());
        assertEquals(new ParserResult.Range(2, 1, 2, fieldNameLength + whitespaceLength + 9),
                result.getFieldRange(result.getDatabase().getEntries().getFirst(), new UnknownField(fieldName)));
        assertEquals(List.of("Line 2: Found entry without citation key."), result.warnings());
    }

    // [utest->req~import.bibtex.missing-key-recovery~1]
    @ParameterizedTest
    @ValueSource(strings = {
            "@article{\nauthor={Ed von Test},title={Test}}",
            "@article{,\nauthor={Ed von Test},title={Test}}"
    })
    void parseUsesWholeEntryRangeWhenCitationKeyIsMissing(String entry) throws IOException {
        ParserResult result = parser.parse(Reader.of(entry));
        BibEntry parsedEntry = result.getDatabase().getEntries().getFirst();

        assertEquals(Set.of(StandardField.AUTHOR, StandardField.TITLE), result.getFieldRanges().getOrDefault(parsedEntry, Map.of()).keySet());
        assertEquals(result.getArticleRanges().get(parsedEntry), result.getCompleteEntryIndicator(parsedEntry));
        assertEquals(result.getArticleRanges().get(parsedEntry), result.getFieldRange(parsedEntry, InternalField.KEY_FIELD));
        assertEquals(1, result.getCompleteEntryIndicator(parsedEntry).startLine());
    }

    // [utest->req~import.bibtex.missing-key-recovery~1]
    @ParameterizedTest
    @ValueSource(strings = {"@article{\n}", "@article{,\n}", "@article(\n)", "@article(\r\n)", "@article(\n\n)", "@article()"})
    void parseUsesWholeEntryRangeWhenCitationKeyAndFieldsAreMissing(String entry) throws IOException {
        ParserResult result = parser.parse(Reader.of(entry));

        assertEquals(List.of(new BibEntry(StandardEntryType.Article)), result.getDatabase().getEntries());
        BibEntry parsedEntry = result.getDatabase().getEntries().getFirst();
        assertEquals(entry, parsedEntry.getParsedSerialization());
        assertEquals(result.getArticleRanges().get(parsedEntry), result.getFieldRange(parsedEntry, InternalField.KEY_FIELD));
        assertEquals(1, result.getFieldRange(parsedEntry, InternalField.KEY_FIELD).startLine());
        assertEquals(List.of(), result.warnings());
    }

    // [utest->req~import.bibtex.key-leading-whitespace~1]
    @Test
    void parseStoresCitationKeyRangeAfterLeadingWhitespace() throws IOException {
        ParserResult result = parser.parse(Reader.of("@article{\nkey,title={Test}}"));
        BibEntry parsedEntry = result.getDatabase().getEntries().getFirst();

        assertEquals(new ParserResult.Range(2, 1, 2, 4), result.getFieldRange(parsedEntry, InternalField.KEY_FIELD));
        assertEquals(new ParserResult.Range(2, 0, 2, 4), result.getCompleteEntryIndicator(parsedEntry));
        assertEquals(List.of(), result.warnings());
    }

    @Test
    void parseRecognizesEntryWithUnknownType() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@unknown{test,author={Ed von Test}}"));
        BibEntry expected = new BibEntry(new UnknownEntryType("unknown"))
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesEntryWithVeryLongType() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@thisIsALongStringToTestMaybeItIsToLongWhoKnowsNOTme{test,author={Ed von Test}}"));
        BibEntry expected = new BibEntry(new UnknownEntryType("thisisalongstringtotestmaybeitistolongwhoknowsnotme"))
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesEntryInParenthesis() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article(test,author={Ed von Test})"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    // [utest->req~import.bibtex.missing-key-recovery~1]
    @ParameterizedTest
    @ValueSource(strings = {"", "key", "Smith(2000)", "Smith((2000))"})
    void parseRecognizesParenthesizedEntryBeforeFollowingEntry(String key) throws IOException {
        ParserResult result = parser.parse(Reader.of("@article(\n" + key + ")\n@article{following,title={Control}}"));

        assertEquals(List.of(
                        new BibEntry(StandardEntryType.Article).withCitationKey(key),
                        new BibEntry(StandardEntryType.Article).withCitationKey("following").withField(StandardField.TITLE, "Control")),
                result.getDatabase().getEntries());
        assertEquals(List.of(), result.warnings());
    }

    // [utest->req~import.bibtex.citation-key-parentheses~1]
    @ParameterizedTest
    @ValueSource(strings = {"key)", "key(with)parentheses"})
    void parsePreservesParenthesesInBracedCitationKeys(String key) throws IOException {
        ParserResult result = parser.parse(Reader.of("@article{" + key + ",title={Test}}"));

        assertEquals(List.of(new BibEntry(StandardEntryType.Article).withCitationKey(key).withField(StandardField.TITLE, "Test")),
                result.getDatabase().getEntries());
        assertEquals(List.of(), result.warnings());
    }

    // [utest->req~import.bibtex.citation-key-parentheses~1]
    @ParameterizedTest
    @ValueSource(strings = {"Smith(2000)", "Smith((2000))"})
    void parsePreservesParenthesesInParenthesizedCitationKeys(String key) throws IOException {
        String entry = "@article(" + key + ", title={x})";
        ParserResult result = parser.parse(Reader.of(entry));

        assertEquals(List.of(new BibEntry(StandardEntryType.Article).withCitationKey(key).withField(StandardField.TITLE, "x")),
                result.getDatabase().getEntries());
        assertEquals(entry, result.getDatabase().getEntries().getFirst().getParsedSerialization());
        assertEquals(List.of(), result.warnings());
    }

    // [utest->req~import.bibtex.citation-key-parentheses~1]
    @Test
    void parsePreservesFollowingEntryAfterParenthesizedCitationKey() throws IOException {
        String entry = "@article(Smith(2000), title={x})\n";
        String followingEntry = "@article{following,title={Control}}";
        ParserResult result = parser.parse(Reader.of(entry + followingEntry));

        assertEquals(List.of(
                        new BibEntry(StandardEntryType.Article).withCitationKey("Smith(2000)").withField(StandardField.TITLE, "x"),
                        new BibEntry(StandardEntryType.Article).withCitationKey("following").withField(StandardField.TITLE, "Control")),
                result.getDatabase().getEntries());
        assertEquals(entry, result.getDatabase().getEntries().getFirst().getParsedSerialization());
        assertEquals(followingEntry, result.getDatabase().getEntries().get(1).getParsedSerialization());
        assertEquals("", result.getDatabase().getEntries().get(1).getUserComments());
        assertEquals(List.of(), result.warnings());
    }

    // [utest->req~import.bibtex.key-missing-comma~1]
    @ParameterizedTest
    @MethodSource
    void parseRecognizesCitationKeyWhenCommaIsMissing(String entry, int keyLine) throws IOException {
        ParserResult result = parser.parse(Reader.of(entry));

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("key")
                .withField(StandardField.TITLE, "x");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
        assertEquals(entry, result.getDatabase().getEntries().getFirst().getParsedSerialization());
        assertEquals(List.of("Line " + keyLine + ": Found corrupted citation key key (comma missing)."), result.warnings());
    }

    private static Stream<Arguments> parseRecognizesCitationKeyWhenCommaIsMissing() {
        return Stream.of(
                Arguments.of("@article{key title = {x}}", 1),
                Arguments.of("@article{key title={x}}", 1),
                Arguments.of("@article{key\n title = {x}}", 1),
                Arguments.of("@article{key\ntitle={x}}", 1),
                Arguments.of("@article{key\r\n  title = {x}}", 1),
                Arguments.of("@article{key \t title\n = {x}}", 1),
                Arguments.of("@article{\nkey title = {x}}", 2),
                Arguments.of("@article(key title = {x})", 1));
    }

    // [utest->req~import.bibtex.key-missing-comma~1]
    @Test
    void parseKeepsFollowingEntryIntactAfterMissingComma() throws IOException {
        String entry = "@article{key title = {x}}\n";
        String followingEntry = "@article{next, title = {y}}";

        ParserResult result = parser.parse(Reader.of(entry + followingEntry));

        assertEquals(entry, result.getDatabase().getEntries().getFirst().getParsedSerialization());
        assertEquals(followingEntry, result.getDatabase().getEntries().get(1).getParsedSerialization());
        assertEquals(List.of("Line 1: Found corrupted citation key key (comma missing)."), result.warnings());
    }

    // [utest->req~import.bibtex.key-missing-comma~1]
    @ParameterizedTest
    @MethodSource
    void parseEndsCitationKeyRangeBeforeSeparatorWhenCommaIsMissing(String entry) throws IOException {
        ParserResult result = parser.parse(Reader.of(entry));

        BibEntry parsedEntry = result.getDatabase().getEntries().getFirst();
        assertEquals(new ParserResult.Range(1, 10, 1, 13), result.getFieldRange(parsedEntry, InternalField.KEY_FIELD));
    }

    private static Stream<Arguments> parseEndsCitationKeyRangeBeforeSeparatorWhenCommaIsMissing() {
        return Stream.of(
                Arguments.of("@article{key title = {x}}"),
                Arguments.of("@article{key\n title = {x}}"),
                Arguments.of("@article{key\r\n title = {x}}"));
    }

    @Test
    void parseRecognizesEntryWithBigNumbers() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @article{canh05,isbn = 1234567890123456789,
                isbn2 = {1234567890123456789},
                small = 1234,
                }"""));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("canh05")
                .withField(StandardField.ISBN, "1234567890123456789")
                .withField(new UnknownField("isbn2"), "1234567890123456789")
                .withField(new UnknownField("small"), "1234");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesCitationKeyWithSpecialCharacters() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{te_st:with-special(characters),author={Ed von Test}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("te_st:with-special(characters)")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesEntryWhereLastFieldIsFinishedWithComma() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author={Ed von Test},}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesEntryWithAtInField() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author={Ed von T@st}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withField(InternalField.KEY_FIELD, "test")
                .withField(StandardField.AUTHOR, "Ed von T@st");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesEntryPrecedingComment() throws IOException {
        String comment = "@Comment{@article{myarticle,}" + OS.NEWLINE
                + "@inproceedings{blabla, title={the proceedings of bl@bl@}; }" + OS.NEWLINE + "}" + OS.NEWLINE;
        String entryWithComment = comment + "@article{test,author={Ed von T@st}}";
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withField(InternalField.KEY_FIELD, "test")
                .withField(StandardField.AUTHOR, "Ed von T@st");
        expected.setCommentsBeforeEntry(comment);

        ParserResult result = parser.parse(Reader.of(entryWithComment));
        List<BibEntry> parsed = result.getDatabase().getEntries();

        assertEquals(List.of(expected), parsed);
        assertEquals(expected.getUserComments(), parsed.getFirst().getUserComments());
    }

    @Test
    void parseRecognizesMultipleEntries() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("""
                        @article{canh05,  author = {Crowston, K. and Annabi, H.},
                          title = {Title A}}
                        @inProceedings{foo,  author={Norton Bar}}"""));
        List<BibEntry> expected = List.of(
                new BibEntry(StandardEntryType.Article)
                        .withCitationKey("canh05")
                        .withField(StandardField.AUTHOR, "Crowston, K. and Annabi, H.")
                        .withField(StandardField.TITLE, "Title A"),
                new BibEntry(StandardEntryType.InProceedings)
                        .withCitationKey("foo")
                        .withField(StandardField.AUTHOR, "Norton Bar"));
        assertEquals(expected, result.getDatabase().getEntries());
    }

    @Test
    void parseSetsParsedSerialization() throws IOException {
        String firstEntry = "@article{canh05," + "  author = {Crowston, K. and Annabi, H.}," + OS.NEWLINE
                + "  title = {Title A}}" + OS.NEWLINE;
        String secondEntry = "@inProceedings{foo," + "  author={Norton Bar}}";
        List<BibEntry> parsedEntries = parser.parse(Reader.of(firstEntry + secondEntry))
                                             .getDatabase().getEntries();
        assertEquals(firstEntry, parsedEntries.getFirst().getParsedSerialization());
        assertEquals(secondEntry, parsedEntries.get(1).getParsedSerialization());
    }

    @Test
    void parseRecognizesMultipleEntriesOnSameLine() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{canh05}" + "@inProceedings{foo}"));
        List<BibEntry> expected = List.of(
                new BibEntry(StandardEntryType.Article)
                        .withCitationKey("canh05"),
                new BibEntry(StandardEntryType.InProceedings)
                        .withCitationKey("foo"));
        assertEquals(expected, result.getDatabase().getEntries());
    }

    @Test
    void parseCombinesMultipleAuthorFields() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@article{test,author={Ed von Test},author={Second Author},author={Third Author}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test and Second Author and Third Author");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseCombinesMultipleEditorFields() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@article{test,editor={Ed von Test},editor={Second Author},editor={Third Author}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.EDITOR, "Ed von Test and Second Author and Third Author");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseCombinesMultipleKeywordsFields() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@article{test,Keywords={Test},Keywords={Second Keyword},Keywords={Third Keyword}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.KEYWORDS, "Test, Second Keyword, Third Keyword");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesHeaderButIgnoresEncoding() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                This file was created with JabRef 2.1 beta 2.
                Encoding: Cp1252

                @INPROCEEDINGS{CroAnnHow05,
                  author = {Crowston, K. and Annabi, H. and Howison, J. and Masango, C.},
                  title = {Effective work practices for floss development: A model and propositions},
                  booktitle = {Hawaii International Conference On System Sciences (HICSS)},
                  year = {2005},
                  owner = {oezbek},
                  timestamp = {2006.05.29},
                  url = {http://james.howison.name/publications.html}
                }))"""));

        Collection<BibEntry> parsed = result.getDatabase().getEntries();
        BibEntry entry = parsed.iterator().next();

        assertEquals(Optional.empty(), result.getMetaData().getEncoding());
        assertEquals(1, parsed.size());
        assertEquals(StandardEntryType.InProceedings, entry.getType());
        assertEquals(8, entry.getFields().size());
        assertEquals(Optional.of("CroAnnHow05"), entry.getCitationKey());
        assertEquals(Optional.of("Crowston, K. and Annabi, H. and Howison, J. and Masango, C."), entry.getField(StandardField.AUTHOR));
        assertEquals(Optional.of("Effective work practices for floss development: A model and propositions"),
                entry.getField(StandardField.TITLE));
        assertEquals(Optional.of("Hawaii International Conference On System Sciences (HICSS)"),
                entry.getField(StandardField.BOOKTITLE));
        assertEquals(Optional.of("2005"), entry.getField(StandardField.YEAR));
        assertEquals(Optional.of("oezbek"), entry.getField(StandardField.OWNER));
        assertEquals(Optional.of("2006.05.29"), entry.getField(StandardField.TIMESTAMP));
        assertEquals(Optional.of("http://james.howison.name/publications.html"), entry.getField(StandardField.URL));
    }

    @Test
    void parseRecognizesFormattedEntry() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("""
                        @INPROCEEDINGS{CroAnnHow05,
                          author = {Crowston, K. and Annabi, H. and Howison, J. and Masango, C.},
                          title = {Effective work practices for floss development: A model and propositions},
                          booktitle = {Hawaii International Conference On System Sciences (HICSS)},
                          year = {2005},
                          owner = {oezbek},
                          timestamp = {2006.05.29},
                          url = {http://james.howison.name/publications.html}
                        }))"""));

        BibEntry expected = new BibEntry(StandardEntryType.InProceedings)
                .withCitationKey("CroAnnHow05")
                .withField(StandardField.AUTHOR, "Crowston, K. and Annabi, H. and Howison, J. and Masango, C.")
                .withField(StandardField.TITLE, "Effective work practices for floss development: A model and propositions")
                .withField(StandardField.BOOKTITLE, "Hawaii International Conference On System Sciences (HICSS)")
                .withField(StandardField.YEAR, "2005")
                .withField(StandardField.OWNER, "oezbek")
                .withField(StandardField.TIMESTAMP, "2006.05.29")
                .withField(StandardField.URL, "http://james.howison.name/publications.html");

        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesNumbersWithoutBracketsOrQuotationMarks() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,year = 2005}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.YEAR, "2005");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesUppercaseFields() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,AUTHOR={Ed von Test}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesAbsoluteFile() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,file = {D:\\Documents\\literature\\Tansel-PRL2006.pdf}}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.FILE, "D:\\Documents\\literature\\Tansel-PRL2006.pdf");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesFinalSlashAsSlash() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("""
                        @misc{,
                          test = {wired\\},
                        }
                        """));
        assertEquals(
                List.of(new BibEntry()
                        .withField(new UnknownField("test"), "wired\\")),
                result.getDatabase().getEntries()
        );
    }

    /// JabRef's heuristics is not able to parse this special case.
    @Test
    void parseFailsWithFinalSlashAsSlashWhenSingleLine() throws IOException {
        ParserResult parserResult = parser.parse(Reader.of("@misc{, test = {wired\\}}"));
        // In case JabRef was more relaxed, `assertFalse` would be provided here.
        assertTrue(parserResult.hasWarnings());
    }

    @Test
    void parseRecognizesDateFieldWithConcatenation() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,date = {1-4~} # nov}"));
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.DATE, "1-4~#nov#");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseReturnsEmptyListIfNoEntryRecognized() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("""
                          author = {Crowston, K. and Annabi, H. and Howison, J. and Masango, C.},
                          title = {Effective work practices for floss development: A model and propositions},
                          booktitle = {Hawaii International Conference On System Sciences (HICSS)},
                          year = {2005},
                          owner = {oezbek},
                          timestamp = {2006.05.29},
                          url = {http://james.howison.name/publications.html}
                        }))"""));
        assertTrue(result.hasWarnings());
        assertEquals(List.of(), result.getDatabase().getEntries());
    }

    @Test
    void parseReturnsEmptyListIfNoEntryExistent() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("""
                        This was created with JabRef 2.1 beta 2.
                        Encoding: Cp1252
                        """));
        assertEquals(List.of(), result.getDatabase().getEntries());
    }

    // [utest->req~import.bibtex.digit-leading-string-names~1]
    @Test
    void warnsAboutDigitLeadingStringNamesWhilePreservingLibraryContents() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @string{2024edition = "Invalid name"}
                @misc{sample, title = 2024edition, note = {Issue #2024edition#}, year = 2024}
                """));

        assertEquals(List.of("BibTeX string name '2024edition' cannot start with a digit", "Undefined BibTeX string '2024edition'"),
                result.warnings().stream().sorted().toList());
        BibDatabase database = result.getDatabase();
        assertEquals("Invalid name", database.getStringByName("2024edition").orElseThrow().getContent());
        BibEntry entry = database.getEntries().getFirst();
        assertEquals(Optional.of("2024edition"), entry.getField(StandardField.TITLE));
        assertEquals(Optional.of("Issue #2024edition#"), entry.getField(StandardField.NOTE));
        assertEquals(Optional.of("2024"), entry.getField(StandardField.YEAR));
    }

    @Test
    void acceptsNumericStringValuesAndNonAsciiDigitPrefixes() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @string{edition2024 = "2024"}
                @string{２０２４edition = "Unicode macro"}
                @misc{sample, title = edition2024 # { } # ２０２４edition}
                """));

        assertEquals(List.of(), result.warnings());
        BibDatabase database = result.getDatabase();
        String title = database.getEntries().getFirst().getField(StandardField.TITLE).orElseThrow();
        assertEquals("2024 Unicode macro", database.resolveForStrings(title));
    }

    @Test
    void parseNotWarnsAboutEntryWithoutCitationKey() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{,author={Ed von Test}}"));
        assertFalse(result.hasWarnings());
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Ed von Test");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseIgnoresAndWarnsAboutEntryWithUnmatchedOpenBracket() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author={author missing bracket}"));
        assertTrue(result.hasWarnings());
        assertEquals(List.of(), result.getDatabase().getEntries());
    }

    @Test
    void parseIgnoresAndWarnsAboutEntryWithUnclosedFieldBraceFollowedByFurtherFields() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @Article{Centeno2022,
                author={Centeno, Eduarda Gervini Zampieri and Moreni, Giulia and Vriend, Chris and Douw, Linda and Santos,
                Fernando Antônio Nóbrega,
                title={A hands-on tutorial on network and topological neuroscience},
                journaltitle={Brain Structure and Function},
                date={2022-04-01},
                volume={227},
                number={3},
                pages={741--762},
                abstract={The brain is an extraordinarily complex system.},
                issn={1863-2661},
                doi={10.1007/s00429-021-02435-0},
                }
                """));

        assertEquals(List.of(), result.getDatabase().getEntries());
        assertEquals(List.of("Error occurred when parsing entry: 'Error in line 14: EOF in mid-string'. \n\nJabRef skipped the entry."),
                result.warnings());
    }

    @Test
    void parseContinuesAfterEntryWithUnmatchedOpenBracket() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @article{broken,
                  title = {accuracy of multilingual models by 3 to 15{{\\%}.
                }
                @article{valid,
                  title = {Valid entry}
                }
                """));

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("valid")
                .withField(StandardField.TITLE, "Valid entry");

        assertTrue(result.hasWarnings());
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseContinuesAfterUnmatchedOpenBracketWithIndentedEntryAndSeparateDelimiter() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @article{broken,
                  title = {accuracy of multilingual models by 3 to 15{{\\%}.
                }
                    @article
                    {valid,
                      title = {Valid entry}
                    }
                """));

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("valid")
                .withField(StandardField.TITLE, "Valid entry");

        assertTrue(result.hasWarnings());
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRetainsLineLeadingBibtexLikeTextInBracedField() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @article{test,
                  title = {prefix
                @foo{bar}
                suffix}
                }
                """));

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.TITLE, """
                        prefix
                        @foo{bar}
                        suffix""");

        assertFalse(result.hasWarnings());
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseAddsEscapedOpenBracketToFieldValue() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,review={escaped \\{ bracket}}"));
        assertFalse(result.hasWarnings());

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.REVIEW, "escaped \\{ bracket");
        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseAddsEscapedClosingBracketToFieldValue() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,review={escaped \\} bracket}}"));

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.REVIEW, "escaped \\} bracket");

        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseIgnoresAndWarnsAboutEntryWithUnmatchedOpenBracketInQuotationMarks() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author=\"author {missing bracket\"}"));

        Collection<BibEntry> parsed = result.getDatabase().getEntries();

        assertEquals(0, parsed.size());
        assertTrue(result.hasWarnings());
    }

    @Test
    void parseMovesArbitraryContentAfterEntryToEpilog() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author={author bracket }}}"));

        Collection<BibEntry> parsed = result.getDatabase().getEntries();

        assertEquals(1, parsed.size(), "Size should be one, but was " + parsed.size());
        assertEquals("}", result.getDatabase().getEpilog(), "Epilog should be preserved");
    }

    @Test
    void parseWarnsAboutUnmatchedContentInEntryWithoutComma() throws IOException {
        ParserResult result = parser.parse(Reader.of("@article{test,author={author bracket } too much}"));

        List<BibEntry> entries = result.getDatabase().getEntries();

        assertEquals(Optional.of("author bracket #too##much#"), entries.getFirst().getField(StandardField.AUTHOR));
    }

    @Test
    void parseWarnsAboutUnmatchedContentInEntry() throws IOException {
        ParserResult result = parser.parse(Reader.of("@article{test,author={author bracket }, too much}"));

        List<BibEntry> entries = result.getDatabase().getEntries();

        assertTrue(result.hasWarnings(), "There should be warnings");
        assertEquals(0, entries.size(), "Size should be zero, but was " + entries.size());
    }

    @Test
    void parseAcceptsEntryWithAtSymbolInBrackets() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author={author @ good}}"));

        List<BibEntry> entries = result.getDatabase().getEntries();

        assertEquals(1, entries.size());
        assertEquals(Optional.of("author @ good"), entries.getFirst().getField(StandardField.AUTHOR));
    }

    @Test
    void parseRecognizesEntryWithAtSymbolInQuotationMarks() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author=\"author @ good\"}"));

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "author @ good");

        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesFieldsWithBracketsEnclosedInQuotationMarks() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author=\"Test {Ed {von} Test}\"}"));

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Test {Ed {von} Test}");

        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesFieldsWithEscapedQuotationMarks() throws IOException {
        // Quotes in fields of the form key = "value" have to be escaped by putting them into braces
        ParserResult result = parser
                .parse(Reader.of("@article{test,author=\"Test {\" Test}\"}"));

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Test {\" Test}");

        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseRecognizesFieldsWithQuotationMarksInBrackets() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,title=\"Comments on {\"}Filenames and Fonts{\"}\"}"));

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.TITLE, "Comments on {\"}Filenames and Fonts{\"}");

        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void parseIgnoresAndWarnsAboutEntryWithFieldsThatAreNotSeparatedByComma() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author={Ed von Test} year=2005}"));

        assertEquals(List.of(), result.getDatabase().getEntries());
        assertTrue(result.hasWarnings());
    }

    @Test
    void parseIgnoresAndWarnsAboutCorruptedEntryButRecognizeOthers() throws IOException {
        ParserResult result = parser.parse(
                Reader.of(
                        "@article{test,author={author missing bracket}" + "@article{test,author={Ed von Test}}"));

        Collection<BibEntry> parsed = result.getDatabase().getEntries();
        BibEntry entry = parsed.iterator().next();

        assertEquals(1, parsed.size());
        assertEquals(StandardEntryType.Article, entry.getType());
        assertEquals(Optional.of("test"), entry.getCitationKey());
        assertEquals(2, entry.getFields().size());
        assertEquals(Optional.of("Ed von Test"), entry.getField(StandardField.AUTHOR));
        assertTrue(result.hasWarnings());
    }

    @Test
    void parseRecognizesMonthFieldsWithFollowingComma() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author={Ed von Test},month={8,}},"));

        Collection<BibEntry> parsed = result.getDatabase().getEntries();
        BibEntry entry = parsed.iterator().next();

        assertEquals(1, parsed.size());
        assertEquals(StandardEntryType.Article, entry.getType());
        assertEquals(Optional.of("test"), entry.getCitationKey());
        assertEquals(3, entry.getFields().size());
        assertEquals(Optional.of("Ed von Test"), entry.getField(StandardField.AUTHOR));
        assertEquals(Optional.of("8,"), entry.getField(StandardField.MONTH));
    }

    @Test
    void parseRecognizesPreamble() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@preamble{some text and \\latex}"));

        assertEquals(Optional.of("some text and \\latex"), result.getDatabase().getPreamble());
    }

    @Test
    void parseRecognizesUppercasePreamble() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@PREAMBLE{some text and \\latex}"));

        assertEquals(Optional.of("some text and \\latex"), result.getDatabase().getPreamble());
    }

    @Test
    void parseRecognizesPreambleWithWhitespace() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@preamble {some text and \\latex}"));

        assertEquals(Optional.of("some text and \\latex"), result.getDatabase().getPreamble());
    }

    @Test
    void parseRecognizesPreambleInParenthesis() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@preamble(some text and \\latex)"));

        assertEquals(Optional.of("some text and \\latex"), result.getDatabase().getPreamble());
    }

    @Test
    void parseRecognizesPreambleWithConcatenation() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@preamble{\"some text\" # \"and \\latex\"}"));

        assertEquals(Optional.of("\"some text\" # \"and \\latex\""), result.getDatabase().getPreamble());
    }

    @Test
    void parseRecognizesString() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@string{bourdieu = {Bourdieu, Pierre}}"));

        BibtexString string = result.getDatabase().getStringValues().iterator().next();

        assertEquals(1, result.getDatabase().getStringCount());
        assertEquals("bourdieu", string.getName());
        assertEquals("Bourdieu, Pierre", string.getContent());
    }

    @Test
    void parseRecognizesStringWithQuotes() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@string{bourdieu = \"Bourdieu, Pierre\"}"));

        BibtexString string = result.getDatabase().getStringValues().iterator().next();

        assertEquals(1, result.getDatabase().getStringCount());
        assertEquals("bourdieu", string.getName());
        assertEquals("Bourdieu, Pierre", string.getContent());
    }

    @Test
    void parseSavesOneNewlineAfterStringInParsedSerialization() throws IOException {
        String string = "@string{bourdieu = {Bourdieu, Pierre}}" + OS.NEWLINE;
        ParserResult result = parser
                .parse(Reader.of(string + OS.NEWLINE + OS.NEWLINE));

        BibtexString parsedString = result.getDatabase().getStringValues().iterator().next();

        assertEquals(1, result.getDatabase().getStringCount());
        assertEquals(string, parsedString.getParsedSerialization());
    }

    @Test
    void parseRecognizesStringWithWhitespace() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@string {bourdieu = {Bourdieu, Pierre}}"));

        BibtexString parsedString = result.getDatabase().getStringValues().iterator().next();

        assertEquals(1, result.getDatabase().getStringCount());
        assertEquals("bourdieu", parsedString.getName());
        assertEquals("Bourdieu, Pierre", parsedString.getContent());
    }

    @Test
    void parseRecognizesStringInParenthesis() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@string(bourdieu = {Bourdieu, Pierre})"));

        BibtexString parsedString = result.getDatabase().getStringValues().iterator().next();

        assertEquals(1, result.getDatabase().getStringCount());
        assertEquals("bourdieu", parsedString.getName());
        assertEquals("Bourdieu, Pierre", parsedString.getContent());
    }

    @Test
    void parseRecognizesMultipleStrings() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@string{bourdieu = {Bourdieu, Pierre}}" + "@string{adieu = {Adieu, Pierre}}"));

        Iterator<BibtexString> iterator = result.getDatabase().getStringValues().iterator();
        BibtexString first = iterator.next();
        BibtexString second = iterator.next();
        // Sort them because we can't be sure about the order
        if ("adieu".equals(first.getName())) {
            BibtexString tmp = first;
            first = second;
            second = tmp;
        }

        assertEquals(2, result.getDatabase().getStringCount());
        assertEquals("bourdieu", first.getName());
        assertEquals("Bourdieu, Pierre", first.getContent());
        assertEquals("adieu", second.getName());
        assertEquals("Adieu, Pierre", second.getContent());
    }

    @Test
    void parseRecognizesStringAndEntry() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@string{bourdieu = {Bourdieu, Pierre}}"
                        + "@book{bourdieu-2002-questions-sociologie, " + "    Address = {Paris}," + "    Author = bourdieu,"
                        + "    Isbn = 2707318256," + "    Publisher = {Minuit}," + "    Title = {Questions de sociologie},"
                        + "    Year = 2002" + "}"));

        BibtexString parsedString = result.getDatabase().getStringValues().iterator().next();
        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(1, result.getDatabase().getStringCount());
        assertEquals("bourdieu", parsedString.getName());
        assertEquals("Bourdieu, Pierre", parsedString.getContent());
        assertEquals(1, parsedEntries.size());
        assertEquals(StandardEntryType.Book, parsedEntry.getType());
        assertEquals(Optional.of("bourdieu-2002-questions-sociologie"), parsedEntry.getCitationKey());
        assertEquals(Optional.of("Paris"), parsedEntry.getField(StandardField.ADDRESS));
        assertEquals(Optional.of("#bourdieu#"), parsedEntry.getField(StandardField.AUTHOR));
        assertEquals(Optional.of("2707318256"), parsedEntry.getField(StandardField.ISBN));
        assertEquals(Optional.of("Minuit"), parsedEntry.getField(StandardField.PUBLISHER));
        assertEquals(Optional.of("Questions de sociologie"), parsedEntry.getField(StandardField.TITLE));
        assertEquals(Optional.of("2002"), parsedEntry.getField(StandardField.YEAR));
    }

    @Test
    void parseWarnsAboutStringsWithSameNameAndOnlyKeepsOne() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@string{bourdieu = {Bourdieu, Pierre}}" + "@string{bourdieu = {Other}}"));

        assertTrue(result.hasWarnings());
        assertEquals(1, result.getDatabase().getStringCount());
    }

    @Test
    void parseIgnoresComments() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@comment{some text and \\latex}"));

        assertEquals(List.of(), result.getDatabase().getEntries());
    }

    // TODO: We should keep @comment if it is the only "thing" in the file
    @Test
    void parseIgnoresUppercaseComments() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@COMMENT{some text and \\latex}"));
        assertFalse(result.hasWarnings()); // FIXME: We silently remove @COMMENT
        assertEquals(List.of(), result.getDatabase().getEntries());
    }

    @Test
    void parseKeepsCommentsAsUserComments() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@comment{some text and \\latex}" + "@article{test,author={Ed von Test}}"));

        assertEquals(List.of(new BibEntry(StandardEntryType.Article)
                        .withCitationKey("test")
                        .withField(StandardField.AUTHOR, "Ed von Test")
                        .withUserComments("@comment{some text and \\latex}")),
                result.getDatabase().getEntries());
    }

    @Test
    void parseIgnoresCommentsAfterEntry() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author={Ed von Test}}" + "@comment{some text and \\latex}"));

        assertEquals(List.of(new BibEntry(StandardEntryType.Article)
                        .withCitationKey("test")
                        .withField(StandardField.AUTHOR, "Ed von Test")),
                result.getDatabase().getEntries());
        assertEquals("@comment{some text and \\latex}", result.getDatabase().getEpilog());
    }

    @Test
    void parseIgnoresText() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("comment{some text and \\latex"));

        assertEquals(0, result.getDatabase().getEntries().size());
    }

    @Test
    void parseIgnoresTextBeforeEntry() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("comment{some text and \\latex" + "@article{test,author={Ed von Test}}"));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(1, parsedEntries.size());
        assertEquals(StandardEntryType.Article, parsedEntry.getType());
        assertEquals(Optional.of("test"), parsedEntry.getCitationKey());
        assertEquals(2, parsedEntry.getFields().size());
        assertEquals(Optional.of("Ed von Test"), parsedEntry.getField(StandardField.AUTHOR));
    }

    @Test
    void parseIgnoresTextAfterEntry() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author={Ed von Test}}" + "comment{some text and \\latex"));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(1, parsedEntries.size());
        assertEquals(StandardEntryType.Article, parsedEntry.getType());
        assertEquals(Optional.of("test"), parsedEntry.getCitationKey());
        assertEquals(2, parsedEntry.getFields().size());
        assertEquals(Optional.of("Ed von Test"), parsedEntry.getField(StandardField.AUTHOR));
    }

    @Test
    void parsKeesNewlines() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,a = {a\nb}}"));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(Optional.of("a\nb"), parsedEntry.getField(new UnknownField("a")));
    }

    @Test
    void parsKeepsMultipleNewlines() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("""
                        @article{test,a = {a

                        b},b = {a
                        \s
                        b},c = {a\s
                        \s
                         b}}"""));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(Optional.of("a\n\nb"), parsedEntry.getField(new UnknownField("a")));
        assertEquals(Optional.of("a\n \nb"), parsedEntry.getField(new UnknownField("b")));
        assertEquals(Optional.of("a \n \n b"), parsedEntry.getField(new UnknownField("c")));
    }

    @Test
    void parseKeepsTabs() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,a = {a\tb}}"));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(Optional.of("a\tb"), parsedEntry.getField(new UnknownField("a")));
    }

    @Test
    void parsKeepsMultipleTabs() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,a = {a\t\tb}," + "b = {a\t \tb}," + "c = {a \t \t b}}"));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(Optional.of("a\t\tb"), parsedEntry.getField(new UnknownField("a")));
        assertEquals(Optional.of("a\t \tb"), parsedEntry.getField(new UnknownField("b")));
        assertEquals(Optional.of("a \t \t b"), parsedEntry.getField(new UnknownField("c")));
    }

    @Test
    void parsePreservesMultipleSpacesInNonWrappableField() throws IOException {
        when(importFormatPreferences.fieldPreferences().getNonWrappableFields()).thenReturn(
                FXCollections.observableArrayList(List.of(StandardField.FILE)));
        BibtexParser parser = new BibtexParser(importFormatPreferences);
        ParserResult result = parser
                .parse(Reader.of("@article{canh05,file = {ups  sala}}"));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(Optional.of("ups  sala"), parsedEntry.getField(StandardField.FILE));
    }

    @Test
    void parsePreservesTabsInAbstractField() throws IOException {
        ParserResult result = parser.parse(Reader.of("@article{canh05,abstract = {ups  \tsala}}"));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(Optional.of("ups  \tsala"), parsedEntry.getField(StandardField.ABSTRACT));
    }

    @Test
    void parsePreservesNewlineInAbstractField() throws IOException {
        ParserResult result = parser.parse(Reader.of("@article{canh05,abstract = {ups \nsala}}"));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(Optional.of("ups \nsala"), parsedEntry.getField(StandardField.ABSTRACT));
    }

    @Test
    void parseHandlesAccentsCorrectly() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@article{test,author = {H'{e}lne Fiaux}}"));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertFalse(result.hasWarnings());
        assertEquals(1, parsedEntries.size());
        assertEquals(StandardEntryType.Article, parsedEntry.getType());
        assertEquals(Optional.of("test"), parsedEntry.getCitationKey());
        assertEquals(Optional.of("H'{e}lne Fiaux"), parsedEntry.getField(StandardField.AUTHOR));
    }

    /// Test for <a href="https://github.com/JabRef/jabref/issues/669">#669</a>
    @Test
    void parsePreambleAndEntryWithoutNewLine() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@preamble{some text and \\latex}@article{test,author = {H'{e}lne Fiaux}}"));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertFalse(result.hasWarnings());
        assertEquals(Optional.of("some text and \\latex"), result.getDatabase().getPreamble());
        assertEquals(1, parsedEntries.size());
        assertEquals(StandardEntryType.Article, parsedEntry.getType());
        assertEquals(Optional.of("test"), parsedEntry.getCitationKey());
        assertEquals(Optional.of("H'{e}lne Fiaux"), parsedEntry.getField(StandardField.AUTHOR));
    }

    @Test
    void parseFileHeaderAndPreambleWithoutNewLine() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("\\% Encoding: US-ASCII@preamble{some text and \\latex}"));

        assertFalse(result.hasWarnings());
        assertEquals(Optional.of("some text and \\latex"), result.getDatabase().getPreamble());
    }

    @Test
    void parseSavesEntryInParsedSerialization() throws IOException {
        String testEntry = "@article{test,author={Ed von Test}}";
        ParserResult result = parser.parse(Reader.of(testEntry));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(1, parsedEntries.size());
        assertEquals(testEntry, parsedEntry.getParsedSerialization());
    }

    @Test
    void parseSavesOneNewlineAfterEntryInParsedSerialization() throws IOException {
        String testEntry = "@article{test,author={Ed von Test}}";
        ParserResult result = parser
                .parse(Reader.of(testEntry + OS.NEWLINE + OS.NEWLINE));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(1, parsedEntries.size());
        assertEquals(testEntry + OS.NEWLINE, parsedEntry.getParsedSerialization());
    }

    @Test
    void parseSavesAllButOneNewlinesBeforeEntryInParsedSerialization() throws IOException {
        String testEntry = "@article{test,author={Ed von Test}}";
        ParserResult result = parser
                .parse(Reader.of(OS.NEWLINE + OS.NEWLINE + OS.NEWLINE + testEntry));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(1, parsedEntries.size());
        // The first newline is removed, because JabRef interprets that always as block separator
        assertEquals(OS.NEWLINE + OS.NEWLINE + testEntry, parsedEntry.getParsedSerialization());
    }

    @Test
    void parseRemovesEncodingLineAndSeparatorInParsedSerialization() throws IOException {
        String testEntry = "@article{test,author={Ed von Test}}";
        ParserResult result = parser.parse(
                Reader.of(SaveConfiguration.ENCODING_PREFIX + OS.NEWLINE + OS.NEWLINE + OS.NEWLINE + testEntry));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(1, parsedEntries.size());
        // First two newlines are removed because of removal of "Encoding"
        // Third newline removed because of block functionality
        assertEquals(testEntry, parsedEntry.getParsedSerialization());
    }

    @Test
    void parseSavesNewlinesBetweenEntriesInParsedSerialization() throws IOException {
        String testEntryOne = "@article{test1,author={Ed von Test}}";
        String testEntryTwo = "@article{test2,author={Ed von Test}}";
        ParserResult result = parser
                .parse(Reader.of(testEntryOne + OS.NEWLINE + OS.NEWLINE + OS.NEWLINE + testEntryTwo));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        Iterator<BibEntry> iterator = parsedEntries.iterator();
        BibEntry first = iterator.next();
        BibEntry second = iterator.next();
        // Sort them because we can't be sure about the order
        if (first.getCitationKey().equals(Optional.of("test2"))) {
            BibEntry tmp = first;
            first = second;
            second = tmp;
        }

        assertEquals(2, parsedEntries.size());
        assertEquals(testEntryOne + OS.NEWLINE, first.getParsedSerialization());
        // one newline is removed, because it is written by JabRef's block functionality
        assertEquals(OS.NEWLINE + testEntryTwo, second.getParsedSerialization());
    }

    @Test
    void parseIgnoresWhitespaceInEpilogue() throws IOException {
        ParserResult result = parser.parse(Reader.of("   " + OS.NEWLINE));

        assertEquals("", result.getDatabase().getEpilog());
    }

    @Test
    void parseIgnoresWhitespaceInEpilogueAfterEntry() throws IOException {
        String testEntry = "@article{test,author={Ed von Test}}";
        ParserResult result = parser
                .parse(Reader.of(testEntry + OS.NEWLINE + OS.NEWLINE + OS.NEWLINE + "  " + OS.NEWLINE));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(1, parsedEntries.size());
        assertEquals(testEntry + OS.NEWLINE, parsedEntry.getParsedSerialization());
        assertEquals("", result.getDatabase().getEpilog());
    }

    @Test
    void parseTrimsWhitespaceInEpilogueAfterEntry() throws IOException {
        String testEntry = "@article{test,author={Ed von Test}}";
        ParserResult result = parser
                .parse(Reader.of(testEntry + OS.NEWLINE + OS.NEWLINE + OS.NEWLINE + " epilogue " + OS.NEWLINE));

        Collection<BibEntry> parsedEntries = result.getDatabase().getEntries();
        BibEntry parsedEntry = parsedEntries.iterator().next();

        assertEquals(1, parsedEntries.size());
        assertEquals(testEntry + OS.NEWLINE, parsedEntry.getParsedSerialization());
        assertEquals("epilogue", result.getDatabase().getEpilog());
    }

    @Test
    void parseRecognizesSaveActionsAfterEntry() throws IOException {
        ParserResult parserResult = parser.parse(
                Reader.of("""
                        @InProceedings{6055279,
                          Title                    = {Educational session 1},
                          Booktitle                = {Custom Integrated Circuits Conference (CICC), 2011 IEEE},
                          Year                     = {2011},
                          Month                    = {Sept},
                          Pages                    = {1-7},
                          Abstract                 = {Start of the above-titled section of the conference proceedings record.},
                          DOI                      = {10.1109/CICC.2011.6055279},
                          ISSN                     = {0886-5930}
                        }

                        @comment{jabref-meta: saveActions:enabled;title[lower_case]}"""));

        FieldFormatterCleanupActions saveActions = parserResult.getMetaData().getSaveActions().get();

        assertTrue(saveActions.isEnabled());
        assertEquals(List.of(new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter())),
                saveActions.getConfiguredActions());
    }

    @Test
    void parserKeepsSaveActions() throws IOException {
        ParserResult parserResult = parser.parse(
                Reader.of("""
                        @InProceedings{6055279,
                          Title                    = {Educational session 1},
                          Booktitle                = {Custom Integrated Circuits Conference (CICC), 2011 IEEE},
                          Year                     = {2011},
                          Month                    = {Sept},
                          Pages                    = {1-7},
                          Abstract                 = {Start of the above-titled section of the conference proceedings record.},
                          DOI                      = {10.1109/CICC.2011.6055279},
                          ISSN                     = {0886-5930}
                        }

                        @Comment{jabref-meta: saveActions:enabled;
                        month[normalize_month]
                        pages[normalize_page_numbers]
                        title[escapeAmpersands,escapeDollarSign,escapeUnderscores,latex_cleanup]
                        booktitle[escapeAmpersands,escapeDollarSign,escapeUnderscores,latex_cleanup]
                        publisher[escapeAmpersands,escapeDollarSign,escapeUnderscores,latex_cleanup]
                        journal[escapeAmpersands,escapeDollarSign,escapeUnderscores,latex_cleanup]
                        abstract[escapeAmpersands,escapeDollarSign,escapeUnderscores,latex_cleanup]
                        ;}
                        """));

        FieldFormatterCleanupActions saveActions = parserResult.getMetaData().getSaveActions().get();

        assertTrue(saveActions.isEnabled());

        List<FieldFormatterCleanup> expected = new ArrayList<>(30);
        expected.add(new FieldFormatterCleanup(StandardField.MONTH, new NormalizeMonthFormatter()));
        expected.add(new FieldFormatterCleanup(StandardField.PAGES, new NormalizePagesFormatter()));
        for (Field field : List.of(StandardField.TITLE, StandardField.BOOKTITLE, StandardField.PUBLISHER, StandardField.JOURNAL, StandardField.ABSTRACT)) {
            expected.add(new FieldFormatterCleanup(field, new EscapeAmpersandsFormatter()));
            expected.add(new FieldFormatterCleanup(field, new EscapeDollarSignFormatter()));
            expected.add(new FieldFormatterCleanup(field, new EscapeUnderscoresFormatter()));
            expected.add(new FieldFormatterCleanup(field, new LatexCleanupFormatter()));
        }
        assertEquals(expected, saveActions.getConfiguredActions());
    }

    @Test
    void parseRecognizesCRLFLineBreak() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("""
                        @InProceedings{6055279,\r
                          Title                    = {Educational session 1},\r
                          Booktitle                = {Custom Integrated Circuits Conference (CICC), 2011 IEEE},\r
                          Year                     = {2011},\r
                          Month                    = {Sept},\r
                          Pages                    = {1-7},\r
                          Abstract                 = {Start of the above-titled section of the conference proceedings record.},\r
                          DOI                      = {10.1109/CICC.2011.6055279},\r
                          ISSN                     = {0886-5930}\r
                        }\r
                        """));
        assertEquals("\r\n", result.getDatabase().getNewLineSeparator());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "\n", "\r\n"})
    void parsePreservesInputReadForNewlineDetection(String newline) throws IOException {
        String entry = "@article{key," + newline + "title={Test}}";
        ParserResult result = parser.parse(Reader.of(entry));

        assertEquals(List.of(new BibEntry(StandardEntryType.Article)
                .withCitationKey("key")
                .withField(StandardField.TITLE, "Test")), result.getDatabase().getEntries());
        assertEquals(entry, result.getDatabase().getEntries().getFirst().getParsedSerialization());
        assertEquals(newline.isEmpty() ? OS.NEWLINE : newline, result.getDatabase().getNewLineSeparator());
    }

    @Test
    void parseRecognizesLFLineBreak() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("""
                        @InProceedings{6055279,
                          Title                    = {Educational session 1},
                          Booktitle                = {Custom Integrated Circuits Conference (CICC), 2011 IEEE},
                          Year                     = {2011},
                          Month                    = {Sept},
                          Pages                    = {1-7},
                          Abstract                 = {Start of the above-titled section of the conference proceedings record.},
                          DOI                      = {10.1109/CICC.2011.6055279},
                          ISSN                     = {0886-5930}
                        }
                        """));
        assertEquals("\n", result.getDatabase().getNewLineSeparator());
    }

    @Test
    void integrationTestSaveActions() throws IOException {
        ParserResult parserResult = parser
                .parse(Reader.of("@comment{jabref-meta: saveActions:enabled;title[lower_case]}"));

        FieldFormatterCleanupActions saveActions = parserResult.getMetaData().getSaveActions().get();

        assertTrue(saveActions.isEnabled());
        assertEquals(List.of(new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter())),
                saveActions.getConfiguredActions());
    }

    @Test
    void integrationTestBibEntryType() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@comment{jabref-entrytype: Lecturenotes: req[author;title] opt[language;url]}"));

        BibEntryType expectedEntryType = new BibEntryType(
                new UnknownEntryType("lecturenotes"),
                Arrays.asList(
                        new BibField(StandardField.AUTHOR, FieldPriority.IMPORTANT),
                        new BibField(StandardField.TITLE, FieldPriority.IMPORTANT),
                        new BibField(StandardField.LANGUAGE, FieldPriority.IMPORTANT),
                        new BibField(StandardField.URL, FieldPriority.IMPORTANT)),
                Arrays.asList(
                        new OrFields(StandardField.AUTHOR),
                        new OrFields(StandardField.TITLE)
                ));

        assertEquals(Set.of(expectedEntryType), result.getEntryTypes());
    }

    @Test
    void integrationTestBibEntryTypeReadV2First() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@comment{jabref-entrytype-v2: Customtype: req[title] opt[customfield|VERBATIM]}" + OS.NEWLINE
                        + "@comment{jabref-entrytype: Customtype: req[title] opt[customfield]}"));

        assertEquals(1, result.getEntryTypes().size());
        BibEntryType entryType = result.getEntryTypes().iterator().next();
        Optional<Field> customField = entryType.getOptionalFields().stream()
                                               .map(BibField::field)
                                               .filter(field -> "customfield".equalsIgnoreCase(field.getName()))
                                               .findFirst();
        assertTrue(customField.isPresent());
        assertTrue(customField.get().getProperties().contains(FieldProperty.VERBATIM));
    }

    @Test
    void integrationTestBibEntryTypeReadV1First() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@comment{jabref-entrytype: Customtype: req[title] opt[customfield]}" + OS.NEWLINE
                        + "@comment{jabref-entrytype-v2: Customtype: req[title] opt[customfield|VERBATIM]}"));

        assertEquals(1, result.getEntryTypes().size());
        BibEntryType entryType = result.getEntryTypes().iterator().next();
        Optional<Field> customField = entryType.getOptionalFields().stream()
                                               .map(BibField::field)
                                               .filter(field -> "customfield".equalsIgnoreCase(field.getName()))
                                               .findFirst();
        assertEquals(Optional.of(EnumSet.of(FieldProperty.VERBATIM)), customField.map(Field::getProperties));
    }

    /// A file must not yield two definitions of one entry type: only one of them can be stored, so the other one
    /// would be offered at every start - see <https://github.com/JabRef/jabref/issues/9930>.
    @Test
    void lastOfTwoLegacyDefinitionsOfOneEntryTypeWins() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@comment{jabref-entrytype: Customtype: req[author] opt[url]}" + OS.NEWLINE
                        + "@comment{jabref-entrytype: Customtype: req[title] opt[doi]}"));

        assertEquals(1, result.getEntryTypes().size());
        assertEquals(List.of(new OrFields(StandardField.TITLE)),
                List.copyOf(result.getEntryTypes().iterator().next().getRequiredFields()));
    }

    @Test
    void integrationTestBibEntryTypeV2WithProperties() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@Comment{jabref-entrytype-v2: person: req[Name|PERSON_NAMES] opt[Googlescholar|EXTERNAL;Orcid|EXTERNAL]}"));

        assertEquals(1, result.getEntryTypes().size());
        BibEntryType entryType = result.getEntryTypes().iterator().next();

        Optional<Field> requiredName = entryType.getRequiredFields().stream()
                                                .flatMap(orFields -> orFields.getFields().stream())
                                                .filter(field -> "name".equalsIgnoreCase(field.getName()))
                                                .findFirst();
        assertEquals(Optional.of(EnumSet.of(FieldProperty.PERSON_NAMES)), requiredName.map(Field::getProperties));

        Optional<Field> googleScholar = entryType.getOptionalFields().stream()
                                                 .map(BibField::field)
                                                 .filter(field -> "googlescholar".equalsIgnoreCase(field.getName()))
                                                 .findFirst();
        Optional<Field> orcid = entryType.getOptionalFields().stream()
                                         .map(BibField::field)
                                         .filter(field -> "orcid".equalsIgnoreCase(field.getName()))
                                         .findFirst();
        assertEquals(Optional.of(EnumSet.of(FieldProperty.EXTERNAL)), googleScholar.map(Field::getProperties));
        assertEquals(Optional.of(EnumSet.of(FieldProperty.EXTERNAL)), orcid.map(Field::getProperties));
    }

    @Test
    void integrationTestSaveOrderConfig() throws IOException {
        ParserResult result = parser.parse(
                Reader.of(
                        "@Comment{jabref-meta: saveOrderConfig:specified;author;false;year;true;abstract;false;}"));

        Optional<SaveOrder> saveOrderConfig = result.getMetaData().getSaveOrder();

        assertEquals(new SaveOrder(SaveOrder.OrderType.SPECIFIED, List.of(
                        new SaveOrder.SortCriterion(StandardField.AUTHOR, false),
                        new SaveOrder.SortCriterion(StandardField.YEAR, true),
                        new SaveOrder.SortCriterion(StandardField.ABSTRACT, false))),
                saveOrderConfig.get());
    }

    @Test
    void integrationTestCustomKeyPattern() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@comment{jabref-meta: keypattern_article:articleTest;}" + OS.NEWLINE
                        + "@comment{jabref-meta: keypatterndefault:test;}"));

        GlobalCitationKeyPatterns pattern = mock(GlobalCitationKeyPatterns.class);
        AbstractCitationKeyPatterns bibtexKeyPatterns = result.getMetaData().getCiteKeyPatterns(pattern);
        AbstractCitationKeyPatterns expectedPatterns = new DatabaseCitationKeyPatterns(pattern);
        expectedPatterns.setDefaultValue("test");
        expectedPatterns.addCitationKeyPattern(StandardEntryType.Article, "articleTest");

        assertEquals(expectedPatterns, bibtexKeyPatterns);
    }

    @Test
    void integrationTestBiblatexMode() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@comment{jabref-meta: databaseType:biblatex;}"));

        Optional<BibDatabaseMode> mode = result.getMetaData().getMode();

        assertEquals(BibDatabaseMode.BIBLATEX, mode.get());
    }

    @Test
    void integrationTestGroupTree() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @comment{jabref-meta: groupsversion:3;}
                @comment{jabref-meta: groupstree:
                0 AllEntriesGroup:;
                1 KeywordGroup:Fréchet\\;0\\;keywords\\;FrechetSpace\\;0\\;1\\;;
                1 KeywordGroup:Invariant theory\\;0\\;keywords\\;GIT\\;0\\;0\\;;
                1 ExplicitGroup:TestGroup\\;0\\;Key1\\;Key2\\;;}"""));

        GroupTreeNode root = result.getMetaData().getGroups().get();

        assertEquals(new AllEntriesGroup("All entries"), root.getGroup());
        assertEquals(3, root.getNumberOfChildren());
        assertEquals(
                new RegexKeywordGroup("Fréchet", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, "FrechetSpace", false),
                root.getChildren().getFirst().getGroup());
        assertEquals(
                new WordKeywordGroup("Invariant theory", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, "GIT", false, ',', false),
                root.getChildren().get(1).getGroup());
        assertEquals(Arrays.asList("Key1", "Key2"),
                ((ExplicitGroup) root.getChildren().get(2).getGroup()).getLegacyEntryKeys());
    }

    /// Checks that BibDesk Static Groups are available after parsing the library
    @Test
    void integrationTestBibDeskStaticGroup() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @article{Swain:2023aa,
                    author = {Subhashree Swain and P. Shalima and K.V.P. Latha},
                    date-added = {2023-09-14 20:09:08 +0200},
                    date-modified = {2023-09-14 20:09:08 +0200},
                    eprint = {2309.06758},
                    month = {09},
                    title = {Unravelling the Nuclear Dust Morphology of NGC 1365: A Two Phase Polar - RAT Model for the Ultraviolet to Infrared Spectral Energy Distribution},
                    url = {https://arxiv.org/pdf/2309.06758.pdf},
                    year = {2023},
                    bdsk-url-1 = {https://arxiv.org/pdf/2309.06758.pdf},
                    bdsk-url-2 = {https://arxiv.org/abs/2309.06758}}

                @article{Heyl:2023aa,
                    author = {Johannes Heyl and Joshua Butterworth and Serena Viti},
                    date-added = {2023-09-14 20:09:08 +0200},
                    date-modified = {2023-09-14 20:09:08 +0200},
                    eprint = {2309.06784},
                    month = {09},
                    title = {Understanding Molecular Abundances in Star-Forming Regions Using Interpretable Machine Learning},
                    url = {https://arxiv.org/pdf/2309.06784.pdf},
                    year = {2023},
                    bdsk-url-1 = {https://arxiv.org/pdf/2309.06784.pdf},
                    bdsk-url-2 = {https://arxiv.org/abs/2309.06784}}

                @comment{BibDesk Static Groups{
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0">
                <array>
                    <dict>
                        <key>group name</key>
                        <string>firstTestGroup</string>
                        <key>keys</key>
                        <string>Swain:2023aa,Heyl:2023aa</string>
                    </dict>
                    <dict>
                        <key>group name</key>
                        <string>secondTestGroup</string>
                        <key>keys</key>
                        <string>Swain:2023aa</string>
                    </dict>
                </array>
                </plist>
                }}
                """));

        GroupTreeNode root = result.getMetaData().getGroups().get();
        assertEquals(new AllEntriesGroup("All entries"), root.getGroup());
        assertEquals(Optional.of(BIB_DESK_ROOT_GROUP_NAME), root.getFirstChild().map(GroupTreeNode::getName));

        ExplicitGroup firstTestGroupExpected = new ExplicitGroup("firstTestGroup", GroupHierarchyType.INDEPENDENT, ',');
        firstTestGroupExpected.setExpanded(true);

        assertEquals(Optional.of(firstTestGroupExpected), root.getFirstChild().flatMap(TreeNode::getFirstChild).map(GroupTreeNode::getGroup));

        ExplicitGroup secondTestGroupExpected = new ExplicitGroup("secondTestGroup", GroupHierarchyType.INDEPENDENT, ',');
        secondTestGroupExpected.setExpanded(true);
        assertEquals(Optional.of(secondTestGroupExpected), root.getFirstChild().flatMap(TreeNode::getLastChild).map(GroupTreeNode::getGroup));

        BibDatabase db = result.getDatabase();

        assertEquals(List.of(root.getGroup(), firstTestGroupExpected), root.getContainingGroups(db.getEntries(), true).stream().map(GroupTreeNode::getGroup).toList());
        assertEquals(List.of(root.getGroup(), firstTestGroupExpected), root.getContainingGroups(db.getEntryByCitationKey("Heyl:2023aa").stream().toList(), false).stream().map(GroupTreeNode::getGroup).toList());
    }

    @Test
    void bibDeskStaticGroupsUseTheEffectiveKeywordSeparator() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @article{test,
                    keywords = {first; second},
                    groups = {existing}}

                @comment{BibDesk Static Groups{
                <plist><array><dict>
                    <key>group name</key><string>static</string>
                    <key>keys</key><string>test</string>
                </dict></array></plist>
                }}
                """));

        BibEntry entry = result.getDatabase().getEntryByCitationKey("test").orElseThrow();
        GroupTreeNode root = result.getMetaData().getGroups().orElseThrow();

        assertEquals(Optional.of(';'), result.getMetaData().getKeywordSeparator());
        assertEquals("existing;static", entry.getField(StandardField.GROUPS).orElseThrow());
        assertEquals(new ExplicitGroup("static", GroupHierarchyType.INDEPENDENT, ';'), root.getFirstChild().orElseThrow().getFirstChild().orElseThrow().getGroup());
    }

    @Test
    void bibDeskStaticGroupsDoNotDuplicateWhenReopeningSavedLibrary() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @article{test,
                    keywords = {first; second},
                    groups = {existing}}

                @comment{BibDesk Static Groups{
                <plist><array><dict>
                    <key>group name</key><string>static</string>
                    <key>keys</key><string>test</string>
                </dict></array></plist>
                }}
                """));
        StringWriter stringWriter = new StringWriter();
        BibDatabaseWriter databaseWriter = new BibDatabaseWriter(
                new BibWriter(stringWriter, "\n"),
                new SelfContainedSaveConfiguration(SaveOrder.getDefaultSaveOrder(), false, BibDatabaseWriter.SaveType.WITH_JABREF_META_DATA, false),
                new FieldPreferences(true, List.of(), List.of()),
                mock(CitationKeyPatternPreferences.class, Answers.RETURNS_DEEP_STUBS),
                new BibEntryTypesManager());

        databaseWriter.writeDatabase(result.getDatabaseContext());

        String savedContent = stringWriter.toString();
        ParserResult reopened = new BibtexParser(importFormatPreferences).parse(Reader.of(savedContent));
        BibEntry reopenedEntry = reopened.getDatabase().getEntryByCitationKey("test").orElseThrow();
        GroupTreeNode reopenedRoot = reopened.getMetaData().getGroups().orElseThrow();

        assertTrue(savedContent.contains("@comment{BibDesk Static Groups"));
        assertEquals(Optional.of(';'), reopened.getMetaData().getKeywordSeparator());
        assertEquals("existing;static", reopenedEntry.getField(StandardField.GROUPS).orElseThrow());
        assertEquals(List.of(new ExplicitGroup("static", GroupHierarchyType.INDEPENDENT, ';')),
                reopenedRoot.findChildrenSatisfying(groupTreeNode -> "static".equals(groupTreeNode.getGroup().getName()))
                            .stream()
                            .map(GroupTreeNode::getGroup)
                            .toList());
    }

    /// Checks that BibDesk Smart Groups are available after parsing the library
    @Test
    @Disabled("Not yet supported")
    void integrationTestBibDeskSmartGroup() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @article{Kraljic:2023aa,
                    author = {Katarina Kraljic and Florent Renaud and Yohan Dubois and Christophe Pichon and Oscar Agertz and Eric Andersson and Julien Devriendt and Jonathan Freundlich and Sugata Kaviraj and Taysun Kimm and Garreth Martin and S{\\'e}bastien Peirani and {\\'A}lvaro Segovia Otero and Marta Volonteri and Sukyoung K. Yi},
                    date-added = {2023-09-14 20:09:10 +0200},
                    date-modified = {2023-09-14 20:09:10 +0200},
                    eprint = {2309.06485},
                    month = {09},
                    title = {Emergence and cosmic evolution of the Kennicutt-Schmidt relation driven by interstellar turbulence},
                    url = {https://arxiv.org/pdf/2309.06485.pdf},
                    year = {2023},
                    bdsk-url-1 = {https://arxiv.org/pdf/2309.06485.pdf},
                    bdsk-url-2 = {https://arxiv.org/abs/2309.06485}}

                @article{Swain:2023aa,
                    author = {Subhashree Swain and P. Shalima and K.V.P. Latha},
                    date-added = {2023-09-14 20:09:08 +0200},
                    date-modified = {2023-09-14 20:09:08 +0200},
                    eprint = {2309.06758},
                    month = {09},
                    title = {Unravelling the Nuclear Dust Morphology of NGC 1365: A Two Phase Polar - RAT Model for the Ultraviolet to Infrared Spectral Energy Distribution},
                    url = {https://arxiv.org/pdf/2309.06758.pdf},
                    year = {2023},
                    bdsk-url-1 = {https://arxiv.org/pdf/2309.06758.pdf},
                    bdsk-url-2 = {https://arxiv.org/abs/2309.06758}}

                @article{Heyl:2023aa,
                    author = {Johannes Heyl and Joshua Butterworth and Serena Viti},
                    date-added = {2023-09-14 20:09:08 +0200},
                    date-modified = {2023-09-14 20:09:08 +0200},
                    eprint = {2309.06784},
                    month = {09},
                    title = {Understanding Molecular Abundances in Star-Forming Regions Using Interpretable Machine Learning},
                    url = {https://arxiv.org/pdf/2309.06784.pdf},
                    year = {2023},
                    bdsk-url-1 = {https://arxiv.org/pdf/2309.06784.pdf},
                    bdsk-url-2 = {https://arxiv.org/abs/2309.06784}}

                @comment{BibDesk Smart Groups{
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0">
                <array>
                    <dict>
                        <key>conditions</key>
                        <array>
                            <dict>
                                <key>comparison</key>
                                <integer>4</integer>
                                <key>key</key>
                                <string>BibTeX Type</string>
                                <key>value</key>
                                <string>article</string>
                                <key>version</key>
                                <string>1</string>
                            </dict>
                            <dict>
                                <key>comparison</key>
                                <integer>2</integer>
                                <key>key</key>
                                <string>Title</string>
                                <key>value</key>
                                <string>the</string>
                                <key>version</key>
                                <string>1</string>
                            </dict>
                        </array>
                        <key>conjunction</key>
                        <integer>0</integer>
                        <key>group name</key>
                        <string>article</string>
                    </dict>
                    <dict>
                        <key>conditions</key>
                        <array>
                            <dict>
                                <key>comparison</key>
                                <integer>3</integer>
                                <key>key</key>
                                <string>Author</string>
                                <key>value</key>
                                <string>Swain</string>
                                <key>version</key>
                                <string>1</string>
                            </dict>
                        </array>
                        <key>conjunction</key>
                        <integer>0</integer>
                        <key>group name</key>
                        <string>Swain</string>
                    </dict>
                </array>
                </plist>
                }}
                """));

        GroupTreeNode root = result.getMetaData().getGroups().get();
        assertEquals(new AllEntriesGroup("All entries"), root.getGroup());
        assertEquals(2, root.getNumberOfChildren());
        ExplicitGroup firstTestGroupExpected = new ExplicitGroup("article", GroupHierarchyType.INDEPENDENT, ',');
        firstTestGroupExpected.setExpanded(false);
        assertEquals(firstTestGroupExpected, root.getChildren().getFirst().getGroup());
        ExplicitGroup secondTestGroupExpected = new ExplicitGroup("Swain", GroupHierarchyType.INDEPENDENT, ',');
        secondTestGroupExpected.setExpanded(false);
        assertEquals(secondTestGroupExpected, root.getChildren().get(1).getGroup());

        BibDatabase db = result.getDatabase();
        List<BibEntry> firstTestGroupEntriesExpected = new ArrayList<>();
        firstTestGroupEntriesExpected.add(db.getEntryByCitationKey("Kraljic:2023aa").get());
        firstTestGroupEntriesExpected.add(db.getEntryByCitationKey("Swain:2023aa").get());
        assertTrue(root.getChildren().getFirst().getGroup().containsAll(firstTestGroupEntriesExpected));
        assertFalse(root.getChildren().get(1).getGroup().contains(db.getEntryByCitationKey("Swain:2023aa").get()));
    }

    /// Checks that both BibDesk Static Groups and Smart Groups are available after parsing the library
    @Test
    @Disabled("Not yet supported")
    void integrationTestBibDeskMultipleGroup() throws IOException {
        ParserResult result = parser.parse(Reader.of("""
                @article{Kraljic:2023aa,
                    author = {Katarina Kraljic and Florent Renaud and Yohan Dubois and Christophe Pichon and Oscar Agertz and Eric Andersson and Julien Devriendt and Jonathan Freundlich and Sugata Kaviraj and Taysun Kimm and Garreth Martin and S{\\'e}bastien Peirani and {\\'A}lvaro Segovia Otero and Marta Volonteri and Sukyoung K. Yi},
                    date-added = {2023-09-14 20:09:10 +0200},
                    date-modified = {2023-09-14 20:09:10 +0200},
                    eprint = {2309.06485},
                    month = {09},
                    title = {Emergence and cosmic evolution of the Kennicutt-Schmidt relation driven by interstellar turbulence},
                    url = {https://arxiv.org/pdf/2309.06485.pdf},
                    year = {2023},
                    bdsk-url-1 = {https://arxiv.org/pdf/2309.06485.pdf},
                    bdsk-url-2 = {https://arxiv.org/abs/2309.06485}}

                @article{Swain:2023aa,
                    author = {Subhashree Swain and P. Shalima and K.V.P. Latha},
                    date-added = {2023-09-14 20:09:08 +0200},
                    date-modified = {2023-09-14 20:09:08 +0200},
                    eprint = {2309.06758},
                    month = {09},
                    title = {Unravelling the Nuclear Dust Morphology of NGC 1365: A Two Phase Polar - RAT Model for the Ultraviolet to Infrared Spectral Energy Distribution},
                    url = {https://arxiv.org/pdf/2309.06758.pdf},
                    year = {2023},
                    bdsk-url-1 = {https://arxiv.org/pdf/2309.06758.pdf},
                    bdsk-url-2 = {https://arxiv.org/abs/2309.06758}}

                @article{Heyl:2023aa,
                    author = {Johannes Heyl and Joshua Butterworth and Serena Viti},
                    date-added = {2023-09-14 20:09:08 +0200},
                    date-modified = {2023-09-14 20:09:08 +0200},
                    eprint = {2309.06784},
                    month = {09},
                    title = {Understanding Molecular Abundances in Star-Forming Regions Using Interpretable Machine Learning},
                    url = {https://arxiv.org/pdf/2309.06784.pdf},
                    year = {2023},
                    bdsk-url-1 = {https://arxiv.org/pdf/2309.06784.pdf},
                    bdsk-url-2 = {https://arxiv.org/abs/2309.06784}}

                @comment{BibDesk Static Groups{
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0">
                <array>
                    <dict>
                        <key>group name</key>
                        <string>firstTestGroup</string>
                        <key>keys</key>
                        <string>Swain:2023aa,Heyl:2023aa</string>
                    </dict>
                </array>
                </plist>
                }}

                @comment{BibDesk Smart Groups{
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0">
                <array>
                    <dict>
                        <key>conditions</key>
                        <array>
                            <dict>
                                <key>comparison</key>
                                <integer>4</integer>
                                <key>key</key>
                                <string>BibTeX Type</string>
                                <key>value</key>
                                <string>article</string>
                                <key>version</key>
                                <string>1</string>
                            </dict>
                            <dict>
                                <key>comparison</key>
                                <integer>2</integer>
                                <key>key</key>
                                <string>Title</string>
                                <key>value</key>
                                <string>the</string>
                                <key>version</key>
                                <string>1</string>
                            </dict>
                        </array>
                        <key>conjunction</key>
                        <integer>0</integer>
                        <key>group name</key>
                        <string>article</string>
                    </dict>
                </array>
                </plist>
                }}
                """));

        GroupTreeNode root = result.getMetaData().getGroups().get();
        assertEquals(new AllEntriesGroup("All entries"), root.getGroup());
        assertEquals(2, root.getNumberOfChildren());
        ExplicitGroup firstTestGroupExpected = new ExplicitGroup("firstTestGroup", GroupHierarchyType.INDEPENDENT, ',');
        firstTestGroupExpected.setExpanded(false);
        assertEquals(firstTestGroupExpected, root.getChildren().getFirst().getGroup());
        ExplicitGroup secondTestGroupExpected = new ExplicitGroup("article", GroupHierarchyType.INDEPENDENT, ',');
        secondTestGroupExpected.setExpanded(false);
        assertEquals(secondTestGroupExpected, root.getChildren().get(1).getGroup());

        BibDatabase db = result.getDatabase();
        assertTrue(root.getChildren().getFirst().getGroup().containsAll(db.getEntries()));
        List<BibEntry> smartGroupEntriesExpected = new ArrayList<>();
        smartGroupEntriesExpected.add(db.getEntryByCitationKey("Kraljic:2023aa").get());
        smartGroupEntriesExpected.add(db.getEntryByCitationKey("Swain:2023aa").get());
        assertTrue(root.getChildren().getFirst().getGroup().containsAll(smartGroupEntriesExpected));
    }

    /// Checks that a TexGroup finally gets the required data, after parsing the library.
    @Test
    void integrationTestTexGroup() throws IOException {
        String userHostInfo = OS.getUserHostInfo().getUserHostString();
        ParserResult result = parser.parse(Reader.of(
                "@comment{jabref-meta: grouping:" + OS.NEWLINE
                        + "0 AllEntriesGroup:;" + OS.NEWLINE
                        + "1 TexGroup:cited entries\\;0\\;paper.aux\\;1\\;0x8a8a8aff\\;\\;\\;;"
                        + "}" + OS.NEWLINE
                        + "@Comment{jabref-meta: databaseType:biblatex;}" + OS.NEWLINE
                        + "@Comment{jabref-meta: fileDirectory:src/test/resources/org/jabref/model/groups;}" + OS.NEWLINE
                        + "@Comment{jabref-meta: fileDirectory-"
                        + userHostInfo
                        + ":src/test/resources/org/jabref/model/groups;}" + OS.NEWLINE
                        + "@Comment{jabref-meta: fileDirectoryLatex-"
                        + userHostInfo
                        + ":src/test/resources/org/jabref/model/groups;}" + OS.NEWLINE
        ));

        GroupTreeNode root = result.getMetaData().getGroups().get();

        assertEquals(Path.of("paper.aux"), ((TexGroup) root.getChildren().getFirst().getGroup()).getFilePath());
    }

    @Test
    void integrationTestProtectedFlag() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@comment{jabref-meta: protectedFlag:true;}"));

        assertTrue(result.getMetaData().isProtected());
    }

    @Test
    void integrationTestGitAutoPull() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@comment{jabref-meta: gitAutoPull:true;}"));

        assertTrue(result.getMetaData().isGitAutoPull());
    }

    @Test
    void integrationTestGitAutoCommit() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@comment{jabref-meta: gitAutoCommit:true;}"));

        assertTrue(result.getMetaData().isGitAutoCommit());
    }

    @Test
    void integrationTestGitAutoPush() throws IOException {
        ParserResult result = parser
                .parse(Reader.of("@comment{jabref-meta: gitAutoPush:true;}"));

        assertTrue(result.getMetaData().isGitAutoPush());
    }

    @Test
    void integrationTestContentSelectors() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@Comment{jabref-meta: selector_pubstate:approved;captured;received;status;}"));

        List<String> values = new ArrayList<>(4);
        values.add("approved");
        values.add("captured");
        values.add("received");
        values.add("status");

        assertEquals(values, result.getMetaData().getContentSelectors().getSelectorValuesForField(StandardField.PUBSTATE));
    }

    @Test
    void parseReallyUnknownType() throws ParseException {
        String bibtexEntry = """
                @ReallyUnknownType{test,
                 Comment                  = {testentry}
                }""";

        Collection<BibEntry> entries = parser.parseEntries(bibtexEntry);
        BibEntry expectedEntry = new BibEntry();
        expectedEntry.setType(new UnknownEntryType("Reallyunknowntype"));
        expectedEntry.setCitationKey("test");
        expectedEntry.setField(StandardField.COMMENT, "testentry");

        assertEquals(List.of(expectedEntry), entries);
    }

    @Test
    void parseOtherTypeTest() throws ParseException {
        String bibtexEntry = """
                @Other{test,
                 Comment                  = {testentry}
                }""";

        Collection<BibEntry> entries = parser.parseEntries(bibtexEntry);
        BibEntry expectedEntry = new BibEntry();
        expectedEntry.setType(new UnknownEntryType("Other"));
        expectedEntry.setCitationKey("test");
        expectedEntry.setField(StandardField.COMMENT, "testentry");

        assertEquals(List.of(expectedEntry), entries);
    }

    @Test
    void parseRecognizesDatabaseID() throws IOException {
        String expectedDatabaseID = "q1w2e3r4t5z6";
        String sharedDatabaseFileContent = "\\% DBID: " + expectedDatabaseID +
                OS.NEWLINE +
                "@Article{a}";

        ParserResult parserResult = parser.parse(Reader.of(sharedDatabaseFileContent));
        String actualDatabaseID = parserResult.getDatabase().getSharedDatabaseID().get();

        assertEquals(expectedDatabaseID, actualDatabaseID);
    }

    @Test
    void parseDoesNotRecognizeDatabaseIDasUserComment() throws IOException {
        String sharedDatabaseFileContent = "\\% Encoding: UTF-8" + OS.NEWLINE +
                "\\% DBID: q1w2e3r4t5z6" + OS.NEWLINE +
                "@Article{a}";

        ParserResult parserResult = parser.parse(Reader.of(sharedDatabaseFileContent));
        List<BibEntry> entries = parserResult.getDatabase().getEntries();

        assertEquals(1, entries.size());
        assertEquals("", entries.getFirst().getUserComments());
    }

    @Test
    void integrationTestFileDirectories() throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@comment{jabref-meta: fileDirectory:\\\\Literature\\\\;}"
                        + "@comment{jabref-meta: fileDirectory-defaultOwner-user:D:\\\\Documents;}"
                        + "@comment{jabref-meta: fileDirectoryLatex-defaultOwner-user:D:\\\\Latex;}"));

        assertEquals("\\Literature\\", result.getMetaData().getLibrarySpecificFileDirectory().get());
        assertEquals("D:\\Documents", result.getMetaData().getUserFileDirectory("defaultOwner-user").get());
        assertEquals("D:\\Latex", result.getMetaData().getLatexFileDirectory("defaultOwner-user").get().toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // single backslash kept
            "C:\\temp\\test",
            "\\\\servername\\path\\to\\file",
            "//servername/path/to/file",
            "."})
    void fileDirectoriesUnmodified(String directory) throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@comment{jabref-meta: fileDirectory:" + directory + "}"));
        assertEquals(directory, result.getMetaData().getLibrarySpecificFileDirectory().get());
    }

    @ParameterizedTest
    @CsvSource({
            "C:\\temp\\test, C:\\\\temp\\\\test",
            "\\\\servername\\path\\to\\file, \\\\\\\\servername\\\\path\\\\to\\\\file"})
    void fileDirectoryWithDoubleEscapeIsRead(String expected, String provided) throws IOException {
        ParserResult result = parser.parse(
                Reader.of("@comment{jabref-meta: fileDirectory: " + provided + "}"));
        assertEquals(expected, result.getMetaData().getLibrarySpecificFileDirectory().get());
    }

    @Test
    void parseReturnsEntriesInSameOrder() throws IOException {
        List<BibEntry> expected = new ArrayList<>();
        BibEntry first = new BibEntry();
        first.setType(StandardEntryType.Article);
        first.setCitationKey("a");
        expected.add(first);

        BibEntry second = new BibEntry();
        second.setType(StandardEntryType.Article);
        second.setCitationKey("b");
        expected.add(second);

        BibEntry third = new BibEntry();
        third.setType(StandardEntryType.InProceedings);
        third.setCitationKey("c");
        expected.add(third);

        ParserResult result = parser
                .parse(Reader.of("""
                        @article{a}
                        @article{b}
                        @inProceedings{c}"""));

        assertEquals(expected, result.getDatabase().getEntries());
    }

    @Test
    void parsePrecedingComment() throws IOException {
        String bibtexEntry = """
                % Some random comment that should stay here
                @Article{test,
                  Author                   = {Foo Bar},
                  Journal                  = {International Journal of Something},
                  Note                     = {some note},
                  Number                   = {1}
                }""";

        // read in bibtex string
        ParserResult result = parser.parse(Reader.of(bibtexEntry));
        Collection<BibEntry> entries = result.getDatabase().getEntries();
        BibEntry entry = entries.iterator().next();

        assertEquals(1, entries.size());
        assertEquals(Optional.of("test"), entry.getCitationKey());
        assertEquals(5, entry.getFields().size());
        assertTrue(entry.getFields().contains(StandardField.AUTHOR));
        assertEquals(Optional.of("Foo Bar"), entry.getField(StandardField.AUTHOR));
        assertEquals(bibtexEntry, entry.getParsedSerialization());
    }

    @Test
    void parseCommentAndEntryInOneLine() throws IOException {
        String bibtexEntry = """
                Some random comment that should stay here @Article{test,
                  Author                   = {Foo Bar},
                  Journal                  = {International Journal of Something},
                  Note                     = {some note},
                  Number                   = {1}
                }""";

        // read in bibtex string
        ParserResult result = parser.parse(Reader.of(bibtexEntry));
        Collection<BibEntry> entries = result.getDatabase().getEntries();
        BibEntry entry = entries.iterator().next();

        assertEquals(1, entries.size());
        assertEquals(Optional.of("test"), entry.getCitationKey());
        assertEquals(5, entry.getFields().size());
        assertTrue(entry.getFields().contains(StandardField.AUTHOR));
        assertEquals(Optional.of("Foo Bar"), entry.getField(StandardField.AUTHOR));
        assertEquals(bibtexEntry, entry.getParsedSerialization());
    }

    // [utest->req~import.bibtex.percent-comments~2]
    @Test
    void parseIgnoresAtSignInsidePercentComment() throws IOException {
        String bibtex = """
                % Type of BibLaTeX entries    : @online
                @online{test,
                  author = {Foo Bar}
                }
                """;

        BibEntry expected = new BibEntry(StandardEntryType.Online)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, "Foo Bar")
                .withUserComments("% Type of BibLaTeX entries    : @online\n");
        BibDatabase expectedDatabase = new BibDatabase(List.of(expected), "\n");

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertFalse(result.hasWarnings());
        assertEquals(expectedDatabase, result.getDatabase());
        assertEquals(bibtex, result.getDatabase().getEntries().getFirst().getParsedSerialization());
    }

    // [utest->req~import.bibtex.percent-comments~2]
    @Test
    void parseIgnoresPercentCommentAfterLeadingText() throws IOException {
        String bibtex = """
                Notes % @misc{fake, title={Comment entry}}
                @misc{real, title={Real entry}}
                """;
        BibEntry expected = new BibEntry(StandardEntryType.Misc)
                .withCitationKey("real")
                .withField(StandardField.TITLE, "Real entry")
                .withUserComments("Notes % @misc{fake, title={Comment entry}}\n");
        BibDatabase expectedDatabase = new BibDatabase(List.of(expected), "\n");

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertEquals(List.of(), result.warnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    // [utest->req~import.bibtex.percent-comments~2]
    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    void parseIgnoresPercentCommentOnTheSameLineAsAnEntry(String separator) throws IOException {
        String bibtex = "@misc{real, title={Real entry}}" + separator + """
                % @misc{fake, title={Comment entry}}
                @misc{next, title={Next entry}}
                """;
        BibEntry first = new BibEntry(StandardEntryType.Misc)
                .withCitationKey("real")
                .withField(StandardField.TITLE, "Real entry");
        BibEntry next = new BibEntry(StandardEntryType.Misc)
                .withCitationKey("next")
                .withField(StandardField.TITLE, "Next entry")
                .withUserComments((separator.equals("\t") ? separator : "") + "% @misc{fake, title={Comment entry}}\n");
        BibDatabase expectedDatabase = new BibDatabase(List.of(first, next), "\n");

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertEquals(List.of(), result.warnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    // [utest->req~import.bibtex.percent-comments~2]
    @Test
    void parseKeepsTrailingPercentCommentWithoutAFragmentWarning() throws IOException {
        String comment = "% @misc{fake, title={Comment entry}, year={2026}}";
        String bibtex = "@misc{real, title={Real entry}}\n" + comment + "\n";
        BibEntry expected = new BibEntry(StandardEntryType.Misc)
                .withCitationKey("real")
                .withField(StandardField.TITLE, "Real entry");
        BibDatabase expectedDatabase = new BibDatabase(List.of(expected), "\n");
        expectedDatabase.setEpilog(comment);

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertEquals(List.of(), result.warnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    @Test
    void parseStillWarnsAboutAFragmentAfterATrailingPercentComment() throws IOException {
        String epilog = "% @misc{fake, title={Comment entry}, year={2026}}\ntitle = {Fragment},";
        String bibtex = """
                @misc{real, title={Real entry}}
                % @misc{fake, title={Comment entry}, year={2026}}
                title = {Fragment},
                """;

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertEquals(epilog, result.getDatabase().getEpilog());
        assertEquals(List.of("following BibTeX fragment has not been parsed:\n" + epilog), result.warnings());
    }

    /// The line breaks are written with Java escape sequences (e.g., `\n`), so that the CSV parser cannot normalize them.
    /// A file using classic Mac line endings (`\r`) gets `\r\n` as its line separator, because the parser only looks at the first line-break character.
    // [utest->req~import.bibtex.percent-comments~2]
    @ParameterizedTest
    @CsvSource({
            "'\\n', '\\n'",
            "'\\r\\n', '\\r\\n'",
            "'\\r', '\\r\\n'"
    })
    void parseIgnoresAtSignInsidePercentCommentBetweenEntries(String escapedNewline, String escapedLineSeparator) throws IOException {
        String newline = escapedNewline.translateEscapes();
        String bibtex = """
                @article{first,
                  author = {First Author}
                }
                % Type of BibLaTeX entries    : @online
                @article{second,
                  author = {Second Author}
                }
                """.replace("\n", newline);
        BibEntry first = new BibEntry(StandardEntryType.Article)
                .withCitationKey("first")
                .withField(StandardField.AUTHOR, "First Author");
        BibEntry second = new BibEntry(StandardEntryType.Article)
                .withCitationKey("second")
                .withField(StandardField.AUTHOR, "Second Author")
                .withUserComments("% Type of BibLaTeX entries    : @online" + newline);
        BibDatabase expectedDatabase = new BibDatabase(List.of(first, second), escapedLineSeparator.translateEscapes());

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertFalse(result.hasWarnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    /// Parsing a `@preamble`, `@string`, or `@comment` block also consumes the line break ending it.
    /// The next line must nevertheless be recognized as an (indented) percent comment, so that the entry marker inside it is ignored.
    // [utest->req~import.bibtex.percent-comments~2]
    @ParameterizedTest
    @MethodSource
    void parseIgnoresIndentedPercentCommentAfterBlock(String block, BibDatabase expectedDatabase) throws IOException {
        String bibtex = block + "\n" + """
                  % Comment containing @article{fake}
                @article{real, author = {Real Author}}
                """;

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertFalse(result.hasWarnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    private static Stream<Arguments> parseIgnoresIndentedPercentCommentAfterBlock() {
        // After a preamble, the parser skips the spaces following its line break, therefore the indentation of the comment is not kept
        BibEntry entryAfterPreamble = new BibEntry(StandardEntryType.Article)
                .withCitationKey("real")
                .withField(StandardField.AUTHOR, "Real Author")
                .withUserComments("% Comment containing @article{fake}\n");
        BibDatabase withPreamble = new BibDatabase(List.of(entryAfterPreamble), "\n");
        withPreamble.setPreamble("\"text\"");

        // A `@comment` block without JabRef metadata is kept as a comment of the following entry
        BibEntry entryAfterComment = new BibEntry(StandardEntryType.Article)
                .withCitationKey("real")
                .withField(StandardField.AUTHOR, "Real Author")
                .withUserComments("@comment{comment}\n  % Comment containing @article{fake}\n");
        BibDatabase withComment = new BibDatabase(List.of(entryAfterComment), "\n");

        return Stream.of(
                Arguments.of("@preamble{\"text\"}", withPreamble),
                Arguments.of("@comment{comment}", withComment));
    }

    /// Same as [#parseIgnoresIndentedPercentCommentAfterBlock(String, BibDatabase)] for a `@string` block.
    /// The libraries are not compared as a whole, because [BibDatabase#equals(Object)] also compares the generated ids of the strings.
    // [utest->req~import.bibtex.percent-comments~2]
    @Test
    void parseIgnoresIndentedPercentCommentAfterString() throws IOException {
        String bibtex = """
                @string{journal = {Journal}}
                  % Comment containing @article{fake}
                @article{real, author = {Real Author}}
                """;
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("real")
                .withField(StandardField.AUTHOR, "Real Author")
                .withUserComments("  % Comment containing @article{fake}\n");
        BibtexString expectedString = new BibtexString("journal", "Journal", "@string{journal = {Journal}}\n");

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertFalse(result.hasWarnings());
        BibDatabase database = result.getDatabase();
        assertEquals(List.of(expected), database.getEntries());
        assertEquals(List.of(expectedString), List.copyOf(database.getStringValues()));
        assertEquals(Optional.empty(), database.getPreamble());
        assertEquals("", database.getEpilog());
        assertEquals("\n", database.getNewLineSeparator());
    }

    // [utest->req~import.bibtex.percent-comments~2]
    @Test
    void parsePreservesEntriesAfterPercentInOrdinaryText() throws IOException {
        String bibtex = """
                Some text 100% of entries @article{first, author = {First Author}}
                  % Comment containing @article{fake}
                More text 50% of entries @article{second, author = {Second Author}}
                """;
        BibEntry first = new BibEntry(StandardEntryType.Article)
                .withCitationKey("first")
                .withField(StandardField.AUTHOR, "First Author")
                .withUserComments("Some text 100% of entries ");
        BibEntry second = new BibEntry(StandardEntryType.Article)
                .withCitationKey("second")
                .withField(StandardField.AUTHOR, "Second Author")
                .withUserComments("  % Comment containing @article{fake}\nMore text 50% of entries ");
        BibDatabase expectedDatabase = new BibDatabase(List.of(first, second), "\n");

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertFalse(result.hasWarnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    // [utest->req~import.bibtex.percent-comments~2]
    @Test
    void parsePreservesEntryAfterEscapedPercentInLeadingText() throws IOException {
        String bibtex = "\\% ordinary text @misc{real, title={Real entry}}\n";
        BibEntry expected = new BibEntry(StandardEntryType.Misc)
                .withCitationKey("real")
                .withField(StandardField.TITLE, "Real entry")
                .withUserComments("\\% ordinary text ");
        BibDatabase expectedDatabase = new BibDatabase(List.of(expected), "\n");

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertEquals(List.of(), result.warnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    /// Old JabRef versions wrote no line break after the encoding header (fixed in https://github.com/JabRef/jabref/pull/718).
    /// The encoding header is not kept as a comment, because JabRef writes it anew when saving.
    // [utest->req~import.bibtex.percent-comments~2]
    @Test
    void parseKeepsEntryAfterLegacyEncodingHeaderWithoutLineBreak() throws IOException {
        String bibtex = "% Encoding: UTF-8@article{first, author = {First Author}}";
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("first")
                .withField(StandardField.AUTHOR, "First Author");
        BibDatabase expectedDatabase = new BibDatabase(List.of(expected), OS.NEWLINE);

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertFalse(result.hasWarnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    /// A percent comment without content must end at its line break, so that the entry on the next line is still read.
    ///
    /// The comments and line separators are written with Java escape sequences (e.g., `\n`), so that the CSV parser cannot normalize their line breaks.
    /// The columns are the comment, the expected comment of the entry, and the expected line separator of the library.
    // [utest->req~import.bibtex.percent-comments~2]
    @ParameterizedTest
    @CsvSource(textBlock = """
            # Empty comment
            '%\\n',                  '%\\n',           '\\n'
            # Indented empty comment
            '  %\\n',                '  %\\n',         '\\n'
            # Comment consisting of trailing spaces only
            '%   \\n',               '%   \\n',        '\\n'
            # Comment consisting of a tab only
            '%\\t\\n',               '%\\t\\n',        '\\n'
            # Windows line ending
            '%\\r\\n',               '%\\r\\n',        '\\r\\n'
            # Trailing spaces before a Windows line ending
            '%   \\r\\n',            '%   \\r\\n',     '\\r\\n'
            # Classic Mac line ending
            '%\\r',                  '%\\r',           '\\r\\n'
            # Two consecutive empty comments
            '%\\n%\\t\\n',           '%\\n%\\t\\n',    '\\n'
            # Encoding declaration without an encoding name
            '% Encoding:\\n',        '% Encoding:\\n', '\\n'
            # Encoding declaration followed by whitespace only: the encoding header is not kept as comment
            '% Encoding: \\t\\r\\n', '',               '\\r\\n'
            """)
    void parsePreservesEntryAfterBlankPercentComment(String escapedComment, String escapedUserComments, String escapedLineSeparator) throws IOException {
        String bibtex = escapedComment.translateEscapes() + "@article{real, author = {Real Author}}";
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("real")
                .withField(StandardField.AUTHOR, "Real Author")
                .withUserComments(escapedUserComments.translateEscapes());
        BibDatabase expectedDatabase = new BibDatabase(List.of(expected), escapedLineSeparator.translateEscapes());

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertFalse(result.hasWarnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    /// A shared database ID declaration without an ID must end at its line break, too.
    /// The declaration is not kept as comment, and the shared database ID of the library is empty.
    // [utest->req~import.bibtex.percent-comments~2]
    @ParameterizedTest
    @CsvSource(textBlock = """
            # Shared database ID declaration without an ID
            '% DBID:\\n',        '\\n'
            # Shared database ID declaration followed by whitespace only
            '% DBID: \\t\\r\\n', '\\r\\n'
            """)
    void parsePreservesEntryAfterSharedDatabaseIdDeclarationWithoutId(String escapedDeclaration, String escapedLineSeparator) throws IOException {
        String bibtex = escapedDeclaration.translateEscapes() + "@article{real, author = {Real Author}}";
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("real")
                .withField(StandardField.AUTHOR, "Real Author");
        BibDatabase expectedDatabase = new BibDatabase(List.of(expected), escapedLineSeparator.translateEscapes());
        expectedDatabase.setSharedDatabaseID("");

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertFalse(result.hasWarnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    /// Older JabRef versions could write the next block directly after the shared database ID, without a line break.
    // [utest->req~import.bibtex.percent-comments~2]
    @Test
    void parsePreservesEntryDirectlyAfterSharedDatabaseId() throws IOException {
        String bibtex = "% DBID: abc@article{real, title={Real}}";
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("real")
                .withField(StandardField.TITLE, "Real");
        BibDatabase expectedDatabase = new BibDatabase(List.of(expected), OS.NEWLINE);
        expectedDatabase.setSharedDatabaseID("abc");

        ParserResult result = parser.parse(Reader.of(bibtex));

        assertFalse(result.hasWarnings());
        assertEquals(expectedDatabase, result.getDatabase());
    }

    @Test
    void preserveEncodingPrefixInsideEntry() throws ParseException {
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.AUTHOR, SaveConfiguration.ENCODING_PREFIX);

        List<BibEntry> parsed = parser
                .parseEntries("@article{test,author={" + SaveConfiguration.ENCODING_PREFIX + "}}");

        assertEquals(List.of(expected), parsed);
    }

    @Test
    void parseBracketedComment() throws IOException {
        String commentText = "@Comment{someComment}";

        ParserResult result = parser.parse(Reader.of(commentText));

        assertEquals(commentText, result.getDatabase().getEpilog());
    }

    @Test
    void parseRegularCommentBeforeEntry() throws IOException {
        String bibtexEntry = """
                @Comment{someComment}
                @Article{test,
                  Author                   = {Foo Bar},
                  Journal                  = {International Journal of Something},
                  Note                     = {some note},
                  Number                   = {1}
                }""";

        ParserResult result = parser.parse(Reader.of(bibtexEntry));
        Collection<BibEntry> entries = result.getDatabase().getEntries();
        BibEntry entry = entries.iterator().next();

        assertEquals(bibtexEntry, entry.getParsedSerialization());
    }

    @Test
    void parseCommentWithoutBrackets() throws IOException {
        String commentText = "@Comment someComment";

        ParserResult result = parser.parse(Reader.of(commentText));

        assertEquals(commentText, result.getDatabase().getEpilog());
    }

    @Test
    void parseCommentWithoutBracketsBeforeEntry() throws IOException {
        String bibtexEntry = """
                @Comment someComment
                @Article{test,
                  Author                   = {Foo Bar},
                  Journal                  = {International Journal of Something},
                  Note                     = {some note},
                  Number                   = {1}
                }""";

        ParserResult result = parser.parse(Reader.of(bibtexEntry));
        Collection<BibEntry> entries = result.getDatabase().getEntries();
        BibEntry entry = entries.iterator().next();

        assertEquals(bibtexEntry, entry.getParsedSerialization());
    }

    @Test
    void parseCommentContainingEntries() throws IOException {
        String bibtexEntry = """
                @Comment{@article{myarticle,}
                @inproceedings{blabla, title={the proceedings of blabla}; }
                }
                @Article{test,
                  Author                   = {Foo Bar},
                  Journal                  = {International Journal of Something},
                  Note                     = {some note},
                  Number                   = {1}
                }""";

        ParserResult result = parser.parse(Reader.of(bibtexEntry));
        Collection<BibEntry> entries = result.getDatabase().getEntries();
        BibEntry entry = entries.iterator().next();

        assertEquals(bibtexEntry, entry.getParsedSerialization());
    }

    @Test
    void parseCommentContainingEntriesAndAtSymbols() throws IOException {
        String bibtexEntry = """
                @Comment{@article{myarticle,}
                @inproceedings{blabla, title={the proceedings of bl@bl@}; }
                }
                @Article{test,
                  Author                   = {Foo@Bar},
                  Journal                  = {International Journal of Something},
                  Note                     = {some note},
                  Number                   = {1}
                }""";

        ParserResult result = parser.parse(Reader.of(bibtexEntry));
        Collection<BibEntry> entries = result.getDatabase().getEntries();
        BibEntry entry = entries.iterator().next();

        assertEquals(bibtexEntry, entry.getParsedSerialization());
    }

    @Test
    void parseEmptyPreambleLeadsToEmpty() throws IOException {
        ParserResult result = parser.parse(Reader.of("@preamble{}"));

        assertFalse(result.hasWarnings());
        assertEquals(Optional.empty(), result.getDatabase().getPreamble());
    }

    @Test
    void parseEmptyFileLeadsToPreamble() throws IOException {
        ParserResult result = parser.parse(Reader.of(""));

        assertFalse(result.hasWarnings());
        assertEquals(Optional.empty(), result.getDatabase().getPreamble());
    }

    @Test
    void parseYearWithMonthString() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("@ARTICLE{HipKro03, year = {2003}, month = feb }");

        assertEquals(new Date(2003, 2), result.get().getPublicationDate().get());
    }

    @Test
    void parseYearWithIllFormattedMonthString() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("@ARTICLE{HipKro03, year = {2003}, month = #FEB# }");

        assertEquals(new Date(2003, 2), result.get().getPublicationDate().get());
    }

    @Test
    void parseYearWithMonthNumber() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("@ARTICLE{HipKro03, year = {2003}, month = 2 }");

        assertEquals(new Date(2003, 2), result.get().getPublicationDate().get());
    }

    @Test
    void parseYear() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("@ARTICLE{HipKro03, year = {2003} }");

        assertEquals(new Date(2003), result.get().getPublicationDate().get());
    }

    @Test
    void parseEntryUsingStringConstantsForTwoAuthorsWithEtAsStringConstant() throws ParseException {
        // source of the example: https://docs.jabref.org/fields/strings
        Collection<BibEntry> parsed = parser
                .parseEntries("@String { kopp = \"Kopp, Oliver\" }" +
                        "@String { kubovy = \"Kubovy, Jan\" }" +
                        "@String { et = \" and \" }" +
                        "@Misc{m1, author = kopp # et # kubovy }");

        BibEntry expectedEntry = new BibEntry(StandardEntryType.Misc)
                .withCitationKey("m1")
                .withField(StandardField.AUTHOR, "#kopp##et##kubovy#");

        assertEquals(List.of(expectedEntry), parsed);
    }

    @Test
    void parseStringConstantsForTwoAuthorsHasCorrectBibTeXEntry() throws ParseException {
        // source of the example: https://docs.jabref.org/fields/strings
        Collection<BibEntry> parsed = parser
                .parseEntries("@String { kopp = \"Kopp, Oliver\" }" +
                        "@String { kubovy = \"Kubovy, Jan\" }" +
                        "@String { et = \" and \" }" +
                        "@Misc{m2, author = kopp # \" and \" # kubovy }");

        BibEntry expectedEntry = new BibEntry(StandardEntryType.Misc)
                .withCitationKey("m2")
                .withField(StandardField.AUTHOR, "#kopp# and #kubovy#");

        assertEquals(List.of(expectedEntry), parsed);
    }

    @Test
    void parseStringConstantsForTwoAuthors() throws ParseException {
        // source of the example: https://docs.jabref.org/fields/strings
        Collection<BibEntry> parsed = parser
                .parseEntries("@String { kopp = \"Kopp, Oliver\" }" +
                        "@String { kubovy = \"Kubovy, Jan\" }" +
                        "@String { et = \" and \" }" +
                        "@Misc{m2, author = kopp # \" and \" # kubovy }");

        assertEquals("#kopp# and #kubovy#", parsed.iterator().next().getField(StandardField.AUTHOR).get());
    }

    @Test
    void textAprilIsParsedAsMonthApril() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("@Misc{m, month = \"apr\" }");

        assertEquals(Month.APRIL, result.get().getMonth().get());
    }

    @Test
    void textAprilIsDisplayedAsConstant() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("@Misc{m, month = \"apr\" }");

        assertEquals("apr", result.get().getField(StandardField.MONTH).get());
    }

    @Test
    void bibTeXConstantAprilIsParsedAsMonthApril() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("@Misc{m, month = apr }");

        assertEquals(Month.APRIL, result.get().getMonth().get());
    }

    @Test
    void bibTeXConstantAprilIsDisplayedAsConstant() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("@Misc{m, month = apr }");

        assertEquals("#apr#", result.get().getField(StandardField.MONTH).get());
    }

    @Test
    void bibTeXConstantAprilIsParsedAsStringMonthAprilWhenReadingTheField() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("@Misc{m, month = apr }");

        assertEquals(Optional.of("#apr#"), result.get().getField(StandardField.MONTH));
    }

    @Test
    void parseMonth21AsSpring() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("@Article{ParseTest, date = {2025-21} }");
        Season season = result.get().getPublicationDate().get().getSeason().get();
        assertEquals(Season.SPRING, season);
    }

    @Test
    void parseDuplicateKeywordsWithOnlyOneEntry() throws ParseException {
        Optional<BibEntry> result = parser.parseSingleEntry("""
                @Article{,
                Keywords={asdf,asdf,asdf},
                }
                """);

        BibEntry expectedEntry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.KEYWORDS, "asdf,asdf,asdf");

        assertEquals(Optional.of(expectedEntry), result);
    }

    @Test
    void parseDuplicateKeywordsWithTwoEntries() throws IOException {
        BibEntry expectedEntryFirst = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.KEYWORDS, "bbb")
                .withCitationKey("Test2017");

        BibEntry expectedEntrySecond = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.KEYWORDS, "asdf,asdf,asdf");

        String entries = """
                @Article{Test2017,
                  keywords = {bbb},
                }

                @Article{,
                  keywords = {asdf,asdf,asdf},
                },
                """;
        ParserResult result = parser.parse(Reader.of(entries));
        assertEquals(List.of(expectedEntryFirst, expectedEntrySecond), result.getDatabase().getEntries());
    }

    @Test
    void parseBibDeskLinkedFiles() throws IOException {

        BibEntry expectedEntry = new BibEntry(StandardEntryType.Article);
        expectedEntry.withCitationKey("Kovakkuni:2023aa")
                     .withField(StandardField.AUTHOR, "Navyasree Kovakkuni and Federico Lelli and Pierre-alain Duc and M{\\'e}d{\\'e}ric Boquien and Jonathan Braine and Elias Brinks and Vassilis Charmandaris and Francoise Combes and Jeremy Fensch and Ute Lisenfeld and Stacy McGaugh and J. Chris Mihos and Marcel. S. Pawlowski and Yves. Revaz and Peter. M. Weilbacher")
                     .withField(new UnknownField("date-added"), "2023-09-14 20:09:12 +0200")
                     .withField(new UnknownField("date-modified"), "2023-09-14 20:09:12 +0200")
                     .withField(StandardField.EPRINT, "2309.06478")
                     .withField(StandardField.MONTH, "09")
                     .withField(StandardField.TITLE, "Molecular and Ionized Gas in Tidal Dwarf Galaxies: The Spatially Resolved Star-Formation Relation")
                     .withField(StandardField.URL, "https://arxiv.org/pdf/2309.06478.pdf")
                     .withField(StandardField.YEAR, "2023")
                     .withField(new UnknownField("bdsk-url-1"), "https://arxiv.org/abs/2309.06478")
                     .withField(StandardField.FILE, ":../../Downloads/2309.06478.pdf:");

        ParserResult result = parser.parse(Reader.of("""
                @article{Kovakkuni:2023aa,
                    author = {Navyasree Kovakkuni and Federico Lelli and Pierre-alain Duc and M{\\'e}d{\\'e}ric Boquien and Jonathan Braine and Elias Brinks and Vassilis Charmandaris and Francoise Combes and Jeremy Fensch and Ute Lisenfeld and Stacy McGaugh and J. Chris Mihos and Marcel. S. Pawlowski and Yves. Revaz and Peter. M. Weilbacher},
                    date-added = {2023-09-14 20:09:12 +0200},
                    date-modified = {2023-09-14 20:09:12 +0200},
                    eprint = {2309.06478},
                    month = {09},
                    title = {Molecular and Ionized Gas in Tidal Dwarf Galaxies: The Spatially Resolved Star-Formation Relation},
                    url = {https://arxiv.org/pdf/2309.06478.pdf},
                    year = {2023},
                    bdsk-file-1 = {YnBsaXN0MDDSAQIDBFxyZWxhdGl2ZVBhdGhZYWxpYXNEYXRhXxAeLi4vLi4vRG93bmxvYWRzLzIzMDkuMDY0NzgucGRmTxEBUgAAAAABUgACAAAMTWFjaW50b3NoIEhEAAAAAAAAAAAAAAAAAAAA4O/yLkJEAAH/////DjIzMDkuMDY0NzgucGRmAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAP/////hKRkeAAAAAAAAAAAAAgACAAAKIGN1AAAAAAAAAAAAAAAAAAlEb3dubG9hZHMAAAIAKy86VXNlcnM6Y2hyaXN0b3BoczpEb3dubG9hZHM6MjMwOS4wNjQ3OC5wZGYAAA4AHgAOADIAMwAwADkALgAwADYANAA3ADgALgBwAGQAZgAPABoADABNAGEAYwBpAG4AdABvAHMAaAAgAEgARAASAClVc2Vycy9jaHJpc3RvcGhzL0Rvd25sb2Fkcy8yMzA5LjA2NDc4LnBkZgAAEwABLwAAFQACABH//wAAAAgADQAaACQARQAAAAAAAAIBAAAAAAAAAAUAAAAAAAAAAAAAAAAAAAGb},
                    bdsk-url-1 = {https://arxiv.org/abs/2309.06478}}
                    }
                """));
        BibDatabase database = result.getDatabase();

        assertEquals(List.of(expectedEntry), database.getEntries());
    }

    @Test
    void parseInvalidBibDeskFilesResultsInWarnings() throws IOException {
        // the first entry is invalid base 64, the second entry is correct plist format and contains the key at index4 in the plist array
        String entries = """
                @Article{Test2017,
                    bdsk-file-1 = {////=},
                }

                @Article{Test2,
                   bdsk-file-1 = {YnBsaXN0MDDUAQIDBAUGJCVYJHZlcnNpb25YJG9iamVjdHNZJGFyY2hpdmVyVCR0b3ASAAGGoKgHCBMUFRYaIVUkbnVsbNMJCgsMDxJXTlMua2V5c1pOUy5vYmplY3RzViRjbGFzc6INDoACgAOiEBGABIAFgAdccmVsYXRpdmVQYXRoWWFsaWFzRGF0YV8QVi4uLy4uLy4uL1BhcGVycy9Bc2hlaW0yMDA1IFRoZSBHZW9ncmFwaHkgb2YgSW5ub3ZhdGlvbiBSZWdpb25hbCBJbm5vdmF0aW9uIFN5c3RlbXMucGRm0hcLGBlXTlMuZGF0YU8RAkoAAAAAAkoAAgAADE1hY2ludG9zaCBIRAAAAAAAAAAAAAAAAAAAAM6T/wtIKwAAACI+9B9Bc2hlaW0yMDA1IFRoZSBHZW9nciMyMjQ4QzkucGRmAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAIkjJw6jvRAAAAAAAAAAAAAMAAgAACSAAAAAAAAAAAAAAAAAAAAAGUGFwZXJzABAACAAAzpPw+wAAABEACAAAw6jhNAAAAAEAEAAiPvQAIjTXACHV2wAHw2AAAgBQTWFjaW50b3NoIEhEOlVzZXJzOgBpbGlwcGVydDoARG9jdW1lbnRzOgBQYXBlcnM6AEFzaGVpbTIwMDUgVGhlIEdlb2dyIzIyNDhDOS5wZGYADgCOAEYAQQBzAGgAZQBpAG0AMgAwADAANQAgAFQAaABlACAARwBlAG8AZwByAGEAcABoAHkAIABvAGYAIABJAG4AbgBvAHYAYQB0AGkAbwBuACAAUgBlAGcAaQBvAG4AYQBsACAASQBuAG4AbwB2AGEAdABpAG8AbgAgAFMAeQBzAHQAZQBtAHMALgBwAGQAZgAPABoADABNAGEAYwBpAG4AdABvAHMAaAAgAEgARAASAGZVc2Vycy9pbGlwcGVydC9Eb2N1bWVudHMvUGFwZXJzL0FzaGVpbTIwMDUgVGhlIEdlb2dyYXBoeSBvZiBJbm5vdmF0aW9uIFJlZ2lvbmFsIElubm92YXRpb24gU3lzdGVtcy5wZGYAEwABLwAAFQACAA///wAAgAbSGxwdHlokY2xhc3NuYW1lWCRjbGFzc2VzXU5TTXV0YWJsZURhdGGjHR8gVk5TRGF0YVhOU09iamVjdNIbHCIjXE5TRGljdGlvbmFyeaIiIF8QD05TS2V5ZWRBcmNoaXZlctEmJ1Ryb290gAEACAARABoAIwAtADIANwBAAEYATQBVAGAAZwBqAGwAbgBxAHMAdQB3AIQAjgDnAOwA9ANCA0QDSQNUA10DawNvA3YDfwOEA5EDlAOmA6kDrgAAAAAAAAIBAAAAAAAAACgAAAAAAAAAAAAAAAAAAAOw},
                },
                """;
        ParserResult result = parser.parse(Reader.of(entries));

        BibEntry firstEntry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("Test2017");
        BibEntry secondEntry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("Test2")
                .withFiles(List.of(new LinkedFile("", "../../../Papers/Asheim2005 The Geography of Innovation Regional Innovation Systems.pdf", "")));

        assertEquals(List.of(firstEntry, secondEntry), result.getDatabase().getEntries());
    }

    // [utest->req~import.bibtex.merge-conflict-markers~1]
    @ParameterizedTest
    @MethodSource
    void mergeConflictMarkersResultInAnErrorMessage(String fileContent) throws IOException {
        ParserResult result = parser.parse(Reader.of(fileContent));

        assertEquals(List.of("Found a merge conflict marker in line 3. Please resolve the conflict in the file before opening it."), result.warnings());
        assertTrue(result.isInvalid());
        assertEquals(List.of(), result.getDatabase().getEntries());
    }

    static Stream<String> mergeConflictMarkersResultInAnErrorMessage() {
        return Stream.of(
                // conflict inside an entry
                """
                        @Article{first,
                          author = {Author},
                        <<<<<<< HEAD:test.bib
                          title = {Title},
                        =======
                          title = {My title},
                        >>>>>>> 77976da35a11db4580b80ae27e8d65caf5208086:test.bib
                        }
                        """,
                // conflict spanning whole entries
                """
                        @Article{first,
                        }
                        <<<<<<< HEAD
                        @Article{second,
                        }
                        =======
                        @Article{third,
                        }
                        >>>>>>> other
                        """,
                // conflict inside a preamble, which the parser otherwise recovers from
                """
                        @Preamble{"first
                        second
                        <<<<<<< HEAD
                        third
                        =======
                        other
                        >>>>>>> other
                        "}
                        """,
                // conflict inside an @Comment, which the parser otherwise reads as plain text
                """
                        @Comment{first
                        second
                        <<<<<<< HEAD
                        third
                        }
                        """,
                // conflict inside a quoted field value
                """
                        @Article{first,
                          author = "Author
                        <<<<<<< HEAD
                        Another",
                        }
                        """,
                // diff3 style conflict, reported at its "<<<<<<<" line
                """
                        @Article{first,
                        }
                        <<<<<<< HEAD
                        @Article{second,
                        }
                        ||||||| base
                        @Article{base,
                        }
                        =======
                        @Article{third,
                        }
                        >>>>>>> other
                        """,
                // botched merge with longer runs, https://github.com/JabRef/jabref/issues/9167
                """
                        @Article{first,
                        }
                        <<<<<<<<<<< HEAD
                        @Article{second,
                        }
                        >>>>>>>>>>> other
                        """);
    }

    /// The parser peeks (reads and unreads) while scanning a quoted value, so a character must not be counted twice.
    @ParameterizedTest
    @ValueSource(strings = {"<<<<", "<<<<<", "<<<<<<", ">>>>", ">>>>>", ">>>>>>"})
    void runShorterThanAConflictMarkerIsKept(String shortRun) throws IOException {
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.COMMENT, "line one\n" + shortRun + " quoted mail\nline two");

        ParserResult result = parser.parse(Reader.of("""
                @Article{test,
                  comment = "line one
                %s quoted mail
                line two",
                }
                """.formatted(shortRun)));

        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void lineOfSevenPipesIsNoConflictMarker() throws IOException {
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.COMMENT, "line one\n|||||||\nline two");

        ParserResult result = parser.parse(Reader.of("""
                @Article{test,
                  comment = {line one
                |||||||
                line two},
                }
                """));

        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }

    @Test
    void lineOfSevenEqualSignsIsNoConflictMarker() throws IOException {
        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.COMMENT, "line one\n=======\nline two");

        ParserResult result = parser.parse(Reader.of("""
                @Article{test,
                  comment = {line one
                =======
                line two},
                }
                """));

        assertEquals(List.of(expected), result.getDatabase().getEntries());
    }
}
