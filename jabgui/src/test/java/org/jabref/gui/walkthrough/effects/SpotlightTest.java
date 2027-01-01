package org.jabref.gui.walkthrough.effects;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import org.jabref.gui.testutils.JavaFxExtension;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(JavaFxExtension.class)
class SpotlightTest {

    /// A spotlight whose overlay was hidden (its target became invisible) must still be able to move on to the next
    /// target instead of failing on "already attached".
    @Test
    void hiddenSpotlightMovesToNextTarget() {
        JavaFxExtension.invokeAndWait(() -> {
            Button first = new Button("first");
            Button second = new Button("second");
            Pane overlay = new Pane();
            StackPane root = new StackPane(first, second, overlay);
            Stage stage = new Stage();
            stage.setScene(new Scene(root, 300, 200));
            stage.show();
            root.layout();

            Spotlight spotlight = new Spotlight(overlay);
            spotlight.attach(first);
            first.setVisible(false);
            spotlight.updateLayout();
            assertTrue(overlay.getChildren().stream().noneMatch(javafx.scene.Node::isVisible));

            assertDoesNotThrow(() -> spotlight.transitionTo(second));
            assertTrue(overlay.getChildren().stream().anyMatch(javafx.scene.Node::isVisible));
        });
    }

    @Test
    void hiddenPingMovesToNextTarget() {
        JavaFxExtension.invokeAndWait(() -> {
            Button first = new Button("first");
            Button second = new Button("second");
            Pane overlay = new Pane();
            StackPane root = new StackPane(first, second, overlay);
            Stage stage = new Stage();
            stage.setScene(new Scene(root, 300, 200));
            stage.show();
            root.layout();

            Ping ping = new Ping(overlay);
            ping.attach(first);
            first.setVisible(false);
            ping.updateLayout();

            assertDoesNotThrow(() -> ping.transitionTo(second));
        });
    }

    /// The table of a library that was just opened has no size yet, so the overlay is created after the panel was added.
    /// It must not cover the panel. See <https://github.com/JabRef/jabref/issues/18086>.
    @Test
    void overlayCreatedAfterPanelStaysBehindPanel() {
        JavaFxExtension.invokeAndWait(() -> {
            Pane overlay = new Pane();
            StackPane root = new StackPane(overlay);
            Stage stage = new Stage();
            stage.setScene(new Scene(root, 300, 200));
            stage.show();
            root.layout();

            Region target = new Region();
            root.getChildren().addFirst(target);
            Spotlight spotlight = new Spotlight(overlay);
            spotlight.attach(target);
            Button panel = new Button("panel");
            overlay.getChildren().add(panel);

            root.layout();
            spotlight.updateLayout();

            assertEquals(2, overlay.getChildren().size());
            assertEquals(panel, overlay.getChildren().getLast());
        });
    }
}
