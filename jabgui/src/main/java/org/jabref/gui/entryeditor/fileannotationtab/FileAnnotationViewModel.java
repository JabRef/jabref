package org.jabref.gui.entryeditor.fileannotationtab;

import java.util.Optional;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import org.jabref.logic.formatter.bibtexfields.RemoveHyphenatedNewlinesFormatter;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.pdf.AnnotationArea;
import org.jabref.model.pdf.FileAnnotation;
import org.jabref.model.pdf.FileAnnotationType;

public class FileAnnotationViewModel {

    private static final String NEWLINE = "%n".formatted();
    private final FileAnnotation annotation;
    private StringProperty author = new SimpleStringProperty();
    private StringProperty page = new SimpleStringProperty();
    private StringProperty date = new SimpleStringProperty();
    private StringProperty content = new SimpleStringProperty();
    private StringProperty marking = new SimpleStringProperty();

    public FileAnnotationViewModel(FileAnnotation annotation) {
        this.annotation = annotation;
        author.set(annotation.getAuthor());
        page.set(Integer.toString(annotation.getPage()));
        date.set(annotation.getTimeModified().toString().replace('T', ' '));
        setupContentProperties(annotation);
    }

    private void setupContentProperties(FileAnnotation annotation) {
        annotation.getLinkedFileAnnotation().ifPresentOrElse(linkedAnnotation -> {
            this.content.set(linkedAnnotation.getContent());
            String annotationContent = annotation.getContent();
            String illegibleTextMessage = Localization.lang("The marked area does not contain any legible text!");
            String markingContent = annotationContent.isEmpty() ? illegibleTextMessage : annotationContent;
            this.marking.set(removePunctuationMark(markingContent));
        }, () -> {
            String content = annotation.getContent();
            this.content.set(removePunctuationMark(content));
            this.marking.set("");
        });
    }

    public String removePunctuationMark(String content) {
        // remove newlines && hyphens before linebreaks
        content = content.replaceAll("-" + NEWLINE, "");
        content = new RemoveHyphenatedNewlinesFormatter().format(content);
        // remove new lines not preceded by '.' or ':'
        content = content.replaceAll("(?<![.|:])" + NEWLINE, " ");
        return content;
    }

    public String getAuthor() {
        return author.get();
    }

    public String getPage() {
        return page.get();
    }

    public int getPageNumber() {
        return annotation.getPage();
    }

    public Optional<AnnotationArea> getArea() {
        return annotation.getArea();
    }

    public String getDate() {
        return date.get();
    }

    public String getContent() {
        return content.get();
    }

    public StringProperty pageProperty() {
        return page;
    }

    public StringProperty dateProperty() {
        return date;
    }

    public StringProperty contentProperty() {
        return content;
    }

    public StringProperty markingProperty() {
        return marking;
    }

    public StringProperty authorProperty() {
        return author;
    }

    @Override
    public String toString() {
        if (annotation.getLinkedFileAnnotation().isPresent() && this.getContent().isEmpty()) {
            if (FileAnnotationType.UNDERLINE == annotation.getAnnotationType()) {
                return Localization.lang("Empty Underline");
            }
            if (FileAnnotationType.HIGHLIGHT == annotation.getAnnotationType()) {
                return Localization.lang("Empty Highlight");
            }
            return Localization.lang("Empty Marking");
        }

        if (FileAnnotationType.UNDERLINE == annotation.getAnnotationType()) {
            return Localization.lang("Underline") + ": " + this.getContent();
        }
        if (FileAnnotationType.HIGHLIGHT == annotation.getAnnotationType()) {
            return Localization.lang("Highlight") + ": " + this.getContent();
        }

        return super.toString();
    }

    public String getMarking() {
        return marking.get();
    }
}
