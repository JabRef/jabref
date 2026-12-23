package org.jabref.gui.git;

import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.AnchorPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffHighlighter;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffTextArea;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.SplitDiffHighlighter;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;

import org.jspecify.annotations.NullMarked;

@NullMarked
public final class GitEntryChangeDetailsView extends AnchorPane {

    public GitEntryChangeDetailsView(BibEntry oldEntry,
                                     BibEntry newEntry,
                                     BibDatabaseContext oldDatabaseContext,
                                     BibDatabaseContext newDatabaseContext,
                                     GuiPreferences preferences,
                                     BibEntryTypesManager entryTypesManager,
                                     String oldVersionLabel,
                                     String newVersionLabel,
                                     DiffHighlighter.BasicDiffMethod diffMethod) {
        Label committedVersion = new Label(oldVersionLabel);
        committedVersion.getStyleClass().addAll(StyleClasses.CHANGE_VIEW_HEADER);
        Label savedFile = new Label(newVersionLabel);
        savedFile.getStyleClass().addAll(StyleClasses.CHANGE_VIEW_HEADER);

        DiffTextArea oldSourceArea = createConfiguredTextArea(oldEntry, oldDatabaseContext, preferences, entryTypesManager);
        DiffTextArea newSourceArea = createConfiguredTextArea(newEntry, newDatabaseContext, preferences, entryTypesManager);
        new SplitDiffHighlighter(oldSourceArea, newSourceArea, diffMethod).highlight();

        VBox leftContainer = new VBox(5, committedVersion, oldSourceArea);
        VBox rightContainer = new VBox(5, savedFile, newSourceArea);
        VBox.setVgrow(oldSourceArea, Priority.ALWAYS);
        VBox.setVgrow(newSourceArea, Priority.ALWAYS);
        SplitPane splitPane = new SplitPane(leftContainer, rightContainer);
        splitPane.setOrientation(Orientation.HORIZONTAL);
        splitPane.setDividerPositions(0.5);

        Label legendLabel = new Label(Localization.lang("Red: Removed, Blue: Changed, Green: Added"));
        legendLabel.getStyleClass().addAll(StyleClasses.CHANGE_VIEW_LEGEND);

        VBox resultContainer = new VBox(4, splitPane, legendLabel);
        VBox.setVgrow(splitPane, Priority.ALWAYS);
        setAllAnchorsAndAttachChild(resultContainer);
    }

    private DiffTextArea createConfiguredTextArea(BibEntry entry,
                                                  BibDatabaseContext databaseContext,
                                                  GuiPreferences preferences,
                                                  BibEntryTypesManager entryTypesManager) {
        DiffTextArea textArea = new DiffTextArea();
        textArea.getStyleClass().add("lib-change-text-area");
        textArea.setText(entry.getStringRepresentation(entry, databaseContext.getMode(), entryTypesManager, preferences.getFieldPreferences()));
        return textArea;
    }

    private void setAllAnchorsAndAttachChild(javafx.scene.Node child) {
        double anchorPaneOffset = 8D;
        setLeftAnchor(child, anchorPaneOffset);
        setTopAnchor(child, anchorPaneOffset);
        setRightAnchor(child, anchorPaneOffset);
        setBottomAnchor(child, anchorPaneOffset);
        getChildren().setAll(child);
    }
}
