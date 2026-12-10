package org.jabref.gui.welcome.components;

import javafx.collections.ListChangeListener;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;

import org.jabref.gui.frame.FileHistoryMenu;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.logic.l10n.Localization;

import org.jspecify.annotations.NullMarked;

@NullMarked
public class RecentSection extends VBox {

    private final FileHistoryMenu fileHistoryMenu;
    private final VBox recentLibrariesBox;

    public RecentSection(FileHistoryMenu fileHistoryMenu) {
        this.fileHistoryMenu = fileHistoryMenu;

        getStyleClass().addAll("align-top-left", "spacing-12");

        Label header = new Label(Localization.lang("Recent"));
        header.getStyleClass().addAll(StyleClasses.WELCOME_HEADER);

        recentLibrariesBox = new VBox();
        recentLibrariesBox.getStyleClass().addAll("welcome-recent-libraries", "align-top-left", "spacing-8");
        updateRecentLibraries();
        fileHistoryMenu.getItems().addListener((ListChangeListener<MenuItem>) _ -> updateRecentLibraries());

        getChildren().addAll(header, recentLibrariesBox);
    }

    private void updateRecentLibraries() {
        if (fileHistoryMenu.getItems().isEmpty()) {
            displayNoRecentLibrariesMessage();
            return;
        }
        recentLibrariesBox.getChildren().clear();
        fileHistoryMenu.disableProperty().unbind();
        fileHistoryMenu.setDisable(false);
        for (MenuItem item : fileHistoryMenu.getItems()) {
            Hyperlink recentLibraryLink = new Hyperlink(item.getText());
            // Shortened to whatever the column offers. Character-wise, not word-wise: a path has
            // hardly any word boundaries, so the word variant drops whole segments and leaves half
            // of the column empty.
            recentLibraryLink.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
            recentLibraryLink.setTooltip(new Tooltip(item.getText()));
            recentLibraryLink.getStyleClass().addAll("welcome-hyperlink", "h4");
            recentLibraryLink.setOnAction(item.getOnAction());
            recentLibrariesBox.getChildren().add(recentLibraryLink);
        }
    }

    private void displayNoRecentLibrariesMessage() {
        recentLibrariesBox.getChildren().clear();
        Label noRecentLibrariesLabel = new Label(Localization.lang("No recent libraries"));
        noRecentLibrariesLabel.getStyleClass().addAll("h4", "text-accent");
        recentLibrariesBox.getChildren().add(noRecentLibrariesLabel);
        fileHistoryMenu.disableProperty().unbind();
        fileHistoryMenu.setDisable(true);
    }
}
