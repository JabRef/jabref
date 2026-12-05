package org.jabref.toolkit.commands;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.toolkit.exception.CliExceptionHandler;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

class JabFixCommandTest extends AbstractJabKitTest {

    private static final String NOTHING_ENABLED = Localization.lang("No mode or rule is enabled, so nothing is checked or fixed. Choose a mode with --mode (%0), and add --save-config to keep it.",
            "whitespace, report, default-save-actions");

    private static final String LATIN_1_LIBRARY = """
            % Encoding: ISO-8859-1

            @Article{mueller2020,
              author = { Müller, Jürgen },
            }
            """;

    private String inputFile;

    @BeforeEach
    void setUpCommand() {
        // The launcher installs this; without it a usage error surfaces as a stack trace and exit code 70.
        commandLine.setExecutionExceptionHandler(new CliExceptionHandler(commandLine.getExecutionExceptionHandler()));
        when(preferences.getFieldPreferences()).thenReturn(new FieldPreferences(true, List.of(), List.of()));
        inputFile = getClassResourceAsFullyQualifiedString("jabfix-sloppy.bib");
    }

    /// Off by default: a library that asks for nothing has nothing done to it, and the run says so,
    /// since the library is still written and the missing repairs are easy to overlook.
    @Test
    void nothingRunsUnlessAModeOrARuleIsEnabled() {
        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", inputFile));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = { Knuth, Donald E. },"), formatted);
        String reported = commandLine.getErrorOutput();
        assertTrue(reported.contains(NOTHING_ENABLED), reported);
    }

    @Test
    void aModeEnablesItsRules() {
        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--mode", "whitespace", inputFile));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = {Knuth, Donald E.},"), formatted);
        String reported = commandLine.getErrorOutput();
        assertFalse(reported.contains(NOTHING_ENABLED), reported);
    }

    @Test
    void anUnknownModeIsAUsageError() {
        assertEquals(CommandLine.ExitCode.USAGE, commandLine.executeToLog("fix", "--mode", "whitespaces", inputFile));

        String errors = commandLine.getErrorOutput();
        assertTrue(errors.contains("Unknown mode: whitespaces."), errors);
    }

    /// The save action goes on being applied, and the library now states it in the one place that
    /// says what is done to it.
    @Test
    void saveConfigMovesTheSaveActionsIntoTheConfiguration() {
        assertEquals(CommandLine.ExitCode.OK,
                commandLine.executeToLog("fix", "--save-config",
                        getClassResourceAsFullyQualifiedString("jabfix-save-actions.bib")));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("title  = {some title},"), formatted);
        assertTrue(formatted.contains("\"title:lower-case\" : \"fix\""), formatted);
        assertFalse(formatted.contains("saveActions"), formatted);
    }

    /// Nothing to store and nothing to move, so the library is not given a configuration.
    @Test
    void saveConfigLeavesALibraryWithNothingToStoreAsItWas() {
        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--save-config", inputFile));

        String formatted = commandLine.getStandardOutput();
        assertFalse(formatted.contains("jabref-meta-0.1.0"), formatted);
    }

    /// Nobody is made to move away from Save Actions: the item stays, and goes on being applied.
    @Test
    void aLibraryKeepsItsSaveActionsUntilItIsConfigured() {
        assertEquals(CommandLine.ExitCode.OK,
                commandLine.executeToLog("fix",
                        getClassResourceAsFullyQualifiedString("jabfix-save-actions.bib")));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("title  = {some title},"), formatted);
        assertTrue(formatted.contains("saveActions"), formatted);
        assertFalse(formatted.contains("jabref-meta-0.1.0"), formatted);
        String reported = commandLine.getErrorOutput();
        assertFalse(reported.contains(NOTHING_ENABLED), reported);
    }

    /// The library says `surrounding-whitespace` only reports, and names no other rule, so the
    /// whitespace around the author survives and is said out loud instead.
    @Test
    void theFormattingBlockOfTheLibraryConfiguresTheRun() {
        assertEquals(CommandLine.ExitCode.OK,
                commandLine.executeToLog("fix", getClassResourceAsFullyQualifiedString("jabfix-configured.bib")));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = { Knuth, Donald E. },"), formatted);
        String reported = commandLine.getErrorOutput();
        assertTrue(reported.contains("[surrounding-whitespace]"), reported);
    }

    /// An option typed for one run outranks what the library says.
    @Test
    void aRuleSwitchedOffBeatsTheFormattingBlockOfTheLibrary() {
        assertEquals(CommandLine.ExitCode.OK,
                commandLine.executeToLog("fix", "--rule", "surrounding-whitespace=off",
                        getClassResourceAsFullyQualifiedString("jabfix-configured.bib")));

        String reported = commandLine.getErrorOutput();
        assertFalse(reported.contains("[surrounding-whitespace]"), reported);
    }

    @Test
    void aRuleSetToFixBeatsTheFormattingBlockOfTheLibrary() {
        assertEquals(CommandLine.ExitCode.OK,
                commandLine.executeToLog("fix", "--rule", "surrounding-whitespace=fix",
                        getClassResourceAsFullyQualifiedString("jabfix-configured.bib")));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = {Knuth, Donald E.},"), formatted);
    }

    /// `--rule` names rules on top of the library's, so a rule only the library names still runs.
    @Test
    void aRuleOptionLeavesTheOtherRulesOfTheLibraryInTheRun() {
        assertEquals(CommandLine.ExitCode.OK,
                commandLine.executeToLog("fix", "--rule", "repeated-whitespace=fix",
                        getClassResourceAsFullyQualifiedString("jabfix-configured.bib")));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = { Knuth, Donald E. },"), formatted);
        String reported = commandLine.getErrorOutput();
        assertTrue(reported.contains("[surrounding-whitespace]"), reported);
    }

    /// A mode is broader than a rule the library names, so the rule goes on doing what the library says.
    @Test
    void aRuleTheLibraryNamesOutranksTheModeOfTheRun() {
        assertEquals(CommandLine.ExitCode.OK,
                commandLine.executeToLog("fix", "--mode", "whitespace",
                        getClassResourceAsFullyQualifiedString("jabfix-configured.bib")));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = { Knuth, Donald E. },"), formatted);
    }

    @Test
    void theModeOfTheRunTakesThePlaceOfTheModeOfTheLibrary(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("reported.bib"), """
                @Comment{jabref-meta-0.1.0
                {
                  "formatting" : {
                    "mode" : "report"
                  }
                }
                }

                @Article{key,
                  author = { Doe, Jane },
                }
                """);

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--mode", "whitespace", library.toString()));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = {Doe, Jane},"), formatted);
        assertTrue(formatted.contains("\"mode\" : \"report\""), formatted);
    }

    /// The rules of a run are not what the library says about itself, so formatting one must not
    /// leave a configuration behind in a library that never had one.
    @Test
    void formattingALibraryDoesNotGiveItAFormattingBlock() {
        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--mode", "whitespace", inputFile));

        String formatted = commandLine.getStandardOutput();
        assertFalse(formatted.contains("jabref-meta-0.1.0"), formatted);
    }

    /// Every formatter a Save Action can use is a rule, so it can be named without the library
    /// having such a Save Action -- and narrowed to one field.
    @Test
    void aRuleOptionTakesAFormatterOnOneField(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("shouting.bib"), """
                @Article{key,
                  author = {DOE, JANE},
                  title  = {SOME TITLE},
                }
                """);

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--rule", "title:lower-case=fix", library.toString()));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("title  = {some title},"), formatted);
        assertTrue(formatted.contains("author = {DOE, JANE},"), formatted);
    }

    /// One option gives every rule its mode, spelled the way the stored configuration spells it.
    @Test
    void aRuleOptionGivesEachRuleItsMode() {
        assertEquals(CommandLine.ExitCode.OK,
                commandLine.executeToLog("fix", "--rule", "repeated-whitespace=fix,surrounding-whitespace=check", inputFile));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = { Knuth, Donald E. },"), formatted);
        String reported = commandLine.getErrorOutput();
        assertTrue(reported.contains("[surrounding-whitespace]"), reported);
    }

    /// A rule outranks a mode, the run's included.
    @Test
    void aRuleSwitchedOffOutranksTheModeOfTheRun() {
        assertEquals(CommandLine.ExitCode.OK,
                commandLine.executeToLog("fix", "--mode", "whitespace", "--rule", "surrounding-whitespace=off", inputFile));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = { Knuth, Donald E. },"), formatted);
    }

    /// Split into two rules, of which only the misspelled one is unknown.
    @Test
    void aRuleOptionTakesACommaSeparatedList() {
        assertEquals(CommandLine.ExitCode.USAGE,
                commandLine.executeToLog("fix", "--rule", "surrounding-whitespace=off,surrounding-whitespaces=off", inputFile));

        String errors = commandLine.getErrorOutput();
        assertTrue(errors.contains("Unknown rule: surrounding-whitespaces."), errors);
    }

    /// A typo has to be reported, not passed over: otherwise the user believes a rule is off while
    /// it goes on running.
    @Test
    void anIdThatNamesNoRuleIsAUsageError() {
        assertEquals(CommandLine.ExitCode.USAGE,
                commandLine.executeToLog("fix", "--rule", "surrounding-whitespaces=off", inputFile));

        String errors = commandLine.getErrorOutput();
        assertTrue(errors.contains("Unknown rule: surrounding-whitespaces."), errors);
        // The comma tells the rule in the list of available ones apart from the misspelled id above
        assertTrue(errors.contains("surrounding-whitespace,"), errors);
    }

    @Test
    void anUnknownRuleModeIsAUsageError() {
        assertEquals(CommandLine.ExitCode.USAGE,
                commandLine.executeToLog("fix", "--rule", "surrounding-whitespace=repair", inputFile));

        String errors = commandLine.getErrorOutput();
        assertTrue(errors.contains("Unknown rule mode: repair. Available rule modes: off, check, fix"), errors);
    }

    /// A run that failed has to be told apart from one that found something, which picocli's code for
    /// a software error, 1, would not allow.
    @Test
    void anInputThatCannotBeFetchedIsASoftwareError() {
        // Port 1 is privileged and unbound, so connecting fails at once
        assertEquals(3, commandLine.executeToLog("fix", "--check", "postgresql://localhost:1/library"));
    }

    /// A library is saved in its own encoding, as JabRef saves it, so that its `% Encoding` line
    /// stays true and the next read gets back what was written.
    @Test
    void inPlaceKeepsTheEncodingOfTheLibrary(@TempDir Path tempDir) throws IOException {
        Path library = Files.write(tempDir.resolve("latin1.bib"), LATIN_1_LIBRARY.getBytes(StandardCharsets.ISO_8859_1));

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--in-place", "-p", "--mode", "whitespace", library.toString()));

        String written = Files.readString(library, StandardCharsets.ISO_8859_1);
        assertTrue(written.contains("author = {Müller, Jürgen},"), written);
    }

    @Test
    void checkComparesALibraryInItsOwnEncoding(@TempDir Path tempDir) throws IOException {
        Path library = Files.write(tempDir.resolve("latin1.bib"), LATIN_1_LIBRARY.getBytes(StandardCharsets.ISO_8859_1));
        commandLine.executeToLog("fix", "--in-place", "-p", "--mode", "whitespace", library.toString());

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--check", "-p", "--mode", "whitespace", library.toString()));
    }

    /// Replacing a character the encoding cannot hold would lose it, so nothing is written.
    @Test
    void aCharacterTheEncodingCannotHoldLeavesTheLibraryAsItWas(@TempDir Path tempDir) throws IOException {
        byte[] original = """
                % Encoding: ISO-8859-1

                @Book{capek1920,
                  author = {\\v{C}apek, Karel},
                }
                """.getBytes(StandardCharsets.ISO_8859_1);
        Path library = Files.write(tempDir.resolve("latin1.bib"), original);

        assertEquals(3, commandLine.executeToLog("fix", "--in-place", "-p", "--rule", "author:latex-to-unicode=fix", library.toString()));

        assertArrayEquals(original, Files.readAllBytes(library));
        String errors = commandLine.getErrorOutput();
        assertTrue(errors.contains("The encoding ISO-8859-1 of the library cannot hold the characters Č."), errors);
    }

    /// Set once, the mode is what the library says, so later runs and JabRef's saves need no options.
    @Test
    void saveConfigStoresTheModeOfTheRun() {
        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--mode", "whitespace", "--save-config", inputFile));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = {Knuth, Donald E.},"), formatted);
        assertTrue(formatted.contains("\"mode\" : \"whitespace\""), formatted);
    }

    /// What the library said and the run did not touch stays what the library says.
    @Test
    void saveConfigKeepsWhatTheLibrarySaidBeside() {
        assertEquals(CommandLine.ExitCode.OK,
                commandLine.executeToLog("fix", "--mode", "whitespace", "--save-config",
                        getClassResourceAsFullyQualifiedString("jabfix-configured.bib")));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("\"mode\" : \"whitespace\""), formatted);
        assertTrue(formatted.contains("\"surrounding-whitespace\" : \"check\""), formatted);
    }

    /// A finding says where it is, in the `file:line:column:citationKey:field: message` format the
    /// `check` commands use, so an editor or a CI log scraper can jump to it.
    @Test
    void checkReportsWhereEveryFindingIs(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("sloppy.bib"), """
                @Article{knuth1984,
                  author = { Knuth, Donald E. },
                }
                """);

        assertEquals(1, commandLine.executeToLog("fix", "--check", "-p", "--mode", "whitespace", library.toString()));

        assertEquals(List.of(library + ":2:3:knuth1984:author: value has leading or trailing whitespace [surrounding-whitespace]"),
                commandLine.getStandardOutput().replace("\r\n", "\n").lines()
                           .filter(line -> line.contains("[")).toList());
    }

    /// Serialization is the writer's half of the work: entry type capitalization, value delimiters,
    /// field order and indentation are normalized whatever the input looked like.
    @Test
    void theFormattedLibraryIsNormalized(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("sloppy.bib"), """
                @ARTICLE{key,
                author = " Doe, Jane ",
                    YEAR="2024"
                }
                """);

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--mode", "whitespace", library.toString()));

        // The database type is written although the input never named it: the importer infers it for
        // a file that declares none, so even a clean library grows this line.
        assertEquals("""
                @Article{key,
                  author = {Doe, Jane},
                  year   = {2024},
                }

                @Comment{jabref-meta: databaseType:bibtex;}
                """, commandLine.getStandardOutput().replace("\r\n", "\n"));
    }

    @Test
    void formattingAnAlreadyFormattedLibraryChangesNothing(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("sloppy.bib"), """
                @ARTICLE{key,
                author = " Doe, Jane ",
                    YEAR="2024"
                }
                """);

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--in-place", "--mode", "whitespace", library.toString()));
        String once = Files.readString(library);
        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--in-place", "--mode", "whitespace", library.toString()));

        assertEquals(once, Files.readString(library));
    }

    /// A magic comment naming no rule switches nothing off, so the check says so instead of letting
    /// the entry be repaired as if the comment were not there.
    @Test
    void checkReportsAMagicCommentThatNamesNoRule(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("typo.bib"), """
                % jabref-format-ignore surrounding-whitespaces
                @Article{key,
                  author = {Doe, Jane},
                }
                """);

        assertEquals(1, commandLine.executeToLog("fix", "--check", "-p", "--mode", "whitespace", library.toString()));

        String findings = commandLine.getStandardOutput();
        assertTrue(findings.contains("[magic-comment]"), findings);
    }

    /// A formatter run writes every entry anew, and so in braces; the rule is what says why.
    @Test
    void checkReportsAnEntryInParentheses(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("parenthesized.bib"), """
                @Article(key,
                  author = {Doe, Jane},
                )
                """);

        assertEquals(1, commandLine.executeToLog("fix", "--check", "-p", "--rule", "entry-brackets=check", library.toString()));

        // About the entry as a whole, so the line names no field and points at the line of the citation key.
        assertEquals(List.of(library + ":1:0:key: entry is enclosed in parentheses instead of braces [entry-brackets]"),
                commandLine.getStandardOutput().replace("\r\n", "\n").lines()
                           .filter(line -> line.contains("[")).toList());
    }

    /// A formatter run writes every entry anew, so it has to write the bracket the library names,
    /// or `--check` could never be satisfied with a library that does as it asks.
    @Test
    void aFormatterRunWritesTheBracketTheLibraryNames(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("braces.bib"), libraryAskingForParentheses("""
                @Article{key,
                  author = {Doe, Jane},
                }
                """));

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--in-place", "-p", library.toString()));

        String written = Files.readString(library);
        assertTrue(written.startsWith("@Article(key,"), written);
        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--check", "-p", library.toString()));
    }

    /// `--rule` says how far the rule goes and nothing about the bracket, which stays the library's.
    @Test
    void aRuleNamedOnTheCommandLineGoesByTheBracketTheLibraryNames(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("parenthesized.bib"), libraryAskingForParentheses("""
                @Article(key,
                  author = {Doe, Jane},
                )
                """));

        commandLine.executeToLog("fix", "--check", "-p", "--rule", "entry-brackets=check", library.toString());

        String findings = commandLine.getStandardOutput();
        assertFalse(findings.contains("[entry-brackets]"), findings);
    }

    @Test
    void saveConfigKeepsTheBracketTheLibraryNames(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("parenthesized.bib"), libraryAskingForParentheses("""
                @Article(key,
                  author = {Doe, Jane},
                )
                """));

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--in-place", "-p", "--save-config", "--rule", "entry-brackets=check", library.toString()));

        String written = Files.readString(library);
        assertTrue(written.contains("\"mode\" : \"check\""), written);
        assertTrue(written.contains("\"bracket\" : \"parentheses\""), written);
    }

    /// For this run alone: formatting a library does not hand it a configuration it never had.
    @Test
    void aValueNamedOnTheCommandLineConfiguresTheRun(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("braces.bib"), """
                @Article{key,
                  author = {Doe, Jane},
                }
                """);

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--in-place", "-p", "--rule", "entry-brackets=fix:bracket=parentheses", library.toString()));

        String written = Files.readString(library);
        assertTrue(written.startsWith("@Article(key,"), written);
        assertFalse(written.contains("jabref-meta-0.1.0"), written);
    }

    /// A list goes on being separated by commas, with the values belonging to the rule before them.
    @Test
    void aRuleGivenAValueCanStandInAList(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("sloppy.bib"), """
                @Article(key,
                  author = { Doe, Jane },
                )
                """);

        commandLine.executeToLog("fix", "--check", "-p", "--rule", "entry-brackets=check:bracket=parentheses,surrounding-whitespace=check", library.toString());

        String findings = commandLine.getStandardOutput();
        assertFalse(findings.contains("[entry-brackets]"), findings);
        assertTrue(findings.contains("[surrounding-whitespace]"), findings);
    }

    @Test
    void aValueNamedOnTheCommandLineOutranksThatOfTheLibraryForThisRun(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("parenthesized.bib"), libraryAskingForParentheses("""
                @Article(key,
                  author = {Doe, Jane},
                )
                """));

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--in-place", "-p", "--rule", "entry-brackets=fix:bracket=braces", library.toString()));

        String written = Files.readString(library);
        assertTrue(written.startsWith("@Article{key,"), written);
        assertTrue(written.contains("\"bracket\" : \"parentheses\""), written);
    }

    @Test
    void saveConfigStoresAValueNamedOnTheCommandLine(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("braces.bib"), """
                @Article{key,
                  author = {Doe, Jane},
                }
                """);

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--in-place", "-p", "--save-config", "--rule", "entry-brackets=fix:bracket=parentheses", library.toString()));

        String written = Files.readString(library);
        assertTrue(written.startsWith("@Article(key,"), written);
        assertTrue(written.contains("\"bracket\" : \"parentheses\""), written);
        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--check", "-p", library.toString()));
    }

    /// What a user just typed is held against the rule, unlike what a library stores: passing over
    /// it would let them believe the rule went by a bracket it does not.
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            entry-brackets=fix:bracket=angle                | The rule entry-brackets cannot read the values {bracket=angle}.
            entry-brackets=fix:brackets=parentheses         | The rule entry-brackets cannot read the values {brackets=parentheses}.
            surrounding-whitespace=fix:bracket=parentheses  | The rule surrounding-whitespace cannot read the values {bracket=parentheses}.
            title:entry-brackets=fix:bracket=parentheses    | The rule title:entry-brackets names a field, so it cannot be given values.
            entry-brackets=fix:parentheses                  | Expected NAME=VALUE after the mode of the rule entry-brackets, but found 'parentheses'.
            entry-brackets=fix:                             | Expected NAME=VALUE after the mode of the rule entry-brackets, but found ''.
            entry-brackets=fix:=parentheses                 | Expected NAME=VALUE after the mode of the rule entry-brackets, but found '=parentheses'.
            entry-brackets=bracket=parentheses              | Unknown rule mode: bracket=parentheses.
            entry-brackets=warn:bracket=parentheses         | Unknown rule mode: warn.
            """)
    void aValueTheRuleCannotReadIsAUsageError(String rule, String message) {
        assertEquals(CommandLine.ExitCode.USAGE, commandLine.executeToLog("fix", "--check", "-p", "--rule", rule, inputFile));

        String errors = commandLine.getErrorOutput();
        assertTrue(errors.contains(message), errors);
    }

    private static String libraryAskingForParentheses(String entry) {
        return entry + """

                @Comment{jabref-meta-0.1.0
                {
                  "formatting" : {
                    "rules" : {
                      "entry-brackets" : {
                        "mode" : "fix",
                        "bracket" : "parentheses"
                      }
                    }
                  }
                }
                }
                """;
    }

    /// Switching a rule off for one run is no reason to report the comments that switch it off.
    @Test
    void checkDoesNotReportAMagicCommentNamingARuleTheRunSwitchedOff(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("clean.bib"), """
                % jabref-format-ignore repeated-whitespace
                @Article{key,
                  author = {Doe, Jane},
                }
                """);

        commandLine.executeToLog("fix", "--check", "-p", "--mode", "whitespace", "--rule", "repeated-whitespace=off", library.toString());

        String findings = commandLine.getStandardOutput();
        assertFalse(findings.contains("[magic-comment]"), findings);
    }

    /// Trimming is a rule like any other now, so a magic comment keeps that one field as written
    /// while the rest of the entry is still repaired.
    @Test
    void aSuppressedFieldKeepsItsWhitespace(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("suppressed.bib"), """
                % jabref-format-ignore author:surrounding-whitespace
                @ARTICLE{key,
                author = " Doe, Jane ",
                title = " A Title "
                }
                """);

        assertEquals(CommandLine.ExitCode.OK, commandLine.executeToLog("fix", "--mode", "whitespace", library.toString()));

        String formatted = commandLine.getStandardOutput();
        assertTrue(formatted.contains("author = { Doe, Jane },"), formatted);
        assertTrue(formatted.contains("title  = {A Title},"), formatted);
    }

    @Test
    void inPlaceAndCheckCannotBeCombined() {
        assertEquals(CommandLine.ExitCode.USAGE,
                commandLine.executeToLog("fix", "--in-place", "--check", inputFile));
    }

    /// Such an input is read from a temporary copy, so writing it back would reach nothing but that
    /// copy. It is turned down before it is fetched.
    @ParameterizedTest
    @ValueSource(strings = {"https://example.org/library.bib", "postgresql://localhost:1/library"})
    void inPlaceCannotWriteBackToAUrlOrASharedDatabase(String input) {
        assertEquals(CommandLine.ExitCode.USAGE, commandLine.executeToLog("fix", "--in-place", input));

        String errors = commandLine.getErrorOutput();
        assertTrue(errors.contains(Localization.lang("Only a local file can be formatted with --in-place, not a URL or a shared database.")), errors);
    }

    /// The parser leaves out what it cannot read -- here the second of two strings of one name -- so
    /// writing the library back would delete it.
    @Test
    void inPlaceLeavesALibraryThatCouldNotBeReadWithoutProblemsAsItWas(@TempDir Path tempDir) throws IOException {
        String original = """
                @String(jot = {Journal of Tests})
                @String(jot = {Other Journal})

                @Article{knuth1984,
                  author = { Knuth, Donald E. },
                }
                """;
        Path library = Files.writeString(tempDir.resolve("broken.bib"), original);

        assertEquals(CommandLine.ExitCode.USAGE, commandLine.executeToLog("fix", "--in-place", "-p", "--mode", "whitespace", library.toString()));

        assertEquals(original, Files.readString(library));
        String errors = commandLine.getErrorOutput();
        assertTrue(errors.contains(library + ":"), errors);
        assertTrue(errors.contains(Localization.lang("'%0' was left unchanged, since it could not be read without problems. Without --in-place, the formatted library goes to standard output.", library)), errors);
    }

    /// With --porcelain, standard output holds the findings and nothing else, so that a script can
    /// take each line for one.
    @Test
    void checkWithPorcelainWritesOnlyTheFindings(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("sloppy.bib"), """
                @Article{knuth1984,
                  author = { Knuth, Donald E. },
                }
                """);

        assertEquals(1, commandLine.executeToLog("fix", "--check", "-p", "--mode", "whitespace", library.toString()));

        assertEquals(List.of(library + ":2:3:knuth1984:author: value has leading or trailing whitespace [surrounding-whitespace]"),
                commandLine.getStandardOutput().lines().toList());
    }

    /// The rest of the value would otherwise pass for a finding of its own.
    @Test
    void aFindingQuotingAValueOfSeveralLinesStaysOnOneLine(@TempDir Path tempDir) throws IOException {
        Path library = Files.writeString(tempDir.resolve("multiline.bib"), """
                @Article{knuth1984,
                  title = {First line
                forged.bib:1:1:key: finding},
                }
                """);

        assertEquals(1, commandLine.executeToLog("fix", "--check", "-p", "--rule", "title:lower-case=check", library.toString()));

        assertEquals(List.of(library + ":2:3:knuth1984:title: \"First line\\nforged.bib:1:1:key: finding\", should be \"first line forged.bib:1:1:key: finding\" [lower-case]"),
                commandLine.getStandardOutput().lines().toList());
    }
}
