package org.jabref.gui.welcome.components;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;

import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.importer.NewDatabaseAction;
import org.jabref.gui.importer.actions.ImportCommand;
import org.jabref.gui.importer.actions.OpenDatabaseAction;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.importer.Importer;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.fileformat.BibtexParser;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.util.FileUpdateMonitor;

import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@NullMarked
public class StartSection extends VBox {
    private static final Logger LOGGER = LoggerFactory.getLogger(StartSection.class);

    private final LibraryTabContainer tabContainer;
    private final GuiPreferences preferences;
    private final AiService aiService;
    private final DialogService dialogService;
    private final StateManager stateManager;
    private final FileUpdateMonitor fileUpdateMonitor;
    private final BibEntryTypesManager entryTypesManager;
    private final ClipBoardManager clipBoardManager;
    private final TaskExecutor taskExecutor;
    private final GitHandlerRegistry gitHandlerRegistry;
    private final NativeDesktop nativeDesktop;

    public StartSection(LibraryTabContainer tabContainer,
                        GuiPreferences preferences,
                        AiService aiService,
                        DialogService dialogService,
                        StateManager stateManager,
                        FileUpdateMonitor fileUpdateMonitor,
                        BibEntryTypesManager entryTypesManager,
                        ClipBoardManager clipBoardManager,
                        TaskExecutor taskExecutor,
                        GitHandlerRegistry gitHandlerRegistry,
                        NativeDesktop nativeDesktop) {
        this.tabContainer = tabContainer;
        this.preferences = preferences;
        this.aiService = aiService;
        this.dialogService = dialogService;
        this.stateManager = stateManager;
        this.fileUpdateMonitor = fileUpdateMonitor;
        this.entryTypesManager = entryTypesManager;
        this.clipBoardManager = clipBoardManager;
        this.taskExecutor = taskExecutor;
        this.gitHandlerRegistry = gitHandlerRegistry;
        this.nativeDesktop = nativeDesktop;

        getStyleClass().addAll("align-top-left", "spacing-12");

        Label header = new Label(Localization.lang("Start"));
        header.getStyleClass().addAll(StyleClasses.WELCOME_HEADER);
        getChildren().addAll(header, createContent());
    }

    private VBox createContent() {
        Hyperlink newLibraryLink = createActionLink(Localization.lang("New empty library"),
                () -> new NewDatabaseAction(tabContainer, preferences).execute());

        Hyperlink openLibraryLink = createActionLink(Localization.lang("Open library..."),
                () -> new OpenDatabaseAction(tabContainer, preferences, aiService, dialogService,
                        stateManager, fileUpdateMonitor, entryTypesManager, clipBoardManager,
                        taskExecutor, gitHandlerRegistry, nativeDesktop).execute());

        Hyperlink openExampleLibraryLink = createActionLink(Localization.lang("New example library"),
                this::openExampleLibrary);
        Hyperlink importIntoNewLibraryLink = createActionLink(Localization.lang("Import into new library..."),
                this::importIntoNewLibrary);

        VBox content = new VBox(newLibraryLink, openExampleLibraryLink, openLibraryLink, importIntoNewLibraryLink);
        content.getStyleClass().addAll("align-top-left", "spacing-8");
        return content;
    }

    private Hyperlink createActionLink(String text, Runnable action) {
        Hyperlink link = new Hyperlink(text);
        link.getStyleClass().addAll("welcome-hyperlink", "h4");
        link.setOnAction(_ -> action.run());
        return link;
    }

    private void importIntoNewLibrary() {
        new ImportCommand(tabContainer, ImportCommand.ImportMethod.AS_NEW, preferences, stateManager, fileUpdateMonitor, taskExecutor, dialogService).execute();
    }

    private void openExampleLibrary() {
        try (InputStream in = StartSection.class.getClassLoader().getResourceAsStream("Chocolate.bib")) {
            if (in == null) {
                LOGGER.warn("Example library file not found.");
                return;
            }
            Reader reader = Importer.getReader(in);
            BibtexParser bibtexParser = new BibtexParser(preferences.getImportFormatPreferences(), fileUpdateMonitor);
            ParserResult result = bibtexParser.parse(reader);
            BibDatabaseContext databaseContext = result.getDatabaseContext();
            LibraryTab libraryTab = LibraryTab.createLibraryTab(databaseContext, tabContainer, dialogService, aiService,
                    preferences, stateManager, fileUpdateMonitor, entryTypesManager, clipBoardManager, taskExecutor,
                    gitHandlerRegistry);
            tabContainer.addTab(libraryTab, true);
        } catch (IOException e) {
            LOGGER.error("Failed to load example library", e);
        }
    }
}
