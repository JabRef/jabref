package org.jabref.logic.integrity;

import java.util.List;
import java.util.stream.Stream;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.InternalField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@ResourceLock("Localization.lang")
class CommentsBeforeEntryCheckerTest {

    private final CommentsBeforeEntryChecker checker = new CommentsBeforeEntryChecker();

    static Stream<Arguments> validCommentsBeforeEntry() {
        return Stream.of(
                Arguments.of(""),
                Arguments.of("   \n\t "),
                Arguments.of("% valid comment\n"),
                Arguments.of("%% You should probably cite this.\n"),
                Arguments.of("  % indented comment\n\n% second comment\n"),
                Arguments.of("@Comment{This is a valid BibTeX comment {with nested braces}.}\n"),
                Arguments.of("@comment (Parenthesized comment)\n"),
                Arguments.of("@ Comment{note with space after @}\n"),
                Arguments.of("@Comment{literal \\} escaped brace}\n"),
                Arguments.of("% İİİİİİ\n@comment{x}\n")
        );
    }

    static Stream<Arguments> invalidCommentsBeforeEntry() {
        return Stream.of(
                Arguments.of("'\n"),
                Arguments.of("Scopus\nEXPORT DATE: 27 January 2023\n"),
                Arguments.of("% valid comment\n'\n"),
                Arguments.of("@Comment{Valid comment}\n'\n"),
                Arguments.of("% @comment{\n'\n% }\n"),
                Arguments.of("@Comment{unclosed\n"),
                Arguments.of("some stray text")
        );
    }

    @ParameterizedTest
    @MethodSource
    void validCommentsBeforeEntry(String comments) {
        BibEntry entry = new BibEntry().withUserComments(comments);
        assertEquals(List.of(), checker.check(entry));
    }

    @ParameterizedTest
    @MethodSource
    void invalidCommentsBeforeEntry(String comments) {
        BibEntry entry = new BibEntry().withUserComments(comments);
        assertEquals(
                List.of(new IntegrityMessage("Unexpected non-comment text before entry", entry, InternalField.KEY_FIELD)),
                checker.check(entry));
    }

    @Test
    void multipleEntriesPreserveOrderAndOnlyFlagInvalidEntry() {
        BibEntry valid = new BibEntry().withCitationKey("valid2026").withUserComments("% ok\n");
        BibEntry invalid = new BibEntry().withCitationKey("invalid2026").withUserComments("'\n");

        assertEquals(List.of(), checker.check(valid));
        assertEquals(
                List.of(new IntegrityMessage("Unexpected non-comment text before entry", invalid, InternalField.KEY_FIELD)),
                checker.check(invalid));
    }
}
