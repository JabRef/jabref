package org.jabref.logic.integrity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.citationkeypattern.CitationKeyGeneratorTestUtils;
import org.jabref.logic.formatter.bibtexfields.EscapeDollarSignFormatter;
import org.jabref.logic.formatter.bibtexfields.EscapePercentSignFormatter;
import org.jabref.logic.journals.JournalAbbreviationLoader;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.IEEETranEntryType;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.metadata.MetaData;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import uk.ac.ed.ph.snuggletex.definitions.CoreErrorCode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/// This class tests the Integrity Checker as a whole.
/// Aspects are: selected fields, issues arising in a complete BibTeX entry, ... When testing a checker works with a certain input,
/// this test has to go to a test belonging to the respective checker. See PersonNamesCheckerTest for an example test.
@ResourceLock("Localization.lang")
class IntegrityCheckTest {

    @Test
    void bibTexAcceptsStandardEntryType() {
        assertCorrect(withMode(createContext(StandardField.TITLE, "sometitle", StandardEntryType.Article), BibDatabaseMode.BIBTEX));
    }

    @Test
    void bibTexDoesNotAcceptIEEETranEntryType() {
        assertWrong(withMode(createContext(StandardField.TITLE, "sometitle", IEEETranEntryType.Patent), BibDatabaseMode.BIBTEX));
    }

    @Test
    void bibLaTexAcceptsIEEETranEntryType() {
        assertCorrect(withMode(createContext(StandardField.TITLE, "sometitle", IEEETranEntryType.Patent), BibDatabaseMode.BIBLATEX));
    }

    @Test
    void bibLaTexAcceptsStandardEntryType() {
        assertCorrect(withMode(createContext(StandardField.TITLE, "sometitle", StandardEntryType.Article), BibDatabaseMode.BIBLATEX));
    }

    // [utest->req~entry-editor.latex-special-characters~6]
    @ParameterizedTest
    @MethodSource("provideLatexDiagnostics")
    void reportsExpectedLatexDiagnostics(String title, List<String> messages) {
        BibDatabaseContext context = createContext(StandardField.TITLE, title);
        BibEntry entry = context.getDatabase().getEntries().getFirst();

        assertEquals(messages.stream()
                             .map(message -> new IntegrityMessage(message, entry, StandardField.TITLE,
                                     message.contains("'$'") ? new EscapeDollarSignFormatter() : null))
                             .toList(), createChecker(context).check());
    }

    @Test
    void reportsUnderscoreOnceInResolvedBibTeXString() {
        BibDatabaseContext context = createContext(StandardField.TITLE, "#example#");
        context.getDatabase().addString(new BibtexString("example", "$\\mbox{file_name}$"));
        BibEntry entry = context.getDatabase().getEntries().getFirst();

        assertEquals(List.of(new IntegrityMessage("Found 1 unescaped '_'", entry, StandardField.TITLE)), createChecker(context).check());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\\href{https://example.org/file%20name}{Link}",
            "\\href[page=1]{https://example.org/file%20name}{Link}"
    })
    void reportsUnsafeInlineUrlInBiblatexTitle(String title) {
        BibDatabaseContext context = withMode(
                createContext(StandardField.TITLE, title),
                BibDatabaseMode.BIBLATEX);
        BibEntry entry = context.getDatabase().getEntries().getFirst();

        assertEquals(List.of(
                        new IntegrityMessage("contains a URL", entry, StandardField.TITLE),
                        new IntegrityMessage("Found 1 unescaped '%' in inline URLs", entry, StandardField.TITLE, new EscapePercentSignFormatter())),
                createChecker(context).check());
    }

    @ParameterizedTest
    @MethodSource("provideNonLatexMetadata")
    void skipsLatexChecksForMetadataAndLegacyPaths(Field field, String value) {
        assertEquals(List.of(), createChecker(createContext(field, value)).check());
    }

    private static Stream<Arguments> provideNonLatexMetadata() {
        return Stream.of(
                Arguments.of(StandardField.GROUPS, "machine_learning"),
                Arguments.of(StandardField.OWNER, "john_doe"),
                Arguments.of(StandardField.PDF, "paper_v2.pdf"),
                Arguments.of(StandardField.PS, "paper_v2.ps"));
    }

    @Test
    void acceptsTableCellSeparatorsInBibliographyNote() {
        BibDatabaseContext context = createContext(StandardField.NOTE, "\\begin{tabular}{cc} A & B \\\\ C & D \\end{tabular}");

        assertEquals(List.of(), createChecker(context).check());
    }

    private static IntegrityCheck createChecker(BibDatabaseContext context) {
        return new IntegrityCheck(context,
                mock(FilePreferences.class),
                CitationKeyGeneratorTestUtils.getInstanceForTesting(),
                JournalAbbreviationLoader.loadBuiltInRepository(),
                false);
    }

    private static Stream<Arguments> provideLatexDiagnostics() {
        String textScriptError = LatexIntegrityChecker.errorMessageFormatHelper(CoreErrorCode.TTEM03);
        return Stream.of(
                Arguments.of("file_name", List.of("Found 1 unescaped '_'")),
                Arguments.of("Price $5", List.of("Found 1 unescaped '$'")),
                Arguments.of("Formula $$x_1", List.of("Found 1 unescaped '$'")),
                Arguments.of("$1+1=2$$", List.of("Found 1 unescaped '$'")),
                Arguments.of("\\(x$y\\)", List.of("Found 1 unescaped '$'")),
                Arguments.of("$a$$b$ and x^2", List.of(textScriptError)),
                Arguments.of("file_name and x^2", List.of("Found 1 unescaped '_'", textScriptError)),
                Arguments.of("$\\mbox{file_name}$", List.of("Found 1 unescaped '_'")),
                Arguments.of("$\\textrm{file_name}$", List.of("Found 1 unescaped '_'")),
                Arguments.of("$\\textbf{file_name}$", List.of("Found 1 unescaped '_'")),
                Arguments.of("$\\textup{file\\_name}$", List.of()),
                Arguments.of("$\\fbox{file_name}$", List.of(textScriptError)),
                Arguments.of("file_name and $\\fbox{other_name}$", List.of("Found 1 unescaped '_'", textScriptError)),
                Arguments.of("\\begin{verbatim}\nx_y # 50%\n\\end{verbatim}", List.of()),
                Arguments.of("See \\cite{Smith_2020} and \\ref{sec_intro}\\label{sec_intro}", List.of()),
                Arguments.of("See \\cite[note_text]{Smith_2020}", List.of("Found 1 unescaped '_'")),
                Arguments.of("\\begin{equation}a&b\\end{equation}", List.of("Found 1 unescaped '&'")),
                Arguments.of("$\\begin{smallmatrix}a&b\\end{smallmatrix}$", List.of()),
                Arguments.of("\\ensuremath{x_1} bounds", List.of()));
    }

    @ParameterizedTest
    @MethodSource("provideCorrectFormat")
    void authorNameChecksCorrectFormat(String input) {
        for (Field field : FieldFactory.getPersonNameFields()) {
            assertCorrect(withMode(createContext(field, input), BibDatabaseMode.BIBLATEX));
        }
    }

    @ParameterizedTest
    @MethodSource("provideIncorrectFormat")
    void authorNameChecksIncorrectFormat(String input) {
        for (Field field : FieldFactory.getPersonNameFields()) {
            assertWrong(withMode(createContext(field, input), BibDatabaseMode.BIBLATEX));
        }
    }

    private static Stream<String> provideCorrectFormat() {
        return Stream.of("", "Knuth", "Donald E. Knuth and Kurt Cobain and A. Einstein", "   Knuth, Donald E. ");
    }

    private static Stream<String> provideIncorrectFormat() {
        return Stream.of("Knuth, Donald E. and Kurt Cobain and A. Einstein",
                ", and Kurt Cobain and A. Einstein", "Donald E. Knuth and Kurt Cobain and ,",
                "and Kurt Cobain and A. Einstein", "Donald E. Knuth and Kurt Cobain and");
    }

    @Test
    void fileChecks() {
        MetaData metaData = mock(MetaData.class);
        Mockito.when(metaData.getLibrarySpecificFileDirectory()).thenReturn(Optional.of("."));
        Mockito.when(metaData.getUserFileDirectory(any(String.class))).thenReturn(Optional.empty());
        // FIXME: must be set as checkBibtexDatabase only activates title checker based on database mode
        Mockito.when(metaData.getMode()).thenReturn(Optional.of(BibDatabaseMode.BIBTEX));

        // Code run in jablib subfolder. The root of the repository contains "README.md"
        assertCorrect(createContext(StandardField.FILE, ":../README.md:markdown", metaData));
        assertCorrect(createContext(StandardField.FILE, "Readme of JabRef:../README.md:markdown", metaData));
        assertWrong(createContext(StandardField.FILE, ":NotFoundFileNameWithoutExtension:PDF", metaData));
    }

    @Test
    void fileCheckFindsFilesRelativeToBibFile(@TempDir Path testFolder) throws IOException {
        Path bibFile = testFolder.resolve("lit.bib");
        Files.createFile(bibFile);
        Path pdfFile = testFolder.resolve("file.pdf");
        Files.createFile(pdfFile);

        BibDatabaseContext databaseContext = createContext(StandardField.FILE, ":file.pdf:PDF");
        databaseContext.setDatabasePath(bibFile);

        assertCorrect(databaseContext);
    }

    @Test
    void entryIsUnchangedAfterChecks() {
        BibEntry entry = new BibEntry();

        // populate with all known fields
        for (Field field : FieldFactory.getCommonFields()) {
            entry.setField(field, UUID.randomUUID().toString());
        }
        // add a random field
        entry.setField(StandardField.EPRINT, UUID.randomUUID().toString());

        // duplicate entry
        BibEntry clonedEntry = new BibEntry(entry);

        BibDatabase bibDatabase = new BibDatabase();
        bibDatabase.insertEntry(entry);
        BibDatabaseContext context = new BibDatabaseContext(bibDatabase);

        new IntegrityCheck(context,
                mock(FilePreferences.class),
                CitationKeyGeneratorTestUtils.getInstanceForTesting(),
                JournalAbbreviationLoader.loadBuiltInRepository(),
                false)
                .check();

        assertEquals(clonedEntry, entry);
    }

    private BibDatabaseContext createContext(Field field, String value, EntryType type) {
        BibEntry entry = new BibEntry(type)
                .withField(field, value);
        BibDatabase bibDatabase = new BibDatabase();
        bibDatabase.insertEntry(entry);
        return new BibDatabaseContext(bibDatabase);
    }

    private BibDatabaseContext createContext(Field field, String value, MetaData metaData) {
        BibEntry entry = new BibEntry()
                .withField(field, value);
        BibDatabase bibDatabase = new BibDatabase();
        bibDatabase.insertEntry(entry);
        return new BibDatabaseContext(bibDatabase, metaData);
    }

    private BibDatabaseContext createContext(Field field, String value) {
        MetaData metaData = new MetaData();
        metaData.setMode(BibDatabaseMode.BIBTEX);
        return createContext(field, value, metaData);
    }

    private void assertWrong(BibDatabaseContext context) {
        List<IntegrityMessage> messages;

        messages = new IntegrityCheck(context,
                mock(FilePreferences.class),
                CitationKeyGeneratorTestUtils.getInstanceForTesting(),
                JournalAbbreviationLoader.loadBuiltInRepository(),
                false)
                .check();

        assertNotEquals(List.of(), messages);
    }

    private void assertCorrect(BibDatabaseContext context) {
        FilePreferences filePreferencesMock = mock(FilePreferences.class);
        when(filePreferencesMock.shouldStoreFilesRelativeToBibFile()).thenReturn(true);
        List<IntegrityMessage> messages;

        messages = new IntegrityCheck(context,
                filePreferencesMock,
                CitationKeyGeneratorTestUtils.getInstanceForTesting(),
                JournalAbbreviationLoader.loadBuiltInRepository(),
                false)
                .check();

        assertEquals(List.of(), messages);
    }

    private BibDatabaseContext withMode(BibDatabaseContext context, BibDatabaseMode mode) {
        context.setMode(mode);
        return context;
    }
}
