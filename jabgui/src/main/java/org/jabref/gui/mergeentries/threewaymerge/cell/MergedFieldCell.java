package org.jabref.gui.mergeentries.threewaymerge.cell;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Control;
import javafx.scene.input.Clipboard;
import javafx.scene.input.DataFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import com.tobiasdiez.easybind.EasyBind;
import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.SelectionSegment;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.BasicTextModel;

public class MergedFieldCell extends ThreeWayMergeCell {
    static final String DEFAULT_STYLE_CLASS = "merged-field";
    private static final Pattern LINE_BREAKS = Pattern.compile("\\R+");

    private final RichTextArea textArea = new SingleLineAwareRichTextArea();
    private final boolean singleLine;
    private boolean updatingTextArea;

    public MergedFieldCell(String text, int rowIndex) {
        this(text, rowIndex, false);
    }

    public MergedFieldCell(String text, int rowIndex, boolean singleLine) {
        super(singleLine ? normalizeLineBreaks(text) : text, rowIndex);
        this.singleLine = singleLine;
        initialize();
    }

    /// Replaces runs of line breaks with a single space so words are not joined together.
    public static String normalizeLineBreaks(String text) {
        return LINE_BREAKS.matcher(text).replaceAll(" ");
    }

    @Override
    public void setText(String text) {
        super.setText(singleLine ? normalizeLineBreaks(text) : text);
    }

    private void initialize() {
        getStyleClass().add(DEFAULT_STYLE_CLASS);
        initializeTextArea();
        getChildren().add(textArea);
    }

    private void initializeTextArea() {
        EasyBind.subscribe(textProperty(), this::updateTextArea);
        if (singleLine) {
            textArea.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.ENTER) {
                    event.consume();
                } else if (event.getCode() == KeyCode.TAB && !event.isControlDown()) {
                    // Re-dispatch with Control set so RichTextArea performs focus traversal instead of inserting a tab.
                    event.consume();
                    KeyEvent traversalEvent = new KeyEvent(
                            textArea,
                            event.getTarget(),
                            event.getEventType(),
                            event.getCharacter(),
                            event.getText(),
                            event.getCode(),
                            event.isShiftDown(),
                            true,
                            event.isAltDown(),
                            event.isMetaDown());
                    textArea.fireEvent(traversalEvent);
                }
            });
        }
        textArea.getModel().addListener(change -> {
            if (change.isEdit() && !updatingTextArea) {
                String currentText = getEditorText();
                String normalized = singleLine ? replaceLineBreaksInPlace(currentText) : currentText;
                textProperty().set(normalized);
            }
        });

        setAlignment(Pos.CENTER);
        textArea.setWrapText(!singleLine);
        textArea.setUseContentHeight(true);
        textArea.setMaxHeight(Control.USE_PREF_SIZE);
        textArea.setContentPadding(new Insets(6, 8, 6, 8));
        HBox.setHgrow(textArea, Priority.ALWAYS);
    }

    private void updateTextArea(String text) {
        String normalized = singleLine ? normalizeLineBreaks(text) : text;
        if (normalized.equals(getEditorText())) {
            return;
        }
        updatingTextArea = true;
        try {
            textArea.replaceText(TextPos.ZERO, textArea.getDocumentEnd(), normalized);
        } finally {
            updatingTextArea = false;
        }
    }

    /// Replaces only line-break runs in the editor so the caret position stays anchored to the inserted text.
    private String replaceLineBreaksInPlace(String currentText) {
        Matcher matcher = LINE_BREAKS.matcher(currentText);
        List<int[]> matches = new ArrayList<>();
        while (matcher.find()) {
            matches.add(new int[] {matcher.start(), matcher.end()});
        }
        if (matches.isEmpty()) {
            return currentText;
        }

        int caretOffset = getLinearOffset(textArea.getCaretPosition(), currentText);
        int adjustedCaret = caretOffset;
        for (int[] match : matches) {
            int matchLen = match[1] - match[0];
            if (match[1] <= caretOffset) {
                adjustedCaret -= matchLen - 1;
            } else if (match[0] < caretOffset) {
                adjustedCaret = match[0] + 1;
            }
        }

        String normalized = normalizeLineBreaks(currentText);
        updatingTextArea = true;
        try {
            for (int i = matches.size() - 1; i >= 0; i--) {
                int[] match = matches.get(i);
                TextPos start = getTextPos(match[0], currentText);
                TextPos end = getTextPos(match[1], currentText);
                textArea.replaceText(start, end, " ");
            }
            int clampedCaret = Math.max(0, Math.min(adjustedCaret, normalized.length()));
            textArea.select(TextPos.ofLeading(0, clampedCaret));
        } finally {
            updatingTextArea = false;
        }
        return normalized;
    }

    private int getLinearOffset(TextPos pos, String text) {
        if (pos == null) {
            return text.length();
        }
        int offset = 0;
        int paragraph = pos.index();
        for (int i = 0; i < paragraph && i < textArea.getParagraphCount(); i++) {
            offset += textArea.getPlainText(i).length() + 1;
        }
        return Math.min(offset + pos.offset(), text.length());
    }

    private static TextPos getTextPos(int linearOffset, String text) {
        int paragraph = 0;
        int offset = 0;
        for (int i = 0; i < linearOffset && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                paragraph++;
                offset = 0;
            } else {
                offset++;
            }
        }
        return TextPos.ofLeading(paragraph, offset);
    }

    private String getEditorText() {
        return IntStream.range(0, textArea.getParagraphCount())
                        .mapToObj(textArea::getPlainText)
                        .collect(Collectors.joining("\n"));
    }

    private final class SingleLineAwareRichTextArea extends RichTextArea {
        private SingleLineAwareRichTextArea() {
            super(new BasicTextModel());
        }

        @Override
        public void paste() {
            paste(DataFormat.PLAIN_TEXT);
        }

        @Override
        public void paste(DataFormat format) {
            if (!singleLine) {
                super.paste(format);
                return;
            }
            Clipboard clipboard = Clipboard.getSystemClipboard();
            if (!clipboard.hasString()) {
                return;
            }
            String normalized = normalizeLineBreaks(clipboard.getString());
            SelectionSegment selection = getSelection();
            TextPos start = selection == null ? getCaretPosition() : selection.getMin();
            TextPos end = selection == null ? start : selection.getMax();
            TextPos newCaret = replaceText(start, end, normalized);
            if (newCaret != null) {
                select(newCaret);
            }
        }

        @Override
        public void insertLineBreak() {
            if (!singleLine) {
                super.insertLineBreak();
            }
        }
    }
}
