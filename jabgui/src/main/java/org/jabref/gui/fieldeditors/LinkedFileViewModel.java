package org.jabref.gui.fieldeditors;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiPredicate;

import javafx.beans.Observable;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.ObjectBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.StringProperty;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;

import org.jabref.gui.AbstractViewModel;
import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.externalfiles.PdfMergeDialog;
import org.jabref.gui.externalfiletype.ExternalFileType;
import org.jabref.gui.externalfiletype.ExternalFileTypes;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.icon.JabRefIcon;
import org.jabref.gui.linkedfile.DeleteFileAction;
import org.jabref.gui.linkedfile.DownloadLinkedFileAction;
import org.jabref.gui.linkedfile.LinkedFileEditDialog;
import org.jabref.gui.mergeentries.multiwaymerge.MultiMergeEntriesView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.ControlHelper;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.externalfiles.LinkedFileHandler;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.FileNameUniqueness;
import org.jabref.logic.util.io.FileUtil;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.undo.UndoableInsertEntries;
import org.jabref.model.undo.UndoableRemoveEntries;
import org.jabref.model.util.OptionalUtil;

import de.saxsys.mvvmfx.utils.validation.FunctionBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ValidationMessage;
import de.saxsys.mvvmfx.utils.validation.ValidationStatus;
import de.saxsys.mvvmfx.utils.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LinkedFileViewModel extends AbstractViewModel {

    private static final Logger LOGGER = LoggerFactory.getLogger(LinkedFileViewModel.class);

    private final LinkedFile linkedFile;
    private final BibDatabaseContext databaseContext;
    private final DoubleProperty downloadProgress = new SimpleDoubleProperty(-1);
    private final BooleanProperty downloadOngoing = new SimpleBooleanProperty(false);
    private final BooleanProperty isAutomaticallyFound = new SimpleBooleanProperty(false);
    private final BooleanProperty isOfflinePdf = new SimpleBooleanProperty(false);
    private final DialogService dialogService;
    private final BibEntry entry;
    private final TaskExecutor taskExecutor;
    private final GuiPreferences preferences;
    private final NativeDesktop nativeDesktop;
    private final LinkedFileHandler linkedFileHandler;

    private ObjectBinding<Node> linkedFileIconBinding;

    private final Validator fileExistsValidator;

    public LinkedFileViewModel(LinkedFile linkedFile,
                               BibEntry entry,
                               BibDatabaseContext databaseContext,
                               TaskExecutor taskExecutor,
                               DialogService dialogService,
                               GuiPreferences preferences,
                               NativeDesktop nativeDesktop) {
        this.linkedFile = linkedFile;
        this.preferences = preferences;
        this.nativeDesktop = nativeDesktop;
        this.linkedFileHandler = new LinkedFileHandler(linkedFile, entry, databaseContext, preferences.getFilePreferences());
        this.databaseContext = databaseContext;
        this.entry = entry;
        this.dialogService = dialogService;
        this.taskExecutor = taskExecutor;

        fileExistsValidator = new FunctionBasedValidator<>(
                linkedFile.linkProperty(),
                link -> {
                    if (linkedFile.isOnlineLink()) {
                        return true;
                    } else {
                        Optional<Path> path = FileUtil.find(databaseContext, link, preferences.getFilePreferences());
                        return path.isPresent() && Files.exists(path.get());
                    }
                },
                ValidationMessage.warning(Localization.lang("Could not find file '%0'.", linkedFile.getLink())));

        downloadOngoing.bind(downloadProgress.greaterThanOrEqualTo(0).and(downloadProgress.lessThan(1)));
        isOfflinePdf.setValue(!linkedFile.isOnlineLink() && "pdf".equalsIgnoreCase(linkedFile.getFileType()));
    }

    public static LinkedFileViewModel fromLinkedFile(
            LinkedFile linkedFile,
            BibEntry entry,
            BibDatabaseContext databaseContext,
            TaskExecutor taskExecutor,
            DialogService dialogService,
            GuiPreferences preferences,
            NativeDesktop nativeDesktop) {
        return new LinkedFileViewModel(
                linkedFile,
                entry,
                databaseContext,
                taskExecutor,
                dialogService,
                preferences,
                nativeDesktop);
    }

    public BooleanProperty isOfflinePdfProperty() {
        return isOfflinePdf;
    }

    public boolean isAutomaticallyFound() {
        return isAutomaticallyFound.get();
    }

    public BooleanProperty isAutomaticallyFoundProperty() {
        return isAutomaticallyFound;
    }

    public BooleanProperty downloadOngoingProperty() {
        return downloadOngoing;
    }

    public DoubleProperty downloadProgressProperty() {
        return downloadProgress;
    }

    public StringProperty linkProperty() {
        return linkedFile.linkProperty();
    }

    public StringProperty descriptionProperty() {
        return linkedFile.descriptionProperty();
    }

    public String getDescription() {
        return linkedFile.getDescription();
    }

    public String getDescriptionAndLink() {
        if (StringUtil.isBlank(linkedFile.getDescription())) {
            return linkedFile.getLink();
        } else {
            return linkedFile.getDescription() + " (" + linkedFile.getLink() + ")";
        }
    }

    public String getTruncatedDescriptionAndLink() {
        if (StringUtil.isBlank(linkedFile.getDescription())) {
            return ControlHelper.truncateString(linkedFile.getLink(), -1, "...",
                    ControlHelper.EllipsisPosition.CENTER);
        } else {
            return ControlHelper.truncateString(linkedFile.getDescription(), -1, "...",
                    ControlHelper.EllipsisPosition.CENTER) + " (" +
                    ControlHelper.truncateString(linkedFile.getLink(), -1, "...",
                            ControlHelper.EllipsisPosition.CENTER) + ")";
        }
    }

    public Optional<Path> findIn(List<Path> directories) {
        return linkedFile.findIn(directories);
    }

    public JabRefIcon getTypeIcon() {
        return ExternalFileTypes.getExternalFileTypeByLinkedFile(linkedFile, false, preferences.getExternalApplicationsPreferences())
                                .map(ExternalFileType::getIcon)
                                .orElse(IconTheme.JabRefIcons.FILE);
    }

    public ObjectBinding<Node> typeIconProperty() {
        if (linkedFileIconBinding == null) {
            linkedFileIconBinding = Bindings.createObjectBinding(() -> this.getTypeIcon().getGraphicNode(), linkedFile.fileTypeProperty());
        }

        return linkedFileIconBinding;
    }

    public void markAsAutomaticallyFound() {
        isAutomaticallyFound.setValue(true);
    }

    public void acceptAsLinked() {
        isAutomaticallyFound.setValue(false);
    }

    public Observable[] getObservables() {
        List<Observable> observables = new ArrayList<>(Arrays.asList(linkedFile.getObservables()));
        observables.add(isAutomaticallyFound);
        return observables.toArray(new Observable[0]);
    }

    public void open() {
        try {
            Optional<ExternalFileType> type = ExternalFileTypes.getExternalFileTypeByLinkedFile(linkedFile, true, preferences.getExternalApplicationsPreferences());
            boolean successful = nativeDesktop.openExternalFileAnyFormat(databaseContext, linkedFile.getLink(), type);
            if (!successful) {
                dialogService.showErrorDialogAndWait(Localization.lang("File not found"), Localization.lang("Could not find file '%0'.", linkedFile.getLink()));
            }
        } catch (IOException e) {
            dialogService.showErrorDialogAndWait(Localization.lang("Error opening file '%0'", linkedFile.getLink()), e);
        }
    }

    public void openFolder() {
        try {
            if (!linkedFile.isOnlineLink()) {
                Optional<Path> resolvedPath = FileUtil.find(
                        databaseContext,
                        linkedFile.getLink(),
                        preferences.getFilePreferences());
                if (resolvedPath.isPresent()) {
                    nativeDesktop.openFolderAndSelectFile(resolvedPath.get(), dialogService);
                } else {
                    dialogService.showErrorDialogAndWait(Localization.lang("File not found"));
                }
            } else {
                dialogService.showErrorDialogAndWait(Localization.lang("Cannot open folder as the file is an online link."));
            }
        } catch (IOException ex) {
            LOGGER.debug("Cannot open folder", ex);
        }
    }

    public void renameToSuggestion() {
        renameFileToName(linkedFileHandler.getSuggestedFileName());
    }

    public void askForNameAndRename() {
        String oldFile = this.linkedFile.getLink();
        Path oldFilePath = Path.of(oldFile);
        // The rename happens on disk; only the link is journalled. Undoing afterwards restores the
        // old link, which then points at a name no file has any more.
        Optional<String> askedFileName = dialogService.showInputDialogWithDefaultAndWait(
                Localization.lang("Rename file"),
                Localization.lang("New Filename")
                        + "\n" + Localization.lang("Undo restores the link, not the file name."),
                oldFilePath.getFileName().toString());
        askedFileName.ifPresent(this::renameFileToName);
    }

    public void renameFileToName(String targetFileName) {
        if (linkedFile.isOnlineLink()) {
            // Cannot rename remote links
            return;
        }

        Optional<Path> file = linkedFile.findIn(databaseContext, preferences.getFilePreferences());
        if (file.isPresent()) {
            performRenameWithConflictCheck(targetFileName);
        } else {
            dialogService.showErrorDialogAndWait(Localization.lang("File not found"), Localization.lang("Could not find file '%0'.", linkedFile.getLink()));
        }
    }

    private void performRenameWithConflictCheck(String targetFileName) {
        // Check if a file with the same name already exists
        Optional<Path> existingFile = linkedFileHandler.findExistingFile(linkedFile, entry, targetFileName);
        boolean overwriteFile = false;

        if (existingFile.isPresent()) {
            // Get existing file path and its directory
            Path existingFilePath = existingFile.get();
            Path targetDirectory = existingFilePath.getParent();

            // Suggest a non-conflicting file name
            String suggestedFileName = FileNameUniqueness.getNonOverWritingFileName(targetDirectory, targetFileName);

            // Define available dialog options
            ButtonType replace = new ButtonType(Localization.lang("Replace"), ButtonBar.ButtonData.OTHER);
            ButtonType keepBoth = new ButtonType(Localization.lang("Keep both"), ButtonBar.ButtonData.OTHER);
            ButtonType provideAlternative = new ButtonType(Localization.lang("Provide alternative file name"), ButtonBar.ButtonData.OTHER);
            ButtonType cancel = new ButtonType(Localization.lang("Cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);

            // Define tooltips for dialog buttons
            Map<ButtonType, String> tooltips = new HashMap<>();
            tooltips.put(keepBoth, Localization.lang("New filename: %0", suggestedFileName));

            // Use JabRefDialogService to show a custom dialog with tooltips
            Optional<ButtonType> result = dialogService.showCustomButtonDialogWithTooltipsAndWait(
                    Alert.AlertType.CONFIRMATION,
                    Localization.lang("File already exists"),
                    Localization.lang("File name: \n'%0'", targetFileName),
                    tooltips,
                    replace, keepBoth, provideAlternative, cancel
            );

            // Show dialog and handle user response
            if (result.isEmpty() || result.get() == cancel) {
                return; // User canceled
            } else if (result.get() == replace) {
                overwriteFile = true;
            } else if (result.get() == keepBoth) {
                targetFileName = suggestedFileName;
            } else if (result.get() == provideAlternative) {
                askForNameAndRename();
                return;
            }
        }

        try {
            // Attempt the rename operation
            linkedFileHandler.renameToName(targetFileName, overwriteFile);
        } catch (IOException _) {
            // Display an error dialog if file is locked or inaccessible
            dialogService.showErrorDialogAndWait(
                    Localization.lang("Rename failed"),
                    Localization.lang("Could not rename the file. The filename may be too long for your operating system, or the file is in use by another process."));
        }
    }

    public void moveToDirectory(Path destinationDirectory) {
        moveToDirectoryIfPossible(destinationDirectory, false);
    }

    private boolean moveToDirectoryIfPossible(Path destinationDirectory, boolean allowAlreadyInDirectory) {
        if (linkedFile.isOnlineLink()) {
            return false;
        }

        Optional<Path> currentFile = linkedFile.findIn(databaseContext, preferences.getFilePreferences());
        if (currentFile.isEmpty()) {
            dialogService.showErrorDialogAndWait(
                    Localization.lang("File not found"),
                    Localization.lang("Could not find file '%0'.", linkedFile.getLink())
            );
            return false;
        }

        Path destDirectoryWithPattern = getFullDestinationDirectory(destinationDirectory);

        try {
            if (allowAlreadyInDirectory && isInCurrentDirectory(destinationDirectory)) {
                FileUtil.ensurePathWithinDirectory(destinationDirectory, destDirectoryWithPattern.resolve(currentFile.orElseThrow().getFileName()));
                return true;
            }
            return linkedFileHandler.moveToExactDirectory(destinationDirectory, destDirectoryWithPattern);
        } catch (IOException exception) {
            LOGGER.debug("Could not move linked file to {}", destDirectoryWithPattern, exception);
            dialogService.showErrorDialogAndWait(
                    Localization.lang("Could not move file '%0'.", currentFile.orElseThrow()),
                    exception);
            return false;
        }
    }

    public void moveToDirectoryAndRename(Path destinationDirectory) {
        if (moveToDirectoryIfPossible(destinationDirectory, true)) {
            renameToSuggestion();
        }
    }

    /// Checks if the current linked file is already located in the target directory (considering also the directory pattern if exists).
    public boolean isInCurrentDirectory(Path destinationDirectory) {
        Optional<Path> currentDirectory = getCurrentFileDirectory();
        if (currentDirectory.isEmpty()) {
            return false;
        }

        Path destDirectoryWithPattern = getFullDestinationDirectory(destinationDirectory);
        try {
            return Files.isSameFile(currentDirectory.get(), destDirectoryWithPattern);
        } catch (IOException e) {
            LOGGER.debug("Could not compare directories {} and {}.", currentDirectory.get(), destDirectoryWithPattern, e);
            return false;
        }
    }

    private Optional<Path> getCurrentFileDirectory() {
        return linkedFile.findIn(databaseContext, preferences.getFilePreferences())
                         .map(Path::getParent);
    }

    /// Constructs the target directory by appending the directory pattern (if exists) to the given base directory.
    private Path getFullDestinationDirectory(Path targetBaseDirectory) {
        return targetBaseDirectory.resolve(getFileDirectoryPattern()).normalize();
    }

    private Path getFileDirectoryPattern() {
        String directoryPattern = preferences.getFilePreferences().getFileDirectoryPattern();
        if (directoryPattern.isEmpty()) {
            return Path.of("");
        }

        String targetDirectoryName = FileUtil.createDirNameFromPattern(
                databaseContext.getDatabase(),
                entry,
                directoryPattern);

        return Path.of(targetDirectoryName);
    }

    /// Gets the filename for the current linked file and compares it to the new suggested filename.
    ///
    /// @return true if the suggested filename is same as current filename.
    public boolean isGeneratedNameSameAsOriginal() {
        Path file = Path.of(this.linkedFile.getLink());
        String currentFileName = file.getFileName().toString();
        String suggestedFileName = this.linkedFileHandler.getSuggestedFileName();

        return currentFileName.equals(suggestedFileName);
    }

    /// Compares suggested directory of current linkedFile with existing filepath directory.
    ///
    /// @return true if suggested filepath is same as existing filepath.
    public boolean isGeneratedPathSameAsOriginal() {
        FilePreferences filePreferences = preferences.getFilePreferences();
        Optional<Path> baseDir = databaseContext.getFirstExistingFileDir(filePreferences);
        if (baseDir.isEmpty()) {
            // could not find default path
            return false;
        }

        // append File directory pattern if exits
        String targetDirectoryName = FileUtil.createDirNameFromPattern(
                databaseContext.getDatabase(),
                entry,
                filePreferences.getFileDirectoryPattern());

        Optional<Path> targetDir = baseDir.map(dir -> dir.resolve(targetDirectoryName));

        Optional<Path> currentDir = linkedFile.findIn(databaseContext, preferences.getFilePreferences()).map(Path::getParent);
        if (currentDir.isEmpty()) {
            // Could not find file
            return false;
        }

        BiPredicate<Path, Path> equality = (fileA, fileB) -> {
            try {
                return Files.isSameFile(fileA, fileB);
            } catch (IOException _) {
                return false;
            }
        };
        return OptionalUtil.equals(targetDir, currentDir, equality);
    }

    /// Asks the user for confirmation that he really wants to the delete the file from disk (or just remove the link)
    /// and then proceeds accordingly.
    ///
    /// @return true if the linked file has been removed afterward from the entry (i.e., because it was deleted
    /// successfully, does not exist in the first place, or the user choose to remove it)
    public boolean delete() {
        DeleteFileAction deleteFileAction = new DeleteFileAction(dialogService, preferences.getFilePreferences(), databaseContext, null, List.of(this), nativeDesktop);
        deleteFileAction.execute();
        return deleteFileAction.isSuccess();
    }

    public void edit() {
        Optional<LinkedFile> editedFile = dialogService.showCustomDialogAndWait(new LinkedFileEditDialog(this.linkedFile));
        editedFile.ifPresent(file -> {
            this.linkedFile.setLink(file.getLink());
            this.linkedFile.setDescription(file.getDescription());
            this.linkedFile.setFileType(file.getFileType());
            this.linkedFile.setSourceURL(file.getSourceUrl());
        });
    }

    /// @implNote Similar method [org.jabref.gui.linkedfile.RedownloadMissingFilesAction#redownloadMissing]
    public void redownload(UndoManager undoManager) {
        LOGGER.info("Redownloading file from {}", linkedFile.getSourceUrl());
        if (linkedFile.getSourceUrl().isEmpty() || !LinkedFile.isOnlineLink(linkedFile.getSourceUrl())) {
            throw new UnsupportedOperationException("In order to download the file, the source url has to be an online link");
        }

        DownloadLinkedFileAction downloadLinkedFileAction = getDownloadLinkedFileAction(undoManager);
        downloadProgress.bind(downloadLinkedFileAction.downloadProgress());
        downloadLinkedFileAction.execute();
    }

    private DownloadLinkedFileAction getDownloadLinkedFileAction(UndoManager undoManager) {
        String fileName = Path.of(linkedFile.getLink()).getFileName().toString();

        return new DownloadLinkedFileAction(
                databaseContext,
                entry,
                linkedFile,
                linkedFile.getSourceUrl(),
                dialogService,
                preferences.getExternalApplicationsPreferences(),
                preferences.getFilePreferences(),
                taskExecutor,
                fileName,
                true,
                undoManager);
    }

    public void download(boolean keepHtmlLink, UndoManager undoManager) {
        download(keepHtmlLink, Map.of(), undoManager);
    }

    public void download(boolean keepHtmlLink, Map<String, String> headers, UndoManager undoManager) {
        download(keepHtmlLink, headers, undoManager, linkedFile.getLink());
    }

    public void downloadReplacing(String linkToReplace, Map<String, String> headers, UndoManager undoManager) {
        download(false, headers, undoManager, linkToReplace);
    }

    private void download(boolean keepHtmlLink, Map<String, String> headers, UndoManager undoManager, String linkToReplace) {
        LOGGER.info("Downloading file from {}", linkedFile.getSourceUrl());
        if (!linkedFile.isOnlineLink()) {
            throw new UnsupportedOperationException("In order to download the file it has to be an online link");
        }

        DownloadLinkedFileAction downloadLinkedFileAction = new DownloadLinkedFileAction(
                databaseContext,
                entry,
                linkedFile,
                linkedFile.getLink(),
                dialogService,
                preferences.getExternalApplicationsPreferences(),
                preferences.getFilePreferences(),
                taskExecutor,
                "",
                keepHtmlLink,
                undoManager,
                linkToReplace);
        downloadLinkedFileAction.setDownloadHeaders(headers);
        downloadProgress.bind(downloadLinkedFileAction.downloadProgress());
        downloadLinkedFileAction.execute();
    }

    public LinkedFile getFile() {
        return linkedFile;
    }

    public List<BibEntry> getLinkedEntries() {
        List<BibEntry> entries = new ArrayList<>();
        for (BibEntry entry : databaseContext.getEntries()) {
            if (entry.hasFile(linkedFile)) {
                entries.add(entry);
            }
        }
        return entries;
    }

    public ValidationStatus fileExistsValidationStatus() {
        return fileExistsValidator.getValidationStatus();
    }

    public void parsePdfMetadataAndShowMergeDialog(UndoManager undoManager) {
        linkedFile.findIn(databaseContext, preferences.getFilePreferences()).ifPresent(filePath -> {
            MultiMergeEntriesView dialog = PdfMergeDialog.createMergeDialog(entry, filePath, preferences, taskExecutor);
            dialogService.showCustomDialogAndWait(dialog).ifPresent(newEntry -> {
                BibDatabase database = databaseContext.getDatabase();
                undoManager.addEdit(Localization.lang("Merge PDF metadata"), edit -> {
                    database.removeEntry(entry);
                    edit.addEdit(new UndoableRemoveEntries(database, List.of(entry)));
                    database.insertEntry(newEntry);
                    edit.addEdit(new UndoableInsertEntries(database, newEntry));
                });
            });
        });
    }
}
