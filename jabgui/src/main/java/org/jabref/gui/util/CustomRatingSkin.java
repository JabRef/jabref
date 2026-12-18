package org.jabref.gui.util;

import javafx.scene.Node;
import javafx.scene.input.MouseEvent;

import org.jabref.gui.icon.IconTheme;

import impl.org.controlsfx.skin.RatingSkin;
import org.controlsfx.control.Rating;
import org.kordamp.ikonli.javafx.FontIcon;

public class CustomRatingSkin extends RatingSkin {

    private double ratingBeforeClick;

    public CustomRatingSkin(Rating control) {
        super(control);

        consumeMouseEvents(false);

        // A click on the current rating leaves the rating property unchanged, so its listeners are not notified.
        // The filter runs before the clicked star updates the rating and the handler after it; comparing both values
        // reveals such a click.
        control.addEventFilter(MouseEvent.MOUSE_CLICKED, _ -> ratingBeforeClick = control.getRating());
        control.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            // Clicks on the gaps between the stars do not set a rating and thus must not clear it either
            boolean starClicked = event.getTarget() instanceof FontIcon;
            if (starClicked && (control.getRating() == ratingBeforeClick)) {
                control.setRating(0);
            }
        });
    }

    @Override
    protected Node createButtonNode() {
        return IconTheme.JabRefIcons.RANKING.getGraphicNode();
    }
}
