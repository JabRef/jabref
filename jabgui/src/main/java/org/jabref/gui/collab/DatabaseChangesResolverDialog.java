package org.jabref.gui.collab;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javafx.beans.property.SimpleStringProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;

import org.jabref.gui.DialogService;
import org.jabref.gui.collab.groupchange.GroupMembershipDiffView;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preview.PreviewViewer;
import org.jabref.gui.util.BaseDialog;
import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;

import com.airhacks.afterburner.views.ViewLoader;
import com.tobiasdiez.easybind.EasyBind;
import jakarta.inject.Inject;
import org.controlsfx.control.MasterDetailPane;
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

    public void setGroupMembershipChanges(List<GroupMembershipDiff> memberships) {
        if (memberships.isEmpty()) {
            return;
        }

        GroupMembershipDiffView header = new GroupMembershipDiffView(memberships);
        getDialogPane().setHeader(header);
        getDialogPane().setPrefHeight(getDialogPane().getPrefHeight() + header.getMaxHeight());
        // Leave room for all three action buttons when large fonts and the header share the dialog.
        materDetailPane.setDividerPosition(0.6);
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
                DatabaseChangeDetailsView detailsView = DETAILS_VIEW_CACHE.computeIfAbsent(selectedChange, databaseChangeDetailsViewFactory::create);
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
