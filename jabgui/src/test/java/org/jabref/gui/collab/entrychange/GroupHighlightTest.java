package org.jabref.gui.collab.entrychange;

import java.util.List;

import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.model.util.Range;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class GroupHighlightTest {
    @Test
    void highlightsOnlyTheRemovedGroupInsideTheGroupsField() {
        JavaFxExtension.invokeAndWait(() -> {
            String source = "title = {AI},\ngroups = {AI Research, AI, ML},";
            Range field = new Range(source.lastIndexOf('{'), source.lastIndexOf('}') + 1);
            List<Range> highlights = new PreviewWithSourceTab.GroupHighlight("ML, AI Research", "deletion").ranges(source, field, ',');
            assertEquals(List.of(new Range(source.lastIndexOf("AI"), source.lastIndexOf("AI") + 2)), highlights);
        });
    }

    @Test
    void respectsCustomSeparatorsAndEscapedNames() {
        JavaFxExtension.invokeAndWait(() -> {
            String source = "{AI\\; ML; Robotics}";
            List<Range> highlights = new PreviewWithSourceTab.GroupHighlight("AI\\; ML", "addition").ranges(source, new Range(0, source.length()), ';');
            assertEquals(List.of(new Range(source.indexOf("Robotics"), source.indexOf("Robotics") + "Robotics".length())), highlights);
        });
    }
}
