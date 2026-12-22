package org.jabref.gui.util;

import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.input.MouseEvent;

import org.jabref.gui.icon.IconTheme;

import impl.org.controlsfx.skin.RatingSkin;
import org.controlsfx.control.Rating;
import org.kordamp.ikonli.javafx.FontIcon;

public class CustomRatingSkin extends RatingSkin {

    private final EventHandler<MouseEvent> clickFilter;
    private final EventHandler<MouseEvent> clickHandler;
    private double ratingBeforeClick;

    public CustomRatingSkin(Rating control) {
        super(control);

        // A click on the current rating leaves the rating property unchanged, so its listeners are not notified.
        // The filter runs before the clicked star updates the rating and the handler after it; comparing both values
        // reveals such a click.
        clickFilter = _ -> ratingBeforeClick = getSkinnable().getRating();
        clickHandler = event -> {
            Rating rating = getSkinnable();
            // Clicks on the gaps between the stars do not set a rating and thus must not clear it either
            boolean starClicked = event.getTarget() instanceof FontIcon;
            if (starClicked && (rating.getRating() == ratingBeforeClick)) {
                rating.setRating(0);
            }
        };
    }

    @Override
    public void install() {
        super.install();
        Rating control = getSkinnable();
        consumeMouseEvents(false);
        control.addEventFilter(MouseEvent.MOUSE_CLICKED, clickFilter);
        control.addEventHandler(MouseEvent.MOUSE_CLICKED, clickHandler);
    }

    @Override
    public void dispose() {
        Rating control = getSkinnable();
        if (control == null) {
            return;
        }
        control.removeEventFilter(MouseEvent.MOUSE_CLICKED, clickFilter);
        control.removeEventHandler(MouseEvent.MOUSE_CLICKED, clickHandler);
        super.dispose();
    }

    @Override
    protected Node createButtonNode() {
        return IconTheme.JabRefIcons.RANKING.getGraphicNode();
    }
}
