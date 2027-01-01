package org.jabref.gui.dialogs;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.layout.AnchorPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import org.jabref.gui.DialogService;
import org.jabref.gui.JabRefGuiStateManager;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.backup.BackupResolverDialog;
import org.jabref.gui.bibtexhighlighter.BibTeXCodeArea;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.DatabaseChangesResolverDialog;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preview.PreviewPreferences;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.logic.bibtex.comparator.BibDatabaseDiff;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Language;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.layout.LayoutFormatterPreferences;
import org.jabref.logic.preview.CustomizedPreviewStyle;
import org.jabref.logic.preview.TextBasedPreviewLayout;
import org.jabref.logic.undo.UndoStep;
import org.jabref.logic.util.BackupFileType;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.BackupFileUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.util.FileUpdateMonitor;

import com.airhacks.afterburner.injection.Injector;
import org.controlsfx.control.HyperlinkLabel;
import org.controlsfx.control.MasterDetailPane;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
class BackupUIManagerTest extends JavaFxTest {

    private DialogService dialogService;
    private GuiPreferences preferences;

    @BeforeEach
    void setUp() {
        Localization.setLanguage(Language.ENGLISH);
        dialogService = mock(DialogService.class);
        preferences = mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS);
    }

    @AfterEach
    void tearDown() {
        Injector.forgetAll();
    }

    @Test
    void failedRestoreShowsBackupPathAndCause(@TempDir Path tempDir) throws IOException {
        Path backupDir = tempDir.resolve("backups");
        when(preferences.getFilePreferences().getBackupDirectory()).thenReturn(backupDir);
        when(dialogService.showCustomDialogAndWait(any(BackupResolverDialog.class)))
                .thenReturn(Optional.of(BackupResolverDialog.RESTORE_FROM_BACKUP));

        Path originalFile = tempDir.resolve("library.bib");
        Files.createDirectory(originalFile);
        Files.writeString(originalFile.resolve("existing-file"), "existing content");
        Path backupFile = BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(originalFile, BackupFileType.BACKUP, backupDir);
        Files.writeString(backupFile, "@article{backup}");
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.emptyObservableList());

        interact(() -> BackupUIManager.showRestoreBackupDialog(
                dialogService,
                tabContainer,
                originalFile,
                preferences,
                mock(BibEntryTypesManager.class),
                mock(FileUpdateMonitor.class),
                new JabRefGuiStateManager(),
                mock(NativeDesktop.class)));

        verify(dialogService).showErrorDialogAndWait(
                eq(Localization.lang("Restore backup")),
                eq(Localization.lang("Could not restore the backup file '%0'.", backupFile)),
                any(DirectoryNotEmptyException.class));
    }

    // [utest->req~jabgui.autosaveandbackup.reveal-reviewed-file~1]
    @Test
    void reviewBackupRevealsComparedFileWhenOnlyAnEntryWasAdded(@TempDir Path tempDir) throws IOException {
        Path backupDir = tempDir.resolve("backups");
        acceptAllChangesWhenReviewingBackup(backupDir);
        NativeDesktop nativeDesktop = mock(NativeDesktop.class);
        Injector.setModelOrService(NativeDesktop.class, nativeDesktop);

        Path originalFile = tempDir.resolve("library.bib");
        Files.writeString(originalFile, "@Article{original, title = {Original}}\n");
        Path backupFile = BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(originalFile, BackupFileType.BACKUP, backupDir);
        Files.writeString(backupFile, Files.readString(originalFile) + "@Article{added, title = {Added}}\n");
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.emptyObservableList());
        doAnswer(invocation -> {
            DatabaseChangesResolverDialog dialog = invocation.getArgument(0);
            assertEquals(1, dialog.getResolvedChanges().size());
            dialog.show();
            try {
                Hyperlink link = assertInstanceOf(Hyperlink.class, dialog.getDialogPane().lookup(".hyperlink"));
                assertEquals(backupFile.toString(), link.getTooltip().getText());
                link.fire();
                dialog.getResolvedChanges().forEach(DatabaseChange::accept);
            } finally {
                dialog.close();
            }
            return Optional.of(true);
        }).when(dialogService).showCustomDialogAndWait(any(DatabaseChangesResolverDialog.class));

        BackupUIManager.showRestoreBackupDialog(dialogService, tabContainer, originalFile, preferences,
                mock(BibEntryTypesManager.class), mock(FileUpdateMonitor.class), new JabRefGuiStateManager(), nativeDesktop);

        verify(nativeDesktop).revealFileInSystemFileBrowser(backupFile);
    }

    /// The review runs while the library is still being opened, so no tab exists for it yet and the active tab may be
    /// absent altogether (welcome tab, startup). The review must not depend on it. The backup adds groups to a library
    /// without groups, which produces a metadata change and a group change; accepting both has to install the groups.
    // [utest->req~ux.library-comparison.background~1]
    @Test
    void reviewBackupAcceptingAllChangesWorksWithoutAnActiveTab(@TempDir Path tempDir) throws IOException {
        Path backupDir = tempDir.resolve("backups");
        acceptAllChangesWhenReviewingBackup(backupDir);

        Path originalFile = tempDir.resolve("library.bib");
        Files.writeString(originalFile, "@Article{original, title = {Original}}");
        Path backupFile = BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(originalFile, BackupFileType.BACKUP, backupDir);
        Files.writeString(backupFile, """
                @Article{original,
                  title = {Original},
                }
                @Article{added,
                  title = {Added},
                }

                @Comment{jabref-meta: grouping:
                0 AllEntriesGroup:;
                1 StaticGroup:TODO\\;0\\;1\\;0x8a8a8aff\\;\\;\\;;
                }
                """);

        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.emptyObservableList());

        // Called off the JavaFX thread, as the library loading task does
        Optional<ParserResult> result;
        try (var comparison = mockStatic(BibDatabaseDiff.class, invocation -> {
            assertFalse(Platform.isFxApplicationThread());
            return invocation.callRealMethod();
        })) {
            result = BackupUIManager.showRestoreBackupDialog(
                    dialogService,
                    tabContainer,
                    originalFile,
                    preferences,
                    mock(BibEntryTypesManager.class),
                    mock(FileUpdateMonitor.class),
                    new JabRefGuiStateManager(),
                    mock(NativeDesktop.class));

            comparison.verify(() -> BibDatabaseDiff.compare(any(), any(), any()));
        }

        BibDatabaseContext restored = result.orElseThrow().getDatabaseContext();
        assertEquals(2, restored.getDatabase().getEntryCount());
        assertEquals(List.of("TODO"), restored.getMetaData().getGroups().orElseThrow().getChildren().stream().map(GroupTreeNode::getName).toList());
    }

    /// Accepted changes make the library differ from the file on disk. Once loading finished, the tab installs the
    /// context of the returned result, and that context's journal drives both the modified marker and undo. If the
    /// merge is recorded on a journal the tab never sees, the restored library looks saved and closes without asking.
    /// [utest->req~jabgui.autosaveandbackup.accepted-backup-changes-undoable~1]
    @Test
    void loadedLibraryCanUndoAcceptedBackupChanges(@TempDir Path tempDir) throws IOException {
        Path backupDir = tempDir.resolve("backups");
        acceptAllChangesWhenReviewingBackup(backupDir);

        Path originalFile = tempDir.resolve("library.bib");
        Files.writeString(originalFile, "@Article{original, title = {Original}}");
        Path backupFile = BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(originalFile, BackupFileType.BACKUP, backupDir);
        Files.writeString(backupFile, "@Article{original, title = {Restored}}");
        StateManager stateManager = new JabRefGuiStateManager();
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.emptyObservableList());

        Optional<ParserResult> result = BackupUIManager.showRestoreBackupDialog(
                dialogService,
                tabContainer,
                originalFile,
                preferences,
                mock(BibEntryTypesManager.class),
                mock(FileUpdateMonitor.class),
                stateManager,
                mock(NativeDesktop.class));

        // The same call LibraryTab makes when it installs the loaded library
        BibDatabaseContext loaded = result.orElseThrow().getDatabaseContext();
        assertEquals(Optional.of(Localization.lang("Merged external changes")),
                stateManager.getUndoManager(loaded).undo().map(UndoStep::name));
    }

    @Test
    void membershipOnlyChangeShowsCountsAndHighlightsSourceWithoutAHeader(@TempDir Path tempDir) throws IOException {
        checkGroupSource(tempDir, "supported", true);
    }

    @ParameterizedTest
    @CsvSource({"including, true", "including, false", "generic, true", "orphan, true"})
    void groupSourceHighlightingDependsOnComparison(String scenario, boolean removal, @TempDir Path tempDir) throws IOException {
        checkGroupSource(tempDir, scenario, removal);
    }

    private void checkGroupSource(Path tempDir, String scenario, boolean removal) throws IOException {
        Path backupDir = tempDir.resolve("backups");
        acceptAllChangesWhenReviewingBackup(backupDir);
        when(preferences.getBibEntryPreferences().getKeywordSeparator()).thenReturn(',');
        Path file = tempDir.resolve("library.bib");
        Path backup = BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(file, BackupFileType.BACKUP, backupDir);
        String saved = """
                @Article{paperB,
                  title = {AI}, groups = {AI}
                }

                @Comment{jabref-meta: grouping:
                0 AllEntriesGroup:;
                %s
                }
                """.formatted(switch (scenario) {
            case "supported" ->
                    "1 StaticGroup:AI\\;0\\;1\\;0x8a8a8aff\\;\\;\\;;";
            case "orphan" ->
                    "1 StaticGroup:Other\\;0\\;1\\;0x8a8a8aff\\;\\;\\;;";
            default ->
                    """
                            1 StaticGroup:AI\\;2\\;1\\;0x8a8a8aff\\;\\;\\;;
                            2 AutomaticEntryTypeGroup:Types\\;0\\;1\\;0x8a8a8aff\\;\\;\\;;
                            """.strip();
        });
        String withoutGroup = saved.replace(", groups = {AI}", "");
        Files.writeString(file, removal ? saved : withoutGroup);
        Files.writeString(backup, removal ? withoutGroup : saved);
        LibraryTabContainer tabs = mock(LibraryTabContainer.class);
        when(tabs.getLibraryTabs()).thenReturn(FXCollections.emptyObservableList());

        BackupUIManager.showRestoreBackupDialog(dialogService, tabs, file, preferences, new BibEntryTypesManager(),
                mock(FileUpdateMonitor.class), new JabRefGuiStateManager(), mock(NativeDesktop.class));

        var capture = ArgumentCaptor.forClass(DatabaseChangesResolverDialog.class);
        verify(dialogService).showCustomDialogAndWait(capture.capture());
        var review = new AtomicReference<DatabaseChangesResolverDialog>();
        var leftSource = new AtomicReference<Node>();
        var rightSource = new AtomicReference<Node>();
        interact(() -> {
            var dialog = "generic".equals(scenario)
                         ? new DatabaseChangesResolverDialog(capture.getValue().getResolvedChanges(), new BibDatabaseContext(), "External changes")
                         : capture.getValue();
            review.set(dialog);
            assertEquals(1, dialog.getResolvedChanges().size());
            assertNull(dialog.getDialogPane().getHeader());
            var root = (AnchorPane) dialog.getDialogPane().getContent();
            var master = (MasterDetailPane) root.getChildren().getFirst();
            var details = (AnchorPane) ((BorderPane) master.getDetailNode()).getCenter();
            var comparison = (SplitPane) details.getChildren().getFirst();
            var left = (VBox) comparison.getItems().getFirst();
            var right = (VBox) comparison.getItems().getLast();
            if ("supported".equals(scenario)) {
                assertEquals("AI (1)", ((Label) ((ScrollPane) left.getChildren().getLast()).getContent()).getText());
                assertEquals("AI (0)", ((Label) ((ScrollPane) right.getChildren().getLast()).getContent()).getText());
            } else {
                assertEquals(2, left.getChildren().size());
                assertEquals(2, right.getChildren().size());
            }
            var leftTabs = (TabPane) left.getChildren().get(1);
            var rightTabs = (TabPane) right.getChildren().get(1);
            leftSource.set(leftTabs.getTabs().getLast().getContent());
            rightSource.set(rightTabs.getTabs().getLast().getContent());
            leftTabs.getSelectionModel().selectLast();
            dialog.show();
        });
        awaitEvents();
        interact(() -> {
            var dialog = review.get();
            try {
                dialog.getDialogPane().applyCss();
                dialog.getDialogPane().layout();
                boolean highlight = "supported".equals(scenario) || "including".equals(scenario);
                assertGroupSource(leftSource.get(), highlight, highlight && removal, false);
                assertGroupSource(rightSource.get(), highlight, false, highlight && !removal);
            } finally {
                dialog.close();
            }
        });
    }

    private static void assertGroupSource(Node source, boolean highlight, boolean removed, boolean added) {
        assertFalse(((BibTeXCodeArea) source).isEditable());
        assertEquals(highlight, source.getStyleClass().contains("diff-text-area"));
        var deletions = source.lookupAll(".text-highlight-1");
        var additions = source.lookupAll(".text-highlight-3");
        assertEquals(removed ? 1 : 0, deletions.size());
        assertEquals(added ? 1 : 0, additions.size());
        if (!removed && !added) {
            return;
        }

        var mark = (javafx.scene.shape.Path) (removed ? deletions : additions).iterator().next();
        var flow = (TextFlow) mark.getParent();
        String line = flow.getChildren().stream()
                          .filter(Text.class::isInstance)
                          .map(Text.class::cast)
                          .map(Text::getText)
                          .collect(Collectors.joining());
        assertEquals("groups", line.substring(0, line.indexOf('=')).strip());
        int start = line.indexOf("{AI}") + 1;
        assertTrue(start > 0);
        var expected = Arrays.stream(flow.getRangeShape(start, start + 2, true)).map(Object::toString).toList();
        assertFalse(expected.isEmpty());
        assertEquals(expected, mark.getElements().stream().map(Object::toString).toList());
    }

    private void acceptAllChangesWhenReviewingBackup(Path backupDir) {
        when(preferences.getFilePreferences().getBackupDirectory()).thenReturn(backupDir);
        when(dialogService.showCustomDialogAndWait(any(BackupResolverDialog.class)))
                .thenReturn(Optional.of(BackupResolverDialog.REVIEW_BACKUP));
        when(dialogService.showCustomDialogAndWait(any(DatabaseChangesResolverDialog.class)))
                .thenAnswer(invocation -> {
                    DatabaseChangesResolverDialog dialog = invocation.getArgument(0);
                    dialog.getResolvedChanges().forEach(DatabaseChange::accept);
                    return Optional.of(true);
                });
        // Sealed, so deep stubs cannot mock it
        PreviewPreferences previewPreferences = preferences.getPreviewPreferences();
        doReturn(TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle("id", "name", ""), mock(LayoutFormatterPreferences.class), mock(JournalAbbreviationRepository.class)))
                .when(previewPreferences).getSelectedPreviewLayout();
        Injector.setModelOrService(DialogService.class, dialogService);
        Injector.setModelOrService(GuiPreferences.class, preferences);
        Injector.setModelOrService(BibEntryTypesManager.class, new BibEntryTypesManager());
        Injector.setModelOrService(TaskExecutor.class, mock(TaskExecutor.class));
        Injector.setModelOrService(ClipBoardManager.class, mock(ClipBoardManager.class));
        Injector.setModelOrService(NativeDesktop.class, mock(NativeDesktop.class));
    }

    @Test
    void resolverDialogRaisesTabOfAffectedLibraryFirst(@TempDir Path tempDir) throws IOException {
        Path backupDir = tempDir.resolve("backups");
        when(preferences.getFilePreferences().getBackupDirectory()).thenReturn(backupDir);
        when(dialogService.showCustomDialogAndWait(any(BackupResolverDialog.class)))
                .thenReturn(Optional.of(BackupResolverDialog.IGNORE_BACKUP));

        Path originalFile = tempDir.resolve("library.bib");
        Files.writeString(originalFile, "@article{original}");
        Files.writeString(BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(originalFile, BackupFileType.BACKUP, backupDir), "@article{backup}");

        LibraryTab affectedTab = tabFor(originalFile);
        LibraryTab otherTab = tabFor(tempDir.resolve("other.bib"));
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList(otherTab, affectedTab));

        interact(() -> BackupUIManager.showRestoreBackupDialog(
                dialogService,
                tabContainer,
                originalFile,
                preferences,
                mock(BibEntryTypesManager.class),
                mock(FileUpdateMonitor.class),
                new JabRefGuiStateManager(),
                mock(NativeDesktop.class)));

        InOrder inOrder = inOrder(tabContainer, dialogService);
        inOrder.verify(tabContainer).showLibraryTab(affectedTab);
        inOrder.verify(dialogService).showCustomDialogAndWait(any(BackupResolverDialog.class));
    }

    @Test
    void closingNestedBackupDialogRaisesOuterLibrary(@TempDir Path tempDir) throws IOException {
        Path backupDir = tempDir.resolve("backups");
        when(preferences.getFilePreferences().getBackupDirectory()).thenReturn(backupDir);
        Path outerFile = tempDir.resolve("outer.bib");
        Path innerFile = tempDir.resolve("inner.bib");
        for (Path file : List.of(outerFile, innerFile)) {
            Files.writeString(file, "@article{original}");
            Files.writeString(BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(file, BackupFileType.BACKUP, backupDir), "@article{backup}");
        }
        LibraryTab outerTab = tabFor(outerFile);
        LibraryTab innerTab = tabFor(innerFile);
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList(outerTab, innerTab));
        AtomicInteger calls = new AtomicInteger();
        StateManager stateManager = new JabRefGuiStateManager();
        when(dialogService.showCustomDialogAndWait(any(BackupResolverDialog.class))).thenAnswer(_ -> {
            if (calls.getAndIncrement() == 0) {
                BackupUIManager.showRestoreBackupDialog(dialogService, tabContainer, innerFile, preferences,
                        mock(BibEntryTypesManager.class), mock(FileUpdateMonitor.class), stateManager, mock(NativeDesktop.class));
            }
            return Optional.of(BackupResolverDialog.IGNORE_BACKUP);
        });

        interact(() -> BackupUIManager.showRestoreBackupDialog(dialogService, tabContainer, outerFile, preferences,
                mock(BibEntryTypesManager.class), mock(FileUpdateMonitor.class), stateManager, mock(NativeDesktop.class)));

        InOrder order = inOrder(tabContainer, dialogService);
        order.verify(tabContainer).showLibraryTab(outerTab);
        order.verify(dialogService).showCustomDialogAndWait(any(BackupResolverDialog.class));
        order.verify(tabContainer).showLibraryTab(innerTab);
        order.verify(dialogService).showCustomDialogAndWait(any(BackupResolverDialog.class));
        order.verify(tabContainer).showLibraryTab(outerTab);
    }

    @Test
    void backupDialogKeepsItsLibrarySelectedWhenAnotherLibraryOpens(@TempDir Path tempDir) throws IOException {
        Path backupDir = tempDir.resolve("backups");
        when(preferences.getFilePreferences().getBackupDirectory()).thenReturn(backupDir);
        Path originalFile = tempDir.resolve("library.bib");
        Files.writeString(originalFile, "@article{original}");
        Files.writeString(BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(originalFile, BackupFileType.BACKUP, backupDir), "@article{backup}");

        LibraryTab affectedTab = tabFor(originalFile);
        LibraryTab otherTab = tabFor(tempDir.resolve("shared.bib"));
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList(affectedTab, otherTab));
        StateManager stateManager = new JabRefGuiStateManager();
        doAnswer(invocation -> {
            LibraryTab tab = invocation.getArgument(0);
            stateManager.activeTabProperty().set(Optional.of(tab));
            return null;
        }).when(tabContainer).showLibraryTab(any());
        AtomicReference<LibraryTab> selectionDuringDialog = new AtomicReference<>();
        when(dialogService.showCustomDialogAndWait(any(BackupResolverDialog.class))).thenAnswer(_ -> {
            tabContainer.showLibraryTab(otherTab);
            Object nestedLoop = new Object();
            Platform.runLater(() -> {
                selectionDuringDialog.set(stateManager.activeTabProperty().get().orElseThrow());
                Platform.exitNestedEventLoop(nestedLoop, null);
            });
            Platform.enterNestedEventLoop(nestedLoop);
            return Optional.of(BackupResolverDialog.IGNORE_BACKUP);
        });

        interact(() -> BackupUIManager.showRestoreBackupDialog(dialogService, tabContainer, originalFile, preferences,
                mock(BibEntryTypesManager.class), mock(FileUpdateMonitor.class), stateManager, mock(NativeDesktop.class)));

        assertEquals(affectedTab, selectionDuringDialog.get());
        interact(() -> tabContainer.showLibraryTab(otherTab));
        assertEquals(Optional.of(otherTab), stateManager.activeTabProperty().get());
    }

    private static LibraryTab tabFor(Path file) {
        BibDatabaseContext context = new BibDatabaseContext();
        context.setDatabasePath(file);
        LibraryTab tab = mock(LibraryTab.class);
        when(tab.getBibDatabaseContext()).thenReturn(context);
        return tab;
    }

    @Test
    void backupResolverDialogShowsLibraryAndBackupSizes(@TempDir Path tempDir) throws IOException {
        Path originalFile = tempDir.resolve("library.bib");
        Files.write(originalFile, new byte[1024]);
        Path backupFile = BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(originalFile, BackupFileType.BACKUP, tempDir.resolve("backups"));
        Files.write(backupFile, new byte[2048]);

        AtomicReference<@Nullable String> dialogContent = new AtomicReference<>();
        interact(() -> {
            BackupResolverDialog dialog = new BackupResolverDialog(originalFile, backupFile.getParent(), mock(NativeDesktop.class), dialogService);
            StackPane content = (StackPane) dialog.getDialogPane().getContent();
            HyperlinkLabel hyperlink = (HyperlinkLabel) content.getChildren().getFirst();
            dialogContent.set(hyperlink.getText());
        });

        assertEquals("""
                A backup file for 'library.bib' was found at [%s]
                Current library size: 1 KB
                Backup size: 2 KB
                This could indicate that JabRef did not shut down cleanly last time the file was used.

                Do you want to recover the library from the backup file?""".formatted(backupFile.getFileName()), dialogContent.get());
    }

    /// A conflict-aborted original produces an invalid, empty result. Reviewing the backup merges content into that
    /// same result, so it has to stop counting as invalid - otherwise the caller reports an open error and closes the
    /// tab right after the user recovered the library.
    // [utest->req~import.library.unreadable-reported~1]
    @Test
    void recoveredEntryMakesAnInvalidResultValid() {
        ParserResult parserResult = ParserResult.fromErrorMessage("aborted parse");
        parserResult.getDatabase().insertEntry(new BibEntry(StandardEntryType.Article).withCitationKey("recovered"));

        BackupUIManager.markRecoveredIfContentRestored(parserResult);

        assertFalse(parserResult.isInvalid());
    }

    /// Accepting a change is not on its own proof that anything came back: a backup differing only in its groups
    /// yields a metadata change whose acceptance restores nothing. Such a result must stay invalid, so that an
    /// unreadable original is still reported instead of opening as an empty library.
    // [utest->req~import.library.unreadable-reported~1]
    @Test
    void resultWithoutRestoredContentStaysInvalid() {
        ParserResult parserResult = ParserResult.fromErrorMessage("aborted parse");

        BackupUIManager.markRecoveredIfContentRestored(parserResult);

        assertTrue(parserResult.isInvalid());
    }

    // [utest->req~import.library.unreadable-reported~1]
    @Test
    void recoveredStringMakesAnInvalidResultValid() {
        ParserResult parserResult = ParserResult.fromErrorMessage("aborted parse");
        parserResult.getDatabase().addString(new BibtexString("name", "content"));

        BackupUIManager.markRecoveredIfContentRestored(parserResult);

        assertFalse(parserResult.isInvalid());
    }

    /// Accepting the backup file changes should prompt the user to save the file when closing JabRef.
    /// The [ParserResult#getChangedOnMigration] flag is what makes the opened library count as modified.
    @Test
    void acceptingBackupPromptsSavingWhenClosing(@TempDir Path tempDir) throws IOException {
        Path backupDir = tempDir.resolve("backups");
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.emptyObservableList());
        when(preferences.getFilePreferences().getBackupDirectory()).thenReturn(backupDir);
        when(dialogService.showCustomDialogAndWait(any(BackupResolverDialog.class)))
                .thenReturn(Optional.of(BackupResolverDialog.REVIEW_BACKUP));
        when(dialogService.showCustomDialogAndWait(any(DatabaseChangesResolverDialog.class)))
                .thenAnswer(invocation -> {
                    DatabaseChangesResolverDialog dialog = invocation.getArgument(0);
                    dialog.getResolvedChanges().forEach(DatabaseChange::accept);
                    return Optional.of(true);
                });

        PreviewPreferences previewPreferences = preferences.getPreviewPreferences();
        doReturn(TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle("id", "name", ""), mock(LayoutFormatterPreferences.class), mock(JournalAbbreviationRepository.class)))
                .when(previewPreferences).getSelectedPreviewLayout();
        Injector.setModelOrService(DialogService.class, dialogService);
        Injector.setModelOrService(GuiPreferences.class, preferences);
        Injector.setModelOrService(BibEntryTypesManager.class, new BibEntryTypesManager());
        Injector.setModelOrService(TaskExecutor.class, mock(TaskExecutor.class));
        Injector.setModelOrService(ClipBoardManager.class, mock(ClipBoardManager.class));
        Injector.setModelOrService(NativeDesktop.class, mock(NativeDesktop.class));

        Path originalFile = tempDir.resolve("library.bib");
        Files.writeString(originalFile, "@Article{original, title = {Original}}");
        Path backupFile = BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(originalFile, BackupFileType.BACKUP, backupDir);
        Files.writeString(backupFile, """
                @Article{original,
                  title = {Original},
                }
                @Article{added,
                  title = {Added},
                }

                """);

        Optional<ParserResult> result = BackupUIManager.showRestoreBackupDialog(
                dialogService,
                tabContainer,
                originalFile,
                preferences,
                mock(BibEntryTypesManager.class),
                mock(FileUpdateMonitor.class),
                new JabRefGuiStateManager(),
                mock(NativeDesktop.class));

        assertTrue(result.orElseThrow().getChangedOnMigration());
    }

    /// Rejecting backup file changes should have no effect on the state of the file, so no save
    /// prompt should appear when closing because the file should still match the existing one on the disk.
    @Test
    void rejectingBackupChangesDoesNotPromptSaveOnClosing(@TempDir Path tempDir) throws IOException {
        Path backupDir = tempDir.resolve("backups");
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.emptyObservableList());
        when(preferences.getFilePreferences().getBackupDirectory()).thenReturn(backupDir);
        when(dialogService.showCustomDialogAndWait(any(BackupResolverDialog.class)))
                .thenReturn(Optional.of(BackupResolverDialog.REVIEW_BACKUP));
        when(dialogService.showCustomDialogAndWait(any(DatabaseChangesResolverDialog.class)))
                .thenAnswer(invocation -> {
                    DatabaseChangesResolverDialog dialog = invocation.getArgument(0);
                    dialog.getResolvedChanges().forEach(change -> change.setAccepted(false));
                    return Optional.of(true);
                });

        PreviewPreferences previewPreferences = preferences.getPreviewPreferences();
        doReturn(TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle("id", "name", ""), mock(LayoutFormatterPreferences.class), mock(JournalAbbreviationRepository.class)))
                .when(previewPreferences).getSelectedPreviewLayout();
        Injector.setModelOrService(DialogService.class, dialogService);
        Injector.setModelOrService(GuiPreferences.class, preferences);
        Injector.setModelOrService(BibEntryTypesManager.class, new BibEntryTypesManager());
        Injector.setModelOrService(TaskExecutor.class, mock(TaskExecutor.class));
        Injector.setModelOrService(ClipBoardManager.class, mock(ClipBoardManager.class));
        Injector.setModelOrService(NativeDesktop.class, mock(NativeDesktop.class));

        Path originalFile = tempDir.resolve("library.bib");
        Files.writeString(originalFile, "@Article{original, title = {Original}}");
        Path backupFile = BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(originalFile, BackupFileType.BACKUP, backupDir);
        Files.writeString(backupFile, """
                @Article{original,
                  title = {Original},
                }
                @Article{added,
                  title = {Added},
                }

                """);

        Optional<ParserResult> result = BackupUIManager.showRestoreBackupDialog(
                dialogService,
                tabContainer,
                originalFile,
                preferences,
                mock(BibEntryTypesManager.class),
                mock(FileUpdateMonitor.class),
                new JabRefGuiStateManager(),
                mock(NativeDesktop.class));

        assertFalse(result.orElseThrow().getChangedOnMigration());
    }
}
