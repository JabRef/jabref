package org.jabref.logic.integrity;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.jabref.logic.formatter.bibtexfields.EscapeDollarSignFormatter;
import org.jabref.logic.formatter.bibtexfields.EscapePercentSignFormatter;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UserSpecificCommentField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

// [utest->req~entry-editor.latex-special-characters~6]
@NullMarked
@ResourceLock("Localization.lang")
class LatexSpecialCharacterCheckerTest {

    private final BibDatabase database = new BibDatabase();
    private final LatexSpecialCharacterChecker checker = new LatexSpecialCharacterChecker(database);

    @Test
    void checksAfterManyUnterminatedVerbatimCommandsWithDistinctDelimiters() {
        String verbatimCommands = IntStream.range(0xF0000, 0xF0000 + 12_000)
                                           .mapToObj(delimiter -> "\\verb" + Character.toString(delimiter))
                                           .collect(Collectors.joining());
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, verbatimCommands + " and 60%");

        assertExpectedMessages(List.of("Found 1 unescaped '%'"), entry, StandardField.TITLE, checker.check(entry));
    }

    @Test
    void providesFixerForPercentAndDollarSigns() {
        BibEntry entry = new BibEntry()
                .withField(StandardField.TITLE, "50% of $100");

        List<IntegrityMessage> messages = checker.check(entry);

        assertEquals(2, messages.size());
        IntegrityMessage percentMessage = messages.stream()
                                                  .filter(msg -> msg.message().contains("'%'"))
                                                  .findFirst()
                                                  .orElseThrow();
        IntegrityMessage dollarMessage = messages.stream()
                                                 .filter(msg -> msg.message().contains("'$'"))
                                                 .findFirst()
                                                 .orElseThrow();

        assertInstanceOf(EscapePercentSignFormatter.class, percentMessage.fixer());
        assertInstanceOf(EscapeDollarSignFormatter.class, dollarMessage.fixer());
    }

    @Test
    void providesNoFixerForCitationKeyPercentOrUnsupportedCharacters() {
        BibEntry entry = new BibEntry()
                .withField(StandardField.NOTE, "\\cite{Smith%2020}")
                .withField(StandardField.TITLE, "Salt & Pepper");

        List<IntegrityMessage> messages = checker.check(entry);

        assertEquals(2, messages.size());
        messages.forEach(msg -> assertNull(msg.fixer()));
    }

    private void assertExpectedMessages(List<String> expectedMessages, BibEntry entry, Field field, List<IntegrityMessage> actualMessages) {
        assertEquals(expectedMessages.size(), actualMessages.size());
        for (int i = 0; i < expectedMessages.size(); i++) {
            String expectedMessage = expectedMessages.get(i);
            IntegrityMessage actual = actualMessages.get(i);
            assertEquals(expectedMessage, actual.message());
            assertEquals(entry, actual.entry());
            assertEquals(field, actual.field());
            if (expectedMessage.matches("Found \\d+ unescaped '%'.*")) {
                assertInstanceOf(EscapePercentSignFormatter.class, actual.fixer());
            } else if (expectedMessage.matches("Found \\d+ unescaped '\\$'.*")) {
                assertInstanceOf(EscapeDollarSignFormatter.class, actual.fixer());
            } else {
                assertNull(actual.fixer());
            }
        }
    }

    @ParameterizedTest
    @MethodSource("provideBiblatexInlineUrls")
    void checksBiblatexInlineUrls(Field field, String value, List<String> expectedMessages) {
        BibDatabaseContext context = new BibDatabaseContext(database);
        context.setMode(BibDatabaseMode.BIBLATEX);
        BibEntry entry = new BibEntry().withField(field, value);

        assertExpectedMessages(expectedMessages, entry, field, new LatexSpecialCharacterChecker(context).check(entry));
    }

    private static Stream<Arguments> provideBiblatexInlineUrls() {
        return Stream.of(
                Arguments.of(StandardField.TITLE, "\\url{https://example.org/{file}%20name#chapter_a?x=1&y=$2}",
                        List.of("Found 1 unescaped '%' in inline URLs", "Found 1 unescaped '#' in inline URLs")),
                Arguments.of(StandardField.NOTE, "\\url|https://example.org/file%20name#chapter|",
                        List.of("Found 1 unescaped '%' in inline URLs", "Found 1 unescaped '#' in inline URLs")),
                Arguments.of(StandardField.TITLE, "\\nolinkurl|https://example.org/file#part#|",
                        List.of("Found 2 unescaped '#' in inline URLs")),
                Arguments.of(StandardField.TITLE, "\\url#https://example.org#",
                        List.of("Use braces or '|' instead of '#' as an inline URL delimiter")),
                Arguments.of(StandardField.TITLE, "\\nolinkurl%https://example.org/file#part%",
                        List.of("Use braces or '|' instead of '%' as an inline URL delimiter", "Found 1 unescaped '#' in inline URLs")),
                Arguments.of(StandardField.TITLE, "\\url|https://example.org|", List.of()),
                Arguments.of(StandardField.TITLE, "\\href{https://example.org/file%20name}{A_B}",
                        List.of("Found 1 unescaped '_'", "Found 1 unescaped '%' in inline URLs")),
                Arguments.of(StandardField.TITLE, "\\href[page=1]{https://example.org/file%20name#chapter_a}{A_B}",
                        List.of("Found 1 unescaped '_'", "Found 1 unescaped '%' in inline URLs", "Found 1 unescaped '#' in inline URLs")),
                Arguments.of(StandardField.TITLE, "\\href[page=1 text_with_underscores",
                        List.of("Found 2 unescaped '_'")),
                Arguments.of(StandardField.TITLE, "\\url{https://example.org/file\\%20name\\#chapter}", List.of()),
                Arguments.of(StandardField.TITLE, "\\url|https://example.org/file\\%20name\\#chapter|", List.of()),
                Arguments.of(StandardField.TITLE, "\\verb|https://example.org/file%20name#chapter|", List.of()),
                Arguments.of(StandardField.URL, "https://example.org/file%20name#chapter", List.of()));
    }

    @ParameterizedTest
    @MethodSource("provideAcceptedInputs")
    void acceptsAllowedInputs(Field field, String value) {
        BibEntry entry = new BibEntry().withField(field, value);
        assertEquals(List.of(), checker.check(entry));
    }

    private static Stream<Arguments> provideAcceptedInputs() {
        return Stream.of(
                Arguments.of(StandardField.TITLE, "No ampersand at all"),
                Arguments.of(StandardField.FOREWORD, "Properly escaped \\&"),
                Arguments.of(StandardField.AUTHOR, "\\& Multiple properly escaped \\&"),
                Arguments.of(StandardField.BOOKTITLE, "\\\\\\& With multiple backslashes"),
                Arguments.of(StandardField.COMMENT, "\\\\\\& With multiple backslashes multiple times \\\\\\\\\\&"),
                Arguments.of(StandardField.NOTE, "In the \\& middle of \\\\\\& something"),
                Arguments.of(StandardField.FILE, "one & another.pdf"),
                Arguments.of(StandardField.URL, "https://example.org?key=value&key2=value2"),
                Arguments.of(StandardField.TITLE, "No percent sign at all"),
                Arguments.of(StandardField.TITLE, "\\".repeat(50_000)),
                Arguments.of(StandardField.TITLE, "Properly escaped 50\\%"),
                Arguments.of(StandardField.ABSTRACT, "\\% Multiple properly escaped \\%"),
                Arguments.of(StandardField.BOOKTITLE, "\\\\\\% With three backslashes"),
                Arguments.of(StandardField.URL, "https://example.com/my%20paper.pdf"),
                Arguments.of(StandardField.PDF, "my%20paper.pdf"),
                Arguments.of(StandardField.PS, "my%20paper.ps"),
                Arguments.of(StandardField.GROUPS, "machine_learning"),
                Arguments.of(StandardField.OWNER, "john_doe"),
                Arguments.of(StandardField.TITLE, "\\verb|100% literal|"),
                Arguments.of(StandardField.TITLE, "\\verb*+100% literal+"),
                Arguments.of(StandardField.TITLE, "\\url{https://example.org/file%20name}"),
                Arguments.of(StandardField.TITLE, "\\url|https://example.org/file%20name#chapter|"),
                Arguments.of(StandardField.TITLE, "\\nolinkurl{https://example.org/file%20name}"),
                Arguments.of(StandardField.TITLE, "\\verb|%&_$$|"),
                Arguments.of(StandardField.TITLE, "\\url{https://example.org/my_file?a=$1&b=%20}"),
                Arguments.of(StandardField.TITLE, "\\url{https://example.org/{file}%20name#section}"),
                Arguments.of(StandardField.TITLE, "$\\begin{array}{cc}a_1&b_2\\end{array}$"),
                Arguments.of(StandardField.TITLE, "\\[\\begin{array}{cc}a_1&b_2\\end{array}\\]"),
                Arguments.of(StandardField.NOTE, "\\begin{tabular}{cc}A & $x_1$ \\\\ C & D\\end{tabular}"),
                Arguments.of(StandardField.NOTE, "\\begin{tabular*}{10em}{cc}A & B\\end{tabular*}"),
                Arguments.of(StandardField.TITLE, "$\\text{file\\_name and $x_1$}_2$"),
                Arguments.of(StandardField.TITLE, "Issue \\#3"),
                Arguments.of(StandardField.TITLE, "Literal \\#unknown\\#"),
                Arguments.of(StandardField.TITLE, "\\verb|#unknown#|"),
                Arguments.of(StandardField.TITLE, "\\begin{verbatim*}\nx_y # & $\n\\end{verbatim*}"),
                Arguments.of(StandardField.NOTE, "See \\cite[see][p. 10]{Smith_2020}"),
                Arguments.of(StandardField.TITLE, "\\ensuremath{{x_1}_2}"),
                Arguments.of(StandardField.MONTH, "#jan#"),
                Arguments.of(StandardField.TITLE, "Price \\$5 and file\\_name"),
                Arguments.of(StandardField.TITLE, "$x_1$ and $$y_2$$"),
                Arguments.of(StandardField.TITLE, "$x_1$$y_2$"),
                Arguments.of(StandardField.TITLE, "\\(x_1\\) and \\[y_2\\]"),
                Arguments.of(StandardField.TITLE, "\\begin{align*} x_1 &= y_2 \\end{align*}"),
                Arguments.of(StandardField.TITLE, "\\begin {equation} x_1 \\end {equation}"),
                Arguments.of(InternalField.KEY_FIELD, "cite_key"),
                Arguments.of(StandardField.COMMENT, "50% unescaped in comment is fine"),
                Arguments.of(new UserSpecificCommentField("test"), "100% fine in user comment")
        );
    }

    @ParameterizedTest
    @MethodSource("provideUnacceptedInputs")
    void rejectsDisallowedInputs(String expectedMessage, Field field, String value) {
        BibEntry entry = new BibEntry().withField(field, value);
        assertExpectedMessages(List.of(expectedMessage), entry, field, checker.check(entry));
    }

    @ParameterizedTest
    @MethodSource("provideStringReferences")
    void checksResolvedStrings(Field field, String definition, String value, List<String> expectedMessages) {
        database.addString(new BibtexString("example", definition));
        BibEntry entry = new BibEntry().withField(field, value);

        assertExpectedMessages(expectedMessages, entry, field, checker.check(entry));
    }

    private static Stream<Arguments> provideStringReferences() {
        return Stream.of(
                Arguments.of(StandardField.TITLE, "50%", "#example#", List.of("Found 1 unescaped '%'")),
                Arguments.of(StandardField.TITLE, "50", "#example#%", List.of("Found 1 unescaped '%'")),
                Arguments.of(StandardField.TITLE, "50%", "Before\n#example#\nafter", List.of("Found 1 unescaped '%'")),
                Arguments.of(StandardField.TITLE, "clean", "#EXAMPLE# and #example#", List.of()),
                Arguments.of(StandardField.TITLE, "Issue #3", "#example#", List.of("Found 1 unescaped '#'")),
                Arguments.of(StandardField.TITLE, "Issue \\#3", "#example#", List.of()),
                Arguments.of(StandardField.TITLE, "#missing#", "#example#", List.of("Undefined BibTeX string 'missing'")),
                Arguments.of(StandardField.TITLE, "50%", "Issue #3 and #example#", List.of("Found 1 unescaped '#'", "Found 1 unescaped '%'")),
                Arguments.of(StandardField.TITLE, "50%", "\\#example\\#", List.of()),
                Arguments.of(StandardField.JOURNAL, "J. Comput. Sci.", "#example#", List.of()),  // spellchecker:disable-line
                Arguments.of(StandardField.JOURNAL, "Journal #3", "#example#", List.of("Found 1 unescaped '#'")),
                Arguments.of(StandardField.JOURNAL, "Science & Technology", "#example#", List.of("Found 1 unescaped '&'")));
    }

    private static Stream<Arguments> provideUnacceptedInputs() {
        return Stream.of(
                Arguments.of("Found 1 unescaped '&'", StandardField.SUBTITLE, "A single &"),
                Arguments.of("Found 2 unescaped '&'", StandardField.ABSTRACT, "Multiple \\\\& not properly & escaped"),
                Arguments.of("Found 1 unescaped '&'", StandardField.AUTHOR, "To many backslashes \\\\&"),
                Arguments.of("Found 2 unescaped '&'", StandardField.LABEL, "\\\\\\\\& Multiple times \\\\& multiple backslashes"),
                Arguments.of("Found 1 unescaped '&'", StandardField.TITLE, "Jack \\& Jill & more"),
                Arguments.of("Found 4 unescaped '&'", StandardField.AFTERWORD, "May the force be with you & live long \\\\& prosper \\& to infinity \\\\\\& beyond & assemble \\\\\\\\& excelsior!"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE, "50% accuracy"),
                Arguments.of("Found 2 unescaped '%'", StandardField.ABSTRACT, "From 10% to 90%"),
                Arguments.of("Found 1 unescaped '%'", StandardField.NOTE, "10\\% escaped and 20% unescaped"),
                Arguments.of("Found 1 unescaped '%'", StandardField.BOOKTITLE, "\\\\% With two backslashes"),
                Arguments.of("Found 2 unescaped '%'", StandardField.TITLE, "\\\\% First and \\\\\\\\% second"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE, "\\verb|100% literal| and 50%"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE, "\\url{https://example.org/file%20name} and 50%"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE, "\\href{https://example.org/{file}%20name}{50%}"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE,
                        "\\url{".repeat(10_000) + "\\url{https://example.org/{file}%20name} and 50%"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE, "\\\\verb|100% literal|"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE, "\\verb|100% with no closing delimiter"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE, "\\verb% with no closing delimiter"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE, "\\verb|100%\n| closes on a different line"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE, "$x_1 = 100%$"),
                Arguments.of("Found 1 unescaped '$'", StandardField.TITLE, "Price $5"),
                Arguments.of("Found 1 unescaped '$'", StandardField.TITLE, "Formula $$x_1"),
                Arguments.of("Found 1 unescaped '$'", StandardField.TITLE, "\\(x$y\\)"),
                Arguments.of("Found 1 unescaped '_'", StandardField.TITLE, "$x_1$ and file_name"),
                Arguments.of("Found 1 unescaped '_'", StandardField.TITLE, "\\begin {equation} x_1 \\end{equation} and file_name"),
                Arguments.of("Found 1 unescaped '_'", StandardField.TITLE, "$\\text{{file_name}}_2$"),
                Arguments.of("Found 1 unescaped '&'", StandardField.TITLE, "$\\begin{array}{c}\\text{A&B}\\end{array}$"),
                Arguments.of("Found 1 unescaped '&'", StandardField.NOTE, "\\begin{tabular}{cc}A & B\\end{tabular} and C & D"),
                Arguments.of("Found 1 unescaped '&'", StandardField.NOTE, "\\begin{tabular}{cc}{A & B} & C\\end{tabular}"),
                Arguments.of("Found 1 unescaped '_'", StandardField.NOTE, "\\begin{tabular}{cc}file_name & $x_1$\\end{tabular}"),
                Arguments.of("Found 1 unescaped '&'", StandardField.TITLE, "\\begin{gather}a&b\\end{gather}"),
                Arguments.of("Found 1 unescaped '_'", StandardField.TITLE, "\\ensuremath{x_1} and file_name"),
                Arguments.of("Found 1 unescaped '_'", StandardField.NOTE, "\\cite[see {this}][note_text]{Smith_2020}"),
                Arguments.of("Percent signs in citation, reference, or label keys (1). Rename the keys and update their references",
                        StandardField.NOTE, "\\cite{Smith%2020}"),
                Arguments.of("Percent signs in citation, reference, or label keys (2). Rename the keys and update their references",
                        StandardField.NOTE, "\\label{Smith\\%2020} and \\ref{Smith\\%2020}"),
                Arguments.of("Found 1 unescaped '_'", StandardField.NOTE,
                        "\\cite[".repeat(10_000) + "\\cite{Smith_2020} and file_name"),
                Arguments.of("Found 1 unescaped '%'", StandardField.TITLE, "\\begin{verbatim}\n50%\n\\end{verbatim}\n60%"),
                Arguments.of("Found 1 unescaped '#'", StandardField.MONTH, "#jan"),
                Arguments.of("Found 2 unescaped '#'", StandardField.TITLE, "Issue #3 and #4"),
                Arguments.of("Found 2 unescaped '#'", StandardField.TITLE, "Issue #3#"),
                Arguments.of("Found 2 unescaped '#'", StandardField.TITLE, "Issue #2024edition#"),
                Arguments.of("Undefined BibTeX string '２０２４edition'", StandardField.TITLE, "#２０２４edition#"),
                Arguments.of("Undefined BibTeX string 'undefined'", StandardField.TITLE, "#undefined#"),
                Arguments.of("Undefined BibTeX string 'undefined'", StandardField.TITLE, "\\#literal#undefined#"),
                Arguments.of("Undefined BibTeX string 'journal_name'", StandardField.JOURNALTITLE, "#journal_name#"),
                Arguments.of("Found 2 unescaped '_'", StandardField.TITLE, "file_name and second_file")
        );
    }
}
