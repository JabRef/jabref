package org.jabref.gui.collab.metedatachange;

import java.util.List;

import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import org.jabref.gui.collab.DatabaseChangeDetailsView;
import org.jabref.gui.collab.groupchange.GroupChangeDetailsView;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffHighlighter;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.logic.bibtex.comparator.MetaDataDiff;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.l10n.Localization;

public final class MetadataChangeDetailsView extends DatabaseChangeDetailsView {

    public MetadataChangeDetailsView(MetadataChange metadataChange, GlobalCitationKeyPatterns globalCitationKeyPatterns) {
        this(metadataChange, globalCitationKeyPatterns, List.of());
    }

    public MetadataChangeDetailsView(MetadataChange metadataChange, GlobalCitationKeyPatterns globalCitationKeyPatterns, List<GroupMembershipDiff> memberships) {
        this(metadataChange, globalCitationKeyPatterns, Localization.lang("In JabRef"), Localization.lang("On disk"), DiffHighlighter.BasicDiffMethod.CHARS, memberships);
    }

    public MetadataChangeDetailsView(MetadataChange metadataChange,
                                     GlobalCitationKeyPatterns globalCitationKeyPatterns,
                                     String leftLabelText,
                                     String rightLabelText,
                                     DiffHighlighter.BasicDiffMethod diffMethod) {
        this(metadataChange, globalCitationKeyPatterns, leftLabelText, rightLabelText, diffMethod, List.of());
    }

    private MetadataChangeDetailsView(MetadataChange metadataChange,
                                      GlobalCitationKeyPatterns globalCitationKeyPatterns,
                                      String leftLabelText,
                                      String rightLabelText,
                                      DiffHighlighter.BasicDiffMethod diffMethod,
                                      List<GroupMembershipDiff> memberships) {
        VBox container = new VBox(12);

        List<MetaDataDiff.Difference> differences = metadataChange.getMetaDataDiff().getDifferences(globalCitationKeyPatterns);
        boolean groupsOnly = differences.size() == 1 && differences.getFirst().differenceType() == MetaDataDiff.DifferenceType.GROUPS;
        if (memberships.isEmpty() || !groupsOnly) {
            Label header = new Label(Localization.lang("The following metadata changed:"));
            header.getStyleClass().addAll(StyleClasses.SECTION_HEADER);
            container.getChildren().add(header);
        }

        for (MetaDataDiff.Difference diff : differences) {
            addDifferenceView(container, diff, metadataChange, leftLabelText, rightLabelText, diffMethod, memberships);
        }

        this.setAllAnchorsAndAttachChild(container);
    }

    /// Adds a view for a specific metadata difference to the container.
    /// Default view if not a group diff.
    ///
    /// @param container      The parent container to add the difference view to
    /// @param diff           The metadata difference to display
    /// @param metadataChange The metadata change object containing all changes
    private void addDifferenceView(VBox container,
                                   MetaDataDiff.Difference diff,
                                   MetadataChange metadataChange,
                                   String leftLabelText,
                                   String rightLabelText,
                                   DiffHighlighter.BasicDiffMethod diffMethod,
                                   List<GroupMembershipDiff> memberships) {
        Label typeLabel = new Label(getDifferenceString(diff.differenceType()));
        typeLabel.getStyleClass().add("diff-type-label");
        container.getChildren().add(typeLabel);

        // Show appropriate view based on difference type
        if (diff.differenceType() == MetaDataDiff.DifferenceType.GROUPS) {
            var comparison = GroupChangeDetailsView.createGroupDiffSplitPane(
                    metadataChange.getMetaDataDiff().getOriginalMetaData().getGroups(),
                    metadataChange.getMetaDataDiff().getNewMetaData().getGroups(),
                    leftLabelText, rightLabelText, diffMethod, memberships);
            VBox.setVgrow(comparison, Priority.ALWAYS);
            container.getChildren().add(comparison);
        } else {
            container.getChildren().add(createDefaultDiffScrollPane(diff));
        }
    }

    /// Creates a scroll pane showing simple text differences.
    ///
    /// @param diff The difference to display
    /// @return Configured ScrollPane showing the difference
    private ScrollPane createDefaultDiffScrollPane(MetaDataDiff.Difference diff) {
        VBox diffContainer = new VBox(12);

        // Show both original and new values
        diffContainer.getChildren().add(new Label(diff.originalObject().toString()));
        diffContainer.getChildren().add(new Label(diff.newObject().toString()));

        ScrollPane scrollPane = new ScrollPane(diffContainer);
        scrollPane.setFitToWidth(true);
        return scrollPane;
    }

    private String getDifferenceString(MetaDataDiff.DifferenceType changeType) {
        return switch (changeType) {
            case PROTECTED ->
                    Localization.lang("Library protection");
            case GROUPS ->
                    Localization.lang("Modified groups tree");
            case ENCODING ->
                    Localization.lang("Library encoding");
            case SAVE_SORT_ORDER ->
                    Localization.lang("Save sort order");
            case FORMATTING ->
                    Localization.lang("Formatting rules");
            case KEY_PATTERNS ->
                    Localization.lang("Key patterns");
            case USER_FILE_DIRECTORY ->
                    Localization.lang("User-specific file directory");
            case LATEX_FILE_DIRECTORY ->
                    Localization.lang("LaTeX file directory");
            case DEFAULT_KEY_PATTERN ->
                    Localization.lang("Default pattern");
            case SAVE_ACTIONS ->
                    Localization.lang("Save actions");
            case MODE ->
                    Localization.lang("Library mode");
            case LIBRARY_SPECIFIC_FILE_DIRECTORY ->
                    Localization.lang("Library-specific file directory");
            case CONTENT_SELECTOR ->
                    Localization.lang("Content selectors");
        };
    }
}
