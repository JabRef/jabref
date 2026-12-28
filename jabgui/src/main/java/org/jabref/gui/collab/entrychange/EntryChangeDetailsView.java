package org.jabref.gui.collab.entrychange;

import java.util.List;
import java.util.stream.Collectors;

import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import org.jabref.gui.DialogService;
import org.jabref.gui.collab.DatabaseChangeDetailsView;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preview.PreviewViewer;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.StandardField;

import com.tobiasdiez.easybind.EasyBind;

public final class EntryChangeDetailsView extends DatabaseChangeDetailsView {

    public EntryChangeDetailsView(BibEntry oldEntry,
                                  BibEntry newEntry,
                                  BibDatabaseContext databaseContext,
                                  DialogService dialogService,
                                  GuiPreferences preferences,
                                  BibEntryTypesManager entryTypesManager,
                                  PreviewViewer previewViewer,
                                  TaskExecutor taskExecutor,
                                  NativeDesktop nativeDesktop) {
        this(oldEntry, newEntry, databaseContext, dialogService, preferences, entryTypesManager, previewViewer,
                taskExecutor, nativeDesktop, GroupMembershipDiff.Comparison.EMPTY);
    }

    public EntryChangeDetailsView(BibEntry oldEntry,
                                  BibEntry newEntry,
                                  BibDatabaseContext databaseContext,
                                  DialogService dialogService,
                                  GuiPreferences preferences,
                                  BibEntryTypesManager entryTypesManager,
                                  PreviewViewer previewViewer,
                                  TaskExecutor taskExecutor,
                                  NativeDesktop nativeDesktop,
                                  GroupMembershipDiff.Comparison comparison) {
        this(
                oldEntry,
                newEntry,
                databaseContext,
                databaseContext,
                dialogService,
                preferences,
                entryTypesManager,
                previewViewer,
                taskExecutor,
                Localization.lang("In JabRef"),
                Localization.lang("On disk"),
                nativeDesktop,
                comparison
        );
    }

    public EntryChangeDetailsView(BibEntry oldEntry,
                                  BibEntry newEntry,
                                  BibDatabaseContext oldDatabaseContext,
                                  BibDatabaseContext newDatabaseContext,
                                  DialogService dialogService,
                                  GuiPreferences preferences,
                                  BibEntryTypesManager entryTypesManager,
                                  PreviewViewer previewViewer,
                                  TaskExecutor taskExecutor,
                                  String leftLabelText,
                                  String rightLabelText,
                                  NativeDesktop nativeDesktop) {
        this(oldEntry, newEntry, oldDatabaseContext, newDatabaseContext, dialogService, preferences, entryTypesManager,
                previewViewer, taskExecutor, leftLabelText, rightLabelText, nativeDesktop, GroupMembershipDiff.Comparison.EMPTY);
    }

    private EntryChangeDetailsView(BibEntry oldEntry,
                                   BibEntry newEntry,
                                   BibDatabaseContext oldDatabaseContext,
                                   BibDatabaseContext newDatabaseContext,
                                   DialogService dialogService,
                                   GuiPreferences preferences,
                                   BibEntryTypesManager entryTypesManager,
                                   PreviewViewer previewViewer,
                                   TaskExecutor taskExecutor,
                                   String leftLabelText,
                                   String rightLabelText,
                                   NativeDesktop nativeDesktop,
                                   GroupMembershipDiff.Comparison groupComparison) {
        Label inJabRef = new Label(leftLabelText);
        inJabRef.getStyleClass().addAll(StyleClasses.CHANGE_VIEW_HEADER);
        Label onDisk = new Label(rightLabelText);
        onDisk.getStyleClass().addAll(StyleClasses.CHANGE_VIEW_HEADER);

        // we need a copy here as we otherwise would set the same entry twice
        PreviewViewer previewClone = new PreviewViewer(dialogService, preferences, taskExecutor, nativeDesktop);
        previewClone.setDatabaseContext(oldDatabaseContext);
        previewViewer.setDatabaseContext(newDatabaseContext);

        // PreviewViewer is a plain ScrollPane now, so its own scroll bars can be synchronized directly
        previewClone.vvalueProperty().bindBidirectional(previewViewer.vvalueProperty());
        // TODO: Also sync scrolling for BibTeX view.

        boolean groupsChanged = !oldEntry.getField(StandardField.GROUPS).equals(newEntry.getField(StandardField.GROUPS));
        var oldSource = new PreviewWithSourceTab();
        var newSource = new PreviewWithSourceTab();
        if (groupsChanged && groupComparison.highlightGroupChanges()) {
            oldSource.highlightGroupChanges(newEntry, "deletion");
            newSource.highlightGroupChanges(oldEntry, "addition");
        }
        TabPane oldEntryTabPane = oldSource.getPreviewWithSourceTab(oldEntry, oldDatabaseContext, preferences, entryTypesManager, previewClone, Localization.lang("Entry Preview"));
        TabPane newEntryTabPane = newSource.getPreviewWithSourceTab(newEntry, newDatabaseContext, preferences, entryTypesManager, previewViewer, Localization.lang("Entry Preview"));

        EasyBind.subscribe(
                oldEntryTabPane.getSelectionModel().selectedIndexProperty(),
                selectedIndex -> newEntryTabPane.getSelectionModel().select(selectedIndex.intValue()));

        EasyBind.subscribe(newEntryTabPane.getSelectionModel().selectedIndexProperty(), selectedIndex -> {
            if (oldEntryTabPane.getSelectionModel().getSelectedIndex() != selectedIndex.intValue()) {
                oldEntryTabPane.getSelectionModel().select(selectedIndex.intValue());
            }
        });

        VBox containerOld = new VBox(inJabRef, oldEntryTabPane);
        VBox containerNew = new VBox(onDisk, newEntryTabPane);

        List<GroupMembershipDiff> affected = groupComparison.memberships().stream()
                                                            .filter(diff -> diff.affects(oldEntry, newEntry))
                                                            .toList();
        if (!affected.isEmpty()) {
            addCounts(containerOld, oldEntryTabPane, affected, true);
            addCounts(containerNew, newEntryTabPane, affected, false);
        }

        SplitPane split = new SplitPane(containerOld, containerNew);
        split.setOrientation(Orientation.HORIZONTAL);

        this.setAllAnchorsAndAttachChild(split);
    }

    private static void addCounts(VBox pane, TabPane tabs, List<GroupMembershipDiff> affected, boolean original) {
        String counts = affected.stream().map(diff -> {
            String path = String.join(" › ", diff.path().subList(1, diff.path().size()));
            var count = original ? diff.originalCount() : diff.newCount();
            return count.isPresent() ? Localization.lang("%0 (%1)", path, Integer.toString(count.orElseThrow())) : path;
        }).collect(Collectors.joining("\n"));
        Label label = new Label(counts);
        label.setWrapText(true);
        label.setMinHeight(Label.USE_PREF_SIZE);
        ScrollPane scroll = new ScrollPane(label);
        scroll.setFitToWidth(true);
        scroll.setMaxHeight(72);
        scroll.getStyleClass().add("lib-change-scroll-pane");
        pane.getChildren().add(scroll);
        VBox.setVgrow(tabs, Priority.ALWAYS);
    }
}
