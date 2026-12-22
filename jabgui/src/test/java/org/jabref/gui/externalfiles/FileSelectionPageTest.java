package org.jabref.gui.externalfiles;

import java.nio.file.Path;
import java.util.Optional;

import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TitledPane;
import javafx.scene.control.TreeItem;
import javafx.stage.Stage;

import org.jabref.gui.StateManager;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.gui.util.FileNodeViewModel;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.DelayTaskThrottler;
import org.jabref.logic.util.TaskExecutor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
class FileSelectionPageTest extends JavaFxTest {

    private FileSelectionPage page;
    private SimpleObjectProperty<Optional<FileNodeViewModel>> treeRoot;

    @Override
    public void start(Stage stage) {
        UnlinkedFilesDialogViewModel viewModel = mock(UnlinkedFilesDialogViewModel.class);
        when(viewModel.progressValueProperty()).thenReturn(new SimpleDoubleProperty());
        when(viewModel.progressTextProperty()).thenReturn(new SimpleStringProperty());
        when(viewModel.taskActiveProperty()).thenReturn(new SimpleBooleanProperty());
        treeRoot = new SimpleObjectProperty<>(Optional.empty());
        when(viewModel.treeRootProperty()).thenReturn(treeRoot);
        when(viewModel.checkedFileListProperty()).thenReturn(new SimpleListProperty<>(FXCollections.<TreeItem<FileNodeViewModel>>observableArrayList()));

        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        when(taskExecutor.createThrottler(300)).thenReturn(mock(DelayTaskThrottler.class));

        page = new FileSelectionPage(
                mock(StateManager.class),
                viewModel,
                mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS),
                taskExecutor);

        // The result content (including the preview pane) is only shown once a search has produced a tree
        treeRoot.set(Optional.of(new FileNodeViewModel(Path.of(""))));

        stage.setScene(new Scene(page));
        stage.show();
    }

    /// [utest->req~jabgui.externalfiles.unlinked-files.preview.close~1]
    @Test
    void previewPaneCanBeClosedAndShownAgain() {
        Button closeButton = findButtonWithTooltip(Localization.lang("Close PDF preview"));

        interact(closeButton::fire);

        assertEquals(0, previewPanes());
        Button showButton = JavaFxExtension.lookup(
                page,
                ".button",
                Button.class,
                button -> Localization.lang("Show PDF preview").equals(button.getText()));
        assertTrue(showButton.isVisible());

        interact(showButton::fire);

        assertEquals(1, previewPanes());
        assertFalse(showButton.isVisible());
    }

    @Test
    void headerIsShownOnlyWhenSearchResultsAreAvailable() {
        interact(() -> {
            treeRoot.set(Optional.empty());
            assertNull(page.getHeaderText());

            treeRoot.set(Optional.of(new FileNodeViewModel(Path.of(""))));
            assertEquals(Localization.lang("Select files to import"), page.getHeaderText());

            treeRoot.set(Optional.empty());
            assertNull(page.getHeaderText());
        });
    }

    private Button findButtonWithTooltip(String tooltipText) {
        return JavaFxExtension.lookup(
                page,
                ".button",
                Button.class,
                button -> Optional.ofNullable(button.getTooltip())
                                  .map(tooltip -> tooltip.getText())
                                  .filter(tooltipText::equals)
                                  .isPresent());
    }

    private long previewPanes() {
        return JavaFxExtension.lookupAll(
                page,
                ".titled-pane",
                TitledPane.class,
                pane -> Localization.lang("PDF preview").equals(pane.getText())).size();
    }
}
