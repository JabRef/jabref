package org.jabref.gui.collab;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javafx.beans.property.SimpleStringProperty;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preview.PreviewViewer;
import org.jabref.gui.util.BaseDialog;
import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;

import com.airhacks.afterburner.views.ViewLoader;
import com.tobiasdiez.easybind.EasyBind;
import jakarta.inject.Inject;
import org.controlsfx.control.MasterDetailPane;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DatabaseChangesResolverDialog extends BaseDialog<Boolean> {
    private final static Logger LOGGER = LoggerFactory.getLogger(DatabaseChangesResolverDialog.class);
    /// Reconstructing the details view to preview an [DatabaseChange] every time it's selected is a heavy operation.
    /// It is also useless because changes are static and if the change data is static then the view doesn't have to change
    /// either. This cache is used to ensure that we only create the detail view instance once for each [DatabaseChange].
    private final Map<DatabaseChange, DatabaseChangeDetailsView> DETAILS_VIEW_CACHE = new HashMap<>();

    @FXML
    private MasterDetailPane materDetailPane;
    @FXML
    private TableView<DatabaseChange> changesTableView;
    @FXML
    private TableColumn<DatabaseChange, String> changeName;
    @FXML
    private Button askUserToResolveChangeButton;
    @FXML
    private BorderPane changeInfoPane;

    private final List<DatabaseChange> changes;
    private final BibDatabaseContext database;
    private final GroupMembershipDiff.Comparison comparison;
    private final @Nullable Path backupPath;

    private ExternalChangesResolverViewModel viewModel;

    private boolean areAllChangesAccepted;
    private boolean areAllChangesDenied;

    @Inject private DialogService dialogService;
    @Inject private GuiPreferences preferences;
    @Inject private BibEntryTypesManager entryTypesManager;
    @Inject private TaskExecutor taskExecutor;
    @Inject private NativeDesktop nativeDesktop;

    /// A dialog going through the given `changes`, which are diffs to the provided `database`.
    /// The dialog collects the user's accept, deny, or merge decisions so callers can apply the resolved changes afterward.
    ///
    /// @param changes  The list of changes
    /// @param database The database whose current state is compared and previewed
    public DatabaseChangesResolverDialog(List<DatabaseChange> changes, BibDatabaseContext database, String dialogTitle) {
        this(changes, database, dialogTitle, null);
    }

    public DatabaseChangesResolverDialog(List<DatabaseChange> changes, BibDatabaseContext database, String dialogTitle, @Nullable Path backupPath) {
        this(changes, database, dialogTitle, backupPath, GroupMembershipDiff.Comparison.EMPTY);
    }

    public DatabaseChangesResolverDialog(List<DatabaseChange> changes, BibDatabaseContext database, String dialogTitle, @Nullable Path backupPath, GroupMembershipDiff.Comparison comparison) {
        this.backupPath = backupPath;
        this.comparison = comparison;
        this.changes = changes;
        this.database = database;

        this.setTitle(dialogTitle);
        ViewLoader.view(this)
                  .load()
                  .setAsDialogPane(this);

        this.setResultConverter(_ -> {
            if (viewModel.areAllChangesResolved()) {
                LOGGER.info("External changes are resolved successfully");
                return true;
            } else {
                LOGGER.info("External changes aren't resolved");
                return false;
            }
        });
    }

    public boolean areAllChangesAccepted() {
        return areAllChangesAccepted;
    }

    public boolean areAllChangesDenied() {
        return areAllChangesDenied;
    }

    public boolean resolvedChangesMatchDisk() {
        return viewModel.resolvedChangesMatchDisk();
    }

    public List<DatabaseChange> getResolvedChanges() {
        return viewModel.getResolvedChanges();
    }

    @FXML
    private void initialize() {
        PreviewViewer previewViewer = new PreviewViewer(dialogService, preferences, taskExecutor, nativeDesktop);
        previewViewer.setDatabaseContext(database);
        DatabaseChangeDetailsViewFactory databaseChangeDetailsViewFactory = new DatabaseChangeDetailsViewFactory(database, dialogService, preferences, entryTypesManager, previewViewer, taskExecutor, nativeDesktop);

        if (!comparison.memberships().isEmpty()) {
            materDetailPane.setDividerPosition(0.4);
        }

        Path reviewedBackup = backupPath;
        if (reviewedBackup != null) {
            addBackupLink(reviewedBackup);
        }

        viewModel = new ExternalChangesResolverViewModel(changes);

        changeName.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getName()));
        askUserToResolveChangeButton.disableProperty().bind(viewModel.canAskUserToResolveChangeProperty().not());

        changesTableView.setItems(viewModel.getVisibleChanges());
        // Think twice before setting this to MULTIPLE...
        changesTableView.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);
        changesTableView.getSelectionModel().selectFirst();

        viewModel.selectedChangeProperty().bind(changesTableView.getSelectionModel().selectedItemProperty());
        EasyBind.subscribe(viewModel.selectedChangeProperty(), selectedChange -> {
            if (selectedChange != null) {
                DatabaseChangeDetailsView detailsView = DETAILS_VIEW_CACHE.computeIfAbsent(selectedChange, change -> databaseChangeDetailsViewFactory.create(change, comparison));
                changeInfoPane.setCenter(detailsView);
            }
        });

        EasyBind.subscribe(viewModel.areAllChangesResolvedProperty(), isResolved -> {
            if (isResolved) {
                areAllChangesAccepted = viewModel.areAllChangesAccepted();
                areAllChangesDenied = viewModel.areAllChangesDenied();
                close();
            }
        });
    }

    // [impl->req~jabgui.autosaveandbackup.reveal-reviewed-file~1]
    private void addBackupLink(Path reviewedBackup) {
        Hyperlink link = new Hyperlink(Localization.lang("On disk"));
        link.setTooltip(new Tooltip(reviewedBackup.toString()));
        link.setOnAction(_ -> {
            try {
                nativeDesktop.revealFileInSystemFileBrowser(reviewedBackup);
            } catch (IOException e) {
                LOGGER.debug("Could not reveal reviewed backup {}", reviewedBackup, e);
                dialogService.showErrorDialogAndWait(Localization.lang("Open folder"), e);
            }
        });
        BorderPane.setAlignment(link, Pos.CENTER_RIGHT);
        changeInfoPane.setTop(link);
    }

    @FXML
    public void denyChanges() {
        viewModel.denyChange();
    }

    @FXML
    public void acceptChanges() {
        viewModel.acceptChange();
    }

    @FXML
    public void askUserToResolveChange() {
        viewModel.getSelectedChange().flatMap(DatabaseChange::getExternalChangeResolver)
                 .flatMap(DatabaseChangeResolver::askUserToResolveChange).ifPresent(viewModel::acceptMergedChange);
    }
}
