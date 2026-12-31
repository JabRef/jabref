package org.jabref.gui.mergeentries.threewaymerge.cell;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import com.tobiasdiez.easybind.EasyBind;
import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.BasicTextModel;

public class MergedFieldCell extends ThreeWayMergeCell {
    static final String DEFAULT_STYLE_CLASS = "merged-field";

    private final RichTextArea textArea = new RichTextArea(new BasicTextModel());
    private boolean updatingTextArea;

    public MergedFieldCell(String text, int rowIndex) {
        super(text, rowIndex);
        initialize();
    }

    private void initialize() {
        getStyleClass().add(DEFAULT_STYLE_CLASS);
        initializeTextArea();
        getChildren().add(textArea);
    }

    private void initializeTextArea() {
        EasyBind.subscribe(textProperty(), this::updateTextArea);
        textArea.getModel().addListener(change -> {
            if (change.isEdit() && !updatingTextArea) {
                textProperty().set(getEditorText());
            }
        });

        setAlignment(Pos.CENTER);
        textArea.setWrapText(true);
        textArea.setUseContentHeight(true);
        textArea.setContentPadding(new Insets(6, 8, 6, 8));
        HBox.setHgrow(textArea, Priority.ALWAYS);
    }

    private void updateTextArea(String text) {
        if (text.equals(getEditorText())) {
            return;
        }
        updatingTextArea = true;
        try {
            textArea.replaceText(TextPos.ZERO, textArea.getDocumentEnd(), text);
        } finally {
            updatingTextArea = false;
        }
    }

    private String getEditorText() {
        return IntStream.range(0, textArea.getParagraphCount())
                        .mapToObj(textArea::getPlainText)
                        .collect(Collectors.joining("\n"));
    }
}
