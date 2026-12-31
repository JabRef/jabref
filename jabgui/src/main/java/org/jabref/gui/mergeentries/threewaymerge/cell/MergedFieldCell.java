package org.jabref.gui.mergeentries.threewaymerge.cell;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import com.tobiasdiez.easybind.EasyBind;
import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.BasicTextModel;

public class MergedFieldCell extends ThreeWayMergeCell {
    static final String DEFAULT_STYLE_CLASS = "merged-field";

    private final RichTextArea textArea = new RichTextArea(new BasicTextModel());
    private final boolean singleLine;
    private boolean updatingTextArea;

    public MergedFieldCell(String text, int rowIndex) {
        this(text, rowIndex, false);
    }

    public MergedFieldCell(String text, int rowIndex, boolean singleLine) {
        super(text, rowIndex);
        this.singleLine = singleLine;
        initialize();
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
                }
            });
        }
        textArea.getModel().addListener(change -> {
            if (change.isEdit() && !updatingTextArea) {
                String currentText = getEditorText();
                String normalized = singleLine ? stripLineBreaks(currentText) : currentText;
                if (!normalized.equals(currentText)) {
                    updateTextArea(normalized);
                }
                textProperty().set(normalized);
            }
        });

        setAlignment(Pos.CENTER);
        textArea.setWrapText(!singleLine);
        textArea.setUseContentHeight(true);
        textArea.setContentPadding(new Insets(6, 8, 6, 8));
        HBox.setHgrow(textArea, Priority.ALWAYS);
    }

    private void updateTextArea(String text) {
        String normalized = singleLine ? stripLineBreaks(text) : text;
        if (singleLine && !normalized.equals(text)) {
            textProperty().set(normalized);
            return;
        }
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

    private static String stripLineBreaks(String text) {
        return text.replace("\r", "").replace("\n", "");
    }

    private String getEditorText() {
        return IntStream.range(0, textArea.getParagraphCount())
                        .mapToObj(textArea::getPlainText)
                        .collect(Collectors.joining("\n"));
    }
}
