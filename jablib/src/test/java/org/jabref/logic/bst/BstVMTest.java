package org.jabref.logic.bst;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.jabref.logic.util.TestEntry;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import org.antlr.v4.runtime.RecognitionException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BstVMTest {

    public static BibEntry defaultTestEntry() {
        return new BibEntry(StandardEntryType.InProceedings)
                .withCitationKey("canh05")
                .withField(StandardField.AUTHOR, "Crowston, K. and Annabi, H. and Howison, J. and Masango, C.")
                .withField(StandardField.TITLE, "Effective work practices for floss development: A model and propositions")
                .withField(StandardField.BOOKTITLE, "Hawaii International Conference On System Sciences (HICSS)")
                .withField(StandardField.YEAR, "2005")
                .withField(StandardField.OWNER, "oezbek")
                .withField(StandardField.TIMESTAMP, "2006.05.29")
                .withField(StandardField.URL, "http://james.howison.name/publications.html");
    }

    @Test
    void entryFieldsAreReadFromEntryCommand() throws URISyntaxException, IOException {
        BstVM vm = new BstVM(Path.of(BstVMTest.class.getResource("abbrv.bst").toURI()));
        assertEquals(Set.of("address", "author", "booktitle", "chapter", "edition", "editor", "howpublished", "institution", "journal", "key", "month", "note", "number", "organization", "pages", "publisher", "school", "series", "title", "type", "volume", "year"), vm.getEntryFields());
    }

    @Test
    void entryFieldsMayContainHyphens() {
        BstVM vm = new BstVM("ENTRY { ctrl-article-title } {} {}");
        assertEquals(Set.of("ctrl-article-title"), vm.getEntryFields());
    }

    @Test
    void fieldSelectionIncludesAliasesAndDateParts() {
        var selection = new BstVM("ENTRY { journal date } {} {}").getFieldSelection().orElseThrow();

        assertEquals(List.of(StandardField.JOURNAL, StandardField.JOURNALTITLE, StandardField.YEAR),
                List.of(StandardField.JOURNAL, StandardField.JOURNALTITLE, StandardField.YEAR, StandardField.TITLE)
                    .stream().filter(selection).toList());
    }

    @Test
    void fieldSelectionIncludesImplicitCrossref() throws URISyntaxException, IOException {
        BstVM vm = new BstVM(Path.of(BstVMTest.class.getResource("abbrv.bst").toURI()));
        var selection = vm.getFieldSelection().orElseThrow();

        assertEquals(List.of(StandardField.CROSSREF, StandardField.TITLE),
                List.of(StandardField.CROSSREF, StandardField.TITLE, StandardField.DOI).stream().filter(selection).toList());
    }

    @Test
    void abbrv() throws URISyntaxException, IOException {
        BstVM vm = new BstVM(Path.of(BstVMTest.class.getResource("abbrv.bst").toURI()));
        assertTrue(vm.hasSortCommand());
        List<BibEntry> testEntries = List.of(defaultTestEntry());

        String expected = "\\begin{thebibliography}{1}\\bibitem{canh05}K.~Crowston, H.~Annabi, J.~Howison, and C.~Masango.\\newblock Effective work practices for floss development: A model and  propositions.\\newblock In {\\em Hawaii International Conference On System Sciences (HICSS)}, 2005.\\end{thebibliography}";
        String result = vm.render(testEntries);

        assertEquals(
                expected.replaceAll("\\s", ""),
                result.replaceAll("\\s", ""));
    }

    @Test
    void ieeetran() throws URISyntaxException, IOException {
        BstVM vm = new BstVM(Path.of(BstVMTest.class.getResource("IEEEtran.bst").toURI()));
        assertFalse(vm.hasSortCommand());
        List<BibEntry> testEntries = List.of(TestEntry.getTestEntry());

        String expected = """
                %GeneratedbyIEEEtran.bst,version:1.14(2015/08/26)\\begin{thebibliography}{1}\\providecommand{\\url}[1]{#1}\\csnameurl@samestyle\\endcsname\\providecommand{\\newblock}{\\relax}\\providecommand{\\bibinfo}[2]{#2}\\providecommand{\\BIBentrySTDinterwordspacing}{\\spaceskip=0pt\\relax}\\providecommand{\\BIBentryALTinterwordstretchfactor}{4}\\providecommand{\\BIBentryALTinterwordspacing}{\\spaceskip=\\fontdimen2\\fontplus\\BIBentryALTinterwordstretchfactor\\fontdimen3\\fontminus\\fontdimen4\\font\\relax}\\providecommand{\\BIBforeignlanguage}[2]{{%\\expandafter\\ifx\\csnamel@#1\\endcsname\\relax\\typeout{**WARNING:IEEEtran.bst:Nohyphenationpatternhasbeen}%\\typeout{**loadedforthelanguage`#1'.Usingthepatternfor}%\\typeout{**thedefaultlanguageinstead.}%\\else\\language=\\csnamel@#1\\endcsname\\fi#2}}\\providecommand{\\BIBdecl}{\\relax}\\BIBdecl\\bibitem{Smith2016}\\BIBentryALTinterwordspacingB.~Smith,B.~Jones,andJ.~Williams,``Titleofthetestentry''\\emph{BibTeXJournal},vol.~34,no.~3,pp.45--67,July2016.[Online].Available:\\url{https://github.com/JabRef}\\BIBentrySTDinterwordspacing\\end{thebibliography}
                """;
        String result = vm.render(testEntries);

        assertEquals(
                expected.replaceAll("\\s", ""),
                result.replaceAll("\\s", ""));
    }

    @Test
    void simple() throws RecognitionException {
        BstVM vm = new BstVM("""
                ENTRY { address author title type } { } { label }
                INTEGERS { output.state before.all mid.sentence after.sentence after.block }
                FUNCTION { init.state.consts }{
                   #0 'before.all :=
                   #1 'mid.sentence :=
                   #2 'after.sentence :=
                   #3 'after.block :=
                }
                STRINGS { s t }
                READ
                """);
        List<BibEntry> testEntries = List.of(defaultTestEntry());

        vm.render(testEntries);

        assertEquals(2, vm.getContext().strings().size());
        assertEquals(7, vm.getContext().integers().size());
        assertEquals(1, vm.getContext().entries().size());
        assertEquals(5, vm.getContext().entries().getFirst().fields.size());
        assertEquals(38, vm.getContext().functions().size());
    }

    @Test
    void label() throws RecognitionException {
        BstVM vm = new BstVM("""
                ENTRY { title } {} { label }
                FUNCTION { test } {
                    label #0 =
                    title 'label :=
                    #5 label #6 pop$ }
                READ
                ITERATE { test }
                """);
        List<BibEntry> testEntries = List.of(defaultTestEntry());

        vm.render(testEntries);

        assertEquals(
                "Effective work practices for floss development: A model and propositions",
                vm.getContext().stack().pop());
    }

    @Test
    void quote() throws RecognitionException {
        BstVM vm = new BstVM("FUNCTION { a }{ quote$ quote$ * } EXECUTE { a }");

        vm.render(List.of());
        assertEquals("\"\"", vm.getContext().stack().pop());
    }

    @Test
    void buildIn() throws RecognitionException {
        BstVM vm = new BstVM("EXECUTE { global.max$ }");

        vm.render(List.of());

        assertEquals(Integer.MAX_VALUE, vm.getContext().stack().pop());
        assertTrue(vm.getContext().stack().isEmpty());
    }

    @Test
    void variables() throws RecognitionException {
        BstVM vm = new BstVM("""
                STRINGS { t }
                FUNCTION { not } {
                    { #0 } { #1 } if$
                }
                FUNCTION { n.dashify } {
                    "HELLO-WORLD" 't :=
                    t empty$ not
                }
                EXECUTE { n.dashify }
                """);

        vm.render(List.of());

        assertEquals(BstVM.TRUE, vm.getContext().stack().pop());
    }

    @Test
    void hyphenatedName() throws URISyntaxException, IOException {
        BstVM vm = new BstVM(Path.of(BstVMTest.class.getResource("abbrv.bst").toURI()));
        List<BibEntry> testEntries = List.of(
                new BibEntry(StandardEntryType.Article)
                        .withCitationKey("canh05")
                        .withField(StandardField.AUTHOR, "Jean-Paul Sartre")
        );

        String result = vm.render(testEntries);

        assertTrue(result.contains("J.-P. Sartre"));
    }

    @Test
    void abbrevStyleChopWord() {
        BstVM vm = new BstVM("""
                STRINGS { s }
                INTEGERS { len }

                FUNCTION { chop.word }
                {
                    's :=
                        'len :=
                        s #1 len substring$ =
                            { s len #1 + global.max$ substring$ }
                        's
                        if$
                }

                FUNCTION { test } {
                    "A " #2
                    "A Colorful Morning"
                    chop.word

                    "An " #3
                    "A Colorful Morning"
                    chop.word
                }

                EXECUTE { test }
                """);

        vm.render(List.of());

        assertEquals("A Colorful Morning", vm.getContext().stack().pop());
        assertEquals("Colorful Morning", vm.getContext().stack().pop());
        assertEquals(0, vm.getContext().stack().size());
    }

    @Test
    void subtractionWithSpaceAfterNameSubtracts() {
        BstVM vm = new BstVM("""
                INTEGERS { a b }
                FUNCTION { test } {
                  #5 'a :=
                  #2 'b :=
                  a b - int.to.str$ write$
                }
                READ
                EXECUTE { test }
                """);

        assertEquals("3", vm.render(List.of(defaultTestEntry())));
    }

    @Test
    void identifiersMayContainConsecutiveAndTrailingHyphens() {
        BstVM vm = new BstVM("""
                INTEGERS { b- b--c }
                FUNCTION { output--value- } {
                  #5 'b- :=
                  #2 'b--c :=
                  b- b--c - int.to.str$ write$
                }
                READ
                EXECUTE { output--value- }
                """);

        assertEquals("3", vm.render(List.of(defaultTestEntry())));
    }

    @Test
    void abbrevStyleSortFormatTitle() {
        BstVM vm = new BstVM("""
                STRINGS { s t }
                INTEGERS { len }
                FUNCTION { sortify } {
                    purify$
                    "l" change.case$
                }

                FUNCTION { chop.word }
                {
                    's :=
                        'len :=
                        s #1 len substring$ =
                            { s len #1 + global.max$ substring$ }
                        's
                        if$
                }

                FUNCTION { sort.format.title }
                { 't :=
                   "A " #2
                    "An " #3
                      "The " #4 t chop.word
                    chop.word
                   chop.word
                  sortify
                  #1 global.max$ substring$
                }

                FUNCTION { test } {
                    "A Colorful Morning"
                    sort.format.title
                }

                EXECUTE {test}
                """);

        vm.render(List.of());

        assertEquals("colorful morning", vm.getContext().stack().pop());
    }

    @Test
    void emptyStacksCanBeParsed() {
        assertDoesNotThrow(() -> new BstVM("""
                FUNCTION {empty.block}
                {
                    {
                    }
                }
                """));
    }
}
