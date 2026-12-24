package org.jabref.gui.util;

import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import org.jabref.gui.testutils.JavaFxExtension;

import impl.org.controlsfx.skin.RatingSkin;
import org.controlsfx.control.Rating;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class CustomRatingSkinTest {

    @Test
    void clickCallbacksFollowSkinInstallationAndReplacement() {
        JavaFxExtension.invokeAndWait(() -> {
            Rating rating = new Rating(5, 3);
            CustomRatingSkin skin = new CustomRatingSkin(rating);
            clickStarWithoutChangingRating(rating);
            assertEquals(3, rating.getRating());

            rating.setSkin(skin);
            clickStarWithoutChangingRating(rating);
            assertEquals(0, rating.getRating());

            rating.setRating(3);
            rating.setSkin(new RatingSkin(rating));
            CustomRatingSkin replacement = new CustomRatingSkin(rating);
            clickStarWithoutChangingRating(rating);
            assertEquals(3, rating.getRating());

            rating.setSkin(replacement);
            clickStarWithoutChangingRating(rating);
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

    @Test
    void clickingBetweenStarsKeepsRating() {
        JavaFxExtension.invokeAndWait(() -> {
            Rating rating = new Rating(5, 3);
            rating.setSkin(new CustomRatingSkin(rating));

            click(rating, Point2D.ZERO);

            assertEquals(3, rating.getRating());
        });
    }

    @ParameterizedTest
    @CsvSource({"3, 0", "4, 4"})
    void clickingStarClearsOnlyTheCurrentRating(int clickedStar, int expectedRating) {
        JavaFxExtension.invokeAndWait(() -> {
            Rating rating = new Rating(5, 3);
            rating.setSkin(new CustomRatingSkin(rating));
            StackPane root = new StackPane(rating);
            new Scene(root, 200, 80);
            root.applyCss();
            root.layout();

            HBox stars = (HBox) rating.lookup(".container");
            Node star = stars.getChildren().get(clickedStar - 1);
            Point2D center = star.localToScene(star.getBoundsInLocal().getCenterX(), star.getBoundsInLocal().getCenterY());
            click(star, center);

            assertEquals(expectedRating, rating.getRating());
        });
    }

    private static void clickStarWithoutChangingRating(Rating rating) {
        Node star = rating.lookup(".ikonli-font-icon");
        // Simulate ControlsFX leaving the rating unchanged when clicking the current star.
        star.setOnMouseClicked(_ -> {
        });
        click(star, Point2D.ZERO);
    }

    private static void click(Node target, Point2D scenePoint) {
        double x = scenePoint.getX();
        double y = scenePoint.getY();
        target.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, x, y, x, y, MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, false, false, true, new PickResult(target, x, y)));
    }
}
