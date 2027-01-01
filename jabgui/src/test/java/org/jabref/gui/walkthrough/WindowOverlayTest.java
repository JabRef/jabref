package org.jabref.gui.walkthrough;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.collections.MapChangeListener;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import org.jabref.gui.StateManager;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.walkthrough.declarative.step.PanelPosition;
import org.jabref.gui.walkthrough.declarative.step.PanelStep;
import org.jabref.gui.walkthrough.declarative.step.WalkthroughStep;

import com.airhacks.afterburner.injection.Injector;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class WindowOverlayTest {

    private final Region sidePane = new Region();
    private final Region table = new Region();
    private final BorderPane mainContent = new BorderPane();
    private final WalkthroughPane walkthroughPane = new WalkthroughPane();

    @BeforeEach
    void setUp() {
        Injector.setModelOrService(KeyBindingRepository.class, new KeyBindingRepository());
        Injector.setModelOrService(StateManager.class, mock(StateManager.class));
        Injector.setModelOrService(ClipBoardManager.class, mock(ClipBoardManager.class));

        JavaFxExtension.invokeAndWait(() -> {
            sidePane.setPrefWidth(200);
            mainContent.setLeft(sidePane);
            StackPane root = new StackPane(mainContent, walkthroughPane);
            Stage stage = new Stage();
            stage.setScene(new Scene(root, 800, 600));
            stage.show();
            root.layout();
        });
    }

    @Test
    void bottomPanelIsAlignedWithTable() {
        JavaFxExtension.invokeAndWait(() -> {
            Region rightPane = new Region();
            rightPane.setPrefWidth(100);
            mainContent.setRight(rightPane);
            mainContent.setCenter(table);
            mainContent.getScene().getRoot().layout();

            Node panel = showBottomPanel();

            assertEquals(new Insets(0, 100, 0, 200), StackPane.getMargin(panel));
        });
    }

    @Test
    void bottomPanelIsAlignedOnceTableIsLaidOut() throws Exception {
        CompletableFuture<Insets> updatedMargin = new CompletableFuture<>();
        JavaFxExtension.invokeAndWait(() -> {
            mainContent.setCenter(table);
            Node panel = showBottomPanel();
            completeOnMarginChange(panel, updatedMargin);
        });

        assertEquals(new Insets(0, 0, 0, 200), updatedMargin.get(10, TimeUnit.SECONDS));
    }

    @Test
    void bottomPanelFollowsTableWhenSidePaneIsResized() throws Exception {
        CompletableFuture<Insets> updatedMargin = new CompletableFuture<>();
        JavaFxExtension.invokeAndWait(() -> {
            mainContent.setCenter(table);
            mainContent.getScene().getRoot().layout();
            Node panel = showBottomPanel();
            completeOnMarginChange(panel, updatedMargin);

            sidePane.setPrefWidth(300);
        });

        assertEquals(new Insets(0, 0, 0, 300), updatedMargin.get(10, TimeUnit.SECONDS));
    }

    private Node showBottomPanel() {
        WindowOverlay overlay = new WindowOverlay(walkthroughPane.getScene().getWindow(), walkthroughPane, mock(Walkthrough.class));
        PanelStep step = WalkthroughStep.panel("Title").position(PanelPosition.BOTTOM).build();
        overlay.showPanel(step, table, () -> {
        });
        return walkthroughPane.getChildren().getFirst();
    }

    /// The margin is part of the node's properties, which allows waiting for the delayed update without a fixed sleep.
    private static void completeOnMarginChange(Node panel, CompletableFuture<Insets> updatedMargin) {
        panel.getProperties().addListener((MapChangeListener<Object, Object>) change -> {
            if (change.wasAdded() && change.getValueAdded() instanceof Insets margin) {
                updatedMargin.complete(margin);
            }
        });
    }
}
