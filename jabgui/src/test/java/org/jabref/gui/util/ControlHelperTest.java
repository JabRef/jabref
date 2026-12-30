package org.jabref.gui.util;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;

import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.CurrentThreadTaskExecutor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(JavaFxExtension.class)
class ControlHelperTest {

    private final String TEXT = "abcdef";
    private final int MAX_CHARACTERS = 5;
    private final int DEFAULT_MAX_CHARACTERS = -1;
    private final String ELLIPSIS_STRING = "***";
    private final ControlHelper.EllipsisPosition ELLIPSIS_POSITION = ControlHelper.EllipsisPosition.ENDING;

    @ParameterizedTest
    @NullAndEmptySource
    void truncateWithTextNullAndEmptyReturnsSource(String text) {
        String truncatedText = ControlHelper.truncateString(text, MAX_CHARACTERS, ELLIPSIS_STRING, ELLIPSIS_POSITION);
        assertEquals(text, truncatedText);
    }

    @Test
    void truncateWithDefaultMaxCharactersReturnsText() {
        String truncatedText = ControlHelper.truncateString(TEXT, DEFAULT_MAX_CHARACTERS, ELLIPSIS_STRING, ELLIPSIS_POSITION);
        assertEquals(TEXT, truncatedText);
    }

    @Test
    void truncateWithEllipsisPositionBeginningReturnsTruncatedText() {
        String truncatedText = ControlHelper.truncateString(TEXT, MAX_CHARACTERS, ELLIPSIS_STRING, ControlHelper.EllipsisPosition.BEGINNING);
        assertEquals("***ef", truncatedText);
    }

    @Test
    void truncateWithEllipsisPositionCenterReturnsTruncatedText() {
        String truncatedText = ControlHelper.truncateString(TEXT, MAX_CHARACTERS, ELLIPSIS_STRING, ControlHelper.EllipsisPosition.CENTER);
        assertEquals("a***f", truncatedText);
    }

    @Test
    void truncateWithDefaultMaxCharactersAndNullEllipsisAndPositionEndingReturnsTruncatedText() {
        String text = "a".repeat(75) + "b".repeat(25);
        String truncatedText = ControlHelper.truncateString(text, DEFAULT_MAX_CHARACTERS, null, ControlHelper.EllipsisPosition.ENDING);
        assertEquals("a".repeat(75), truncatedText);
    }

    @ParameterizedTest
    @NullSource
    void truncateWithNullEllipsisPositionThrowsNullPointerException(ControlHelper.EllipsisPosition ellipsisPosition) {
        assertThrows(
                NullPointerException.class,
                () -> ControlHelper.truncateString(TEXT, MAX_CHARACTERS, ELLIPSIS_STRING, ellipsisPosition)
        );
    }

    // [utest->req~ux.library-comparison.progress~1]
    @Test
    void progressBlocksRepeatedRequestsAndRestoresButtonAfterSuccess() {
        UiTaskExecutor.runAndWaitInJavaFXThread(() -> {
            Button button = new Button("Show diff");
            Label graphic = new Label("Original graphic");
            button.setGraphic(graphic);
            AtomicInteger duplicateRuns = new AtomicInteger();
            AtomicInteger result = new AtomicInteger();
            var executor = new CurrentThreadTaskExecutor();
            var task = BackgroundTask.wrap(() -> {
                assertTrue(button.isDisabled());
                assertEquals("Calculating differences...", button.getText());
                assertInstanceOf(ProgressIndicator.class, button.getGraphic());
                ControlHelper.executeWithProgress(button, "Duplicate", BackgroundTask.wrap(() -> {
                    duplicateRuns.incrementAndGet();
                }), executor);
                return 42;
            }).onSuccess(result::set);

            ControlHelper.executeWithProgress(button, "Calculating differences...", task, executor);

            assertEquals(42, result.get());
            assertEquals(0, duplicateRuns.get());
            assertFalse(button.isDisabled());
            assertEquals("Show diff", button.getText());
            assertSame(graphic, button.getGraphic());
        });
    }

    // [utest->req~ux.library-comparison.progress~1]
    @Test
    void progressRestoresButtonAfterFailure() {
        UiTaskExecutor.runAndWaitInJavaFXThread(() -> {
            Button button = new Button("Show diff");
            IOException failure = new IOException("Comparison failed");
            AtomicInteger errors = new AtomicInteger();
            var task = BackgroundTask.wrap(() -> {
                assertTrue(button.isDisabled());
                throw failure;
            }).onFailure(error -> {
                assertSame(failure, error);
                assertFalse(button.isDisabled());
                errors.incrementAndGet();
            });

            ControlHelper.executeWithProgress(button, "Calculating differences...", task, new CurrentThreadTaskExecutor());

            assertEquals(1, errors.get());
            assertEquals("Show diff", button.getText());
        });
    }
}
