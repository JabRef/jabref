package org.jabref.gui.util;

import javafx.scene.Node;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;

import org.jabref.gui.testutils.JavaFxExtension;

import impl.org.controlsfx.skin.RatingSkin;
import org.controlsfx.control.Rating;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class CustomRatingSkinTest {

    @Test
    void clickCallbacksFollowSkinInstallationAndReplacement() {
        JavaFxExtension.invokeAndWait(() -> {
            Rating rating = new Rating(5, 3);
            CustomRatingSkin skin = new CustomRatingSkin(rating);
            clickCurrentStar(rating);
            assertEquals(3, rating.getRating());

            rating.setSkin(skin);
            clickCurrentStar(rating);
            assertEquals(0, rating.getRating());

            rating.setRating(3);
            rating.setSkin(new RatingSkin(rating));
            CustomRatingSkin replacement = new CustomRatingSkin(rating);
            clickCurrentStar(rating);
            assertEquals(3, rating.getRating());

            rating.setSkin(replacement);
            clickCurrentStar(rating);
            assertEquals(0, rating.getRating());
        });
    }

    @Test
    void disposeCanBeCalledAgainAfterSkinReplacement() {
        JavaFxExtension.invokeAndWait(() -> {
            Rating rating = new Rating(5, 3);
            CustomRatingSkin skin = new CustomRatingSkin(rating);
            rating.setSkin(skin);
            rating.setSkin(new RatingSkin(rating));

            skin.dispose();
        });
    }

    private static void clickCurrentStar(Rating rating) {
        Node star = rating.lookup(".ikonli-font-icon");
        // Simulate ControlsFX leaving the rating unchanged when clicking the current star.
        star.setOnMouseClicked(_ -> {
        });
        star.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, false, false, true, new PickResult(star, 0, 0)));
    }
}
