package org.jabref.gui.externalfiles;

import java.util.Optional;

import javafx.application.Platform;
import javafx.scene.control.ButtonType;
import javafx.stage.Stage;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.util.FileUpdateMonitor;

import jakarta.inject.Inject;
import org.controlsfx.dialog.Wizard;

public class UnlinkedFilesWizard {

    private static final double WIZARD_WIDTH = 650;
    private static final double WIZARD_HEIGHT = 550;

    @Inject private GuiPreferences preferences;
    @Inject private DialogService dialogService;
    @Inject private StateManager stateManager;
    @Inject private TaskExecutor taskExecutor;
    @Inject private FileUpdateMonitor fileUpdateMonitor;

    private UnlinkedFilesDialogViewModel viewModel;
    private BibDatabaseContext bibDatabaseContext;

    private Wizard wizard;
    private SearchConfigurationPage page1;
    private FileSelectionPage page2;
    private ImportResultsPage page3;

    public UnlinkedFilesWizard() {
    }

    public void show() {
        if (!initializeWizard()) {
            return;
        }

        Platform.runLater(() -> {
            if (page1.getScene() != null
                    && page1.getScene().getWindow() instanceof Stage stage) {

                stage.setResizable(true);
                stage.setWidth(WIZARD_WIDTH);
                stage.setHeight(WIZARD_HEIGHT);

                IconTheme.applyLogo(stage);
            }
        });

        Optional<ButtonType> result =
                dialogService.showCustomDialogAndWait(wizard.getDialog());

        page2.shutdown();

        if (result.isPresent()) {
            if (result.get() == ButtonType.FINISH) {
                saveConfiguration();
            } else if (result.get() == ButtonType.CANCEL) {
                viewModel.cancelTasks();
            }
        } else {
            viewModel.cancelTasks();
        }
    }

    private boolean initializeWizard() {
        Optional<BibDatabaseContext> activeDatabase =
                stateManager.getActiveDatabase();

        if (activeDatabase.isEmpty()) {
            dialogService.showErrorDialogAndWait(
                    Localization.lang("No library selected"),
                    Localization.lang(
                            "Please open or select a library before searching for unlinked files.")
            );

            return false;
        }

        bibDatabaseContext = activeDatabase.get();

        viewModel = new UnlinkedFilesDialogViewModel(
                dialogService,
                stateManager.getUndoManager(bibDatabaseContext),
                fileUpdateMonitor,
                preferences,
                stateManager,
                taskExecutor
        );

        page1 = new SearchConfigurationPage(
                viewModel,
                bibDatabaseContext,
                preferences
        );

        page2 = new FileSelectionPage(
                stateManager,
                viewModel,
                preferences.getImportFormatPreferences(),
                taskExecutor
        );

        page3 = new ImportResultsPage(viewModel);

        configurePageSizes();

        wizard = new Wizard();

        wizard.setTitle(
                Localization.lang("Search for unlinked local files")
        );

        wizard.setFlow(
                new Wizard.LinearFlow(page1, page2, page3)
        );

        removeWizardGraphics();

        return true;
    }

    private void configurePageSizes() {
        page1.setPrefSize(WIZARD_WIDTH, WIZARD_HEIGHT);
        page2.setPrefSize(WIZARD_WIDTH, WIZARD_HEIGHT);
        page3.setPrefSize(WIZARD_WIDTH, WIZARD_HEIGHT);

        page1.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        page2.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        page3.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
    }

    private void removeWizardGraphics() {
        page1.setGraphic(null);
        page2.setGraphic(null);
        page3.setGraphic(null);

        var dialogPane = wizard.getDialog().getDialogPane();
        dialogPane.setGraphic(null);

        wizard.getDialog().setOnShown(event ->
                Platform.runLater(this::hideHeaderGraphics)
        );

        dialogPane.graphicProperty().addListener((_, _, _) ->
                Platform.runLater(this::hideHeaderGraphics)
        );
    }

    private void hideHeaderGraphics() {
        var dialogPane = wizard.getDialog().getDialogPane();

        dialogPane.lookupAll(".graphic-container").forEach(node -> {
            node.setVisible(false);
            node.setManaged(false);
        });
    }


    private void saveConfiguration() {

        if (viewModel.selectedExtensionProperty().get() != null) {
            preferences.getUnlinkedFilesDialogPreferences()
                       .setUnlinkedFilesSelectedExtension(
                               viewModel.selectedExtensionProperty()
                                        .get()
                                        .getName()
                       );
        }

        if (viewModel.selectedDateProperty().get() != null) {
            preferences.getUnlinkedFilesDialogPreferences()
                       .setUnlinkedFilesSelectedDateRange(
                               viewModel.selectedDateProperty().get()
                       );
        }

        if (viewModel.selectedSortProperty().get() != null) {
            preferences.getUnlinkedFilesDialogPreferences()
                       .setUnlinkedFilesSelectedSort(
                               viewModel.selectedSortProperty().get()
                       );
        }
    }
}
