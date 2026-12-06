package org.jabref.gui.welcome;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;

import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.WorkspacePreferences;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.edit.OpenBrowserAction;
import org.jabref.gui.frame.FileHistoryMenu;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.importer.NewDatabaseAction;
import org.jabref.gui.importer.actions.ImportCommand;
import org.jabref.gui.importer.actions.OpenDatabaseAction;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.gui.util.URLs;
import org.jabref.gui.walkthrough.utils.WalkthroughUtils;
import org.jabref.gui.welcome.components.DonationProvider;
import org.jabref.gui.welcome.components.QuickSettings;
import org.jabref.gui.welcome.components.Walkthroughs;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.importer.Importer;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.fileformat.BibtexParser;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.BuildInfo;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.util.FileUpdateMonitor;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class WelcomeTab extends Tab {
    private static final Logger LOGGER = LoggerFactory.getLogger(WelcomeTab.class);

    private final VBox recentLibrariesBox;
    private final LibraryTabContainer tabContainer;
    private final GuiPreferences preferences;
    private final NativeDesktop nativeDesktop;
    private final AiService aiService;
    private final DialogService dialogService;
    private final StateManager stateManager;
    private final FileUpdateMonitor fileUpdateMonitor;
    private final BibEntryTypesManager entryTypesManager;
    private final ClipBoardManager clipBoardManager;
    private final TaskExecutor taskExecutor;
    private final GitHandlerRegistry gitHandlerRegistry;
    private final FileHistoryMenu fileHistoryMenu;
    private final BuildInfo buildInfo;
    private final Stage stage;
    private final WorkspacePreferences workspacePreferences;

    private final VBox main;
    private Walkthroughs walkthroughs;
    private QuickSettings quickSettings;
    private final DonationProvider donationProvider;

    public WelcomeTab(Stage stage,
                      LibraryTabContainer tabContainer,
                      GuiPreferences preferences,
                      AiService aiService,
                      DialogService dialogService,
                      StateManager stateManager,
                      FileUpdateMonitor fileUpdateMonitor,
                      BibEntryTypesManager entryTypesManager,
                      ClipBoardManager clipBoardManager,
                      TaskExecutor taskExecutor,
                      GitHandlerRegistry gitHandlerRegistry,
                      FileHistoryMenu fileHistoryMenu,
                      BuildInfo buildInfo,
                      WorkspacePreferences workspacePreferences,
                      NativeDesktop nativeDesktop) {
        super(Localization.lang("Welcome"));
        setClosable(true);
        Node tabIcon = IconTheme.JabRefIcons.WELCOME.getGraphicNode();
        tabIcon.getStyleClass().add("tab-icon");
        setGraphic(tabIcon);
        this.tabContainer = tabContainer;
        this.preferences = preferences;
        this.nativeDesktop = nativeDesktop;
        this.aiService = aiService;
        this.dialogService = dialogService;
        this.stateManager = stateManager;
        this.fileUpdateMonitor = fileUpdateMonitor;
        this.entryTypesManager = entryTypesManager;
        this.clipBoardManager = clipBoardManager;
        this.taskExecutor = taskExecutor;
        this.gitHandlerRegistry = gitHandlerRegistry;
        this.fileHistoryMenu = fileHistoryMenu;
        this.buildInfo = buildInfo;
        this.stage = stage;
        this.workspacePreferences = workspacePreferences;
        this.recentLibrariesBox = new VBox(8);
        recentLibrariesBox.getStyleClass().add("welcome-recent-libraries");

        main = new VBox(24, createTopTitles(), new VBox(), createCommunityBox());
        main.getStyleClass().addAll("welcome-main-container", "align-center");
        // Sized to its content, so the StackPane centers it: whitespace above and below on a tall window.
        main.setMaxHeight(Region.USE_PREF_SIZE);
        initializeColumns();

        StackPane rootPane = new StackPane(main);
        // Scrolls only when the window is lower than the content.
        ScrollPane rootScrollPane = new ScrollPane(rootPane);
        rootScrollPane.setFitToWidth(true);
        rootScrollPane.setFitToHeight(true);
        rootScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        rootScrollPane.getStyleClass().add("bg-transparent");
        setContent(rootScrollPane);

        donationProvider = new DonationProvider(preferences, dialogService, nativeDesktop);
        donationProvider.showIfNeeded();

        setOnClosed(_ -> donationProvider.cleanUp());
    }

    private VBox createTopTitles() {
        Label welcomeLabel = new Label(Localization.lang("Welcome to JabRef"));
        welcomeLabel.getStyleClass().addAll("h1", "text-accent");
        Label descriptionLabel = new Label(Localization.lang("Stay on top of your literature"));
        descriptionLabel.getStyleClass().add("h2");
        VBox topTitles = new VBox(12, welcomeLabel, descriptionLabel);
        topTitles.getStyleClass().add("align-top-left");
        return topTitles;
    }

    private void initializeColumns() {
        GridPane grid = new GridPane(24, 24);
        grid.getStyleClass().add("align-top-center");

        VBox startBox = createWelcomeStartBox();
        VBox recentBox = createWelcomeRecentBox();
        this.quickSettings = new QuickSettings(preferences, dialogService, taskExecutor);
        this.walkthroughs = new Walkthroughs(stage, tabContainer, stateManager, preferences);

        GridPane.setHgrow(startBox, Priority.ALWAYS);
        GridPane.setHgrow(recentBox, Priority.ALWAYS);
        GridPane.setHgrow(quickSettings, Priority.ALWAYS);
        GridPane.setHgrow(walkthroughs, Priority.ALWAYS);

        WalkthroughUtils.DebouncedRunnable updater = WalkthroughUtils.debounced(() ->
                updateColumnsLayout(grid, startBox, recentBox, grid.getWidth()));

        grid.localToSceneTransformProperty().addListener(_ -> updater.run());
        grid.layoutBoundsProperty().addListener(_ -> updater.run());
        contentProperty().addListener((_, _, newContent) -> {
            if (newContent == null) {
                return;
            }
            newContent.boundsInParentProperty().addListener(_ -> updater.run());
            newContent.parentProperty().addListener((_, _, newParent) -> {
                if (newParent == null) {
                    return;
                }
                newParent.boundsInParentProperty().addListener(_ -> updater.run());
            });
        });
        VBox.setVgrow(grid, Priority.ALWAYS);
        updater.run();
    }

    private static void configureColumn(@NonNull GridPane grid, double percentWidth, double minWidth) {
        ColumnConstraints col = new ColumnConstraints();
        col.setPercentWidth(percentWidth);
        if (minWidth > 0) {
            col.setMinWidth(minWidth);
        }
        grid.getColumnConstraints().add(col);
    }

    private void updateColumnsLayout(@NonNull GridPane grid,
                                     @NonNull VBox startBox,
                                     @NonNull VBox recentBox,
                                     double availableWidth) {
        boolean scrollNeeded = applyColumnsLayout(
                grid,
                startBox,
                recentBox,
                quickSettings,
                walkthroughs,
                workspacePreferences,
                availableWidth);

        if (!scrollNeeded) {
            if (!(main.getChildren().get(1) instanceof GridPane)) {
                main.getChildren().set(1, grid);
            }
            quickSettings.enableScroll();
            walkthroughs.enableScroll();
            return;
        }

        ScrollPane scrollPane = new ScrollPane(grid);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.getStyleClass().add("bg-transparent");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
        if (!(main.getChildren().get(1) instanceof ScrollPane)) {
            main.getChildren().set(1, scrollPane);
        }
        quickSettings.disableScroll();
        walkthroughs.disableScroll();
    }

    static boolean applyColumnsLayout(@NonNull GridPane grid,
                                      @NonNull Region startBox,
                                      @NonNull Region recentBox,
                                      @NonNull Region quickSettings,
                                      @NonNull Region walkthroughs,
                                      @NonNull WorkspacePreferences workspacePreferences,
                                      double availableWidth) {
        grid.getChildren().clear();
        grid.getColumnConstraints().clear();

        double fontSize = workspacePreferences.shouldOverrideDefaultFontSize()
                          ? workspacePreferences.getMainFontSize()
                          : WorkspacePreferences.getDefault().getMainFontSize();

        double startMinWidth = 24 * fontSize;
        double recentMinWidth = 26 * fontSize;
        double quickSettingsMinWidth = 33 * fontSize;
        double walkthroughsMinWidth = 24 * fontSize;

        double mediumThreshold = 72 * fontSize;
        double wideThreshold = 122 * fontSize;

        // Top padding separates Walkthroughs from Quick settings only when stacked vertically in a VBox.
        walkthroughs.getStyleClass().remove("padding-top-12");

        if (availableWidth >= wideThreshold) {
            grid.getStyleClass().remove("compact");
            startBox.setMinWidth(startMinWidth);
            recentBox.setMinWidth(recentMinWidth);
            quickSettings.setMinWidth(quickSettingsMinWidth);
            walkthroughs.setMinWidth(walkthroughsMinWidth);

            configureColumn(grid, 22, startMinWidth);
            configureColumn(grid, 25, recentMinWidth);
            configureColumn(grid, 31, quickSettingsMinWidth);
            configureColumn(grid, 22, walkthroughsMinWidth);

            grid.add(startBox, 0, 0);
            grid.add(recentBox, 1, 0);
            grid.add(quickSettings, 2, 0);
            grid.add(walkthroughs, 3, 0);
            return false;
        }

        if (availableWidth >= mediumThreshold) {
            grid.getStyleClass().remove("compact");
            startBox.setMinWidth(startMinWidth);
            recentBox.setMinWidth(recentMinWidth);
            quickSettings.setMinWidth(quickSettingsMinWidth);
            walkthroughs.setMinWidth(walkthroughsMinWidth);

            configureColumn(grid, 50, quickSettingsMinWidth);
            configureColumn(grid, 50, Math.max(recentMinWidth, walkthroughsMinWidth));

            grid.add(startBox, 0, 0);
            grid.add(recentBox, 1, 0);
            grid.add(quickSettings, 0, 1);
            grid.add(walkthroughs, 1, 1);
            return false;
        }

        if (!grid.getStyleClass().contains("compact")) {
            grid.getStyleClass().add("compact");
        }
        startBox.setMinWidth(Region.USE_COMPUTED_SIZE);
        recentBox.setMinWidth(Region.USE_COMPUTED_SIZE);
        quickSettings.setMinWidth(Region.USE_COMPUTED_SIZE);
        walkthroughs.setMinWidth(Region.USE_COMPUTED_SIZE);

        configureColumn(grid, 100, 0);
        grid.add(startBox, 0, 0);
        grid.add(recentBox, 0, 1);
        grid.add(quickSettings, 0, 2);
        grid.add(walkthroughs, 0, 3);
        return true;
    }

    private VBox createWelcomeStartBox() {
        Label header = new Label(Localization.lang("Start"));
        header.getStyleClass().addAll(StyleClasses.WELCOME_HEADER);

        Hyperlink newLibraryLink = createActionLink(Localization.lang("New empty library"),
                () -> new NewDatabaseAction(tabContainer, preferences).execute());

        Hyperlink openLibraryLink = createActionLink(Localization.lang("Open library..."),
                () -> new OpenDatabaseAction(tabContainer, preferences, aiService, dialogService,
                        stateManager, fileUpdateMonitor, entryTypesManager, clipBoardManager,
                        taskExecutor, gitHandlerRegistry, nativeDesktop).execute());

        Hyperlink openExampleLibraryLink = createActionLink(Localization.lang("New example library"),
                this::openExampleLibrary);
        Hyperlink importIntoNewLibraryLink = createActionLink(Localization.lang("Import into new library..."),
                this::importIntoNewLibrary
        );

        VBox container = new VBox(8);
        container.getStyleClass().addAll("align-top-left");
        container.getChildren().addAll(newLibraryLink, openExampleLibraryLink, openLibraryLink, importIntoNewLibraryLink);

        return createVBoxContainer(header, container);
    }

    private void importIntoNewLibrary() {
        new ImportCommand(tabContainer, ImportCommand.ImportMethod.AS_NEW, preferences, stateManager, fileUpdateMonitor, taskExecutor, dialogService).execute();
    }

    private VBox createWelcomeRecentBox() {
        Label header = new Label(Localization.lang("Recent"));
        header.getStyleClass().addAll(StyleClasses.WELCOME_HEADER);

        updateWelcomeRecentLibraries();
        fileHistoryMenu.getItems().addListener((ListChangeListener<MenuItem>) _ -> updateWelcomeRecentLibraries());

        return createVBoxContainer(header, recentLibrariesBox);
    }

    private Hyperlink createActionLink(String text, Runnable action) {
        Hyperlink link = new Hyperlink(text);
        link.getStyleClass().addAll("welcome-hyperlink", "h4");
        link.setOnAction(_ -> action.run());
        return link;
    }

    private void openExampleLibrary() {
        try (InputStream in = WelcomeTab.class.getClassLoader().getResourceAsStream("Chocolate.bib")) {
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

    private void updateWelcomeRecentLibraries() {
        if (fileHistoryMenu.getItems().isEmpty()) {
            displayNoRecentLibrariesMessage();
            return;
        }
        recentLibrariesBox.getChildren().clear();
        recentLibrariesBox.getStyleClass().addAll("align-top-left");
        fileHistoryMenu.disableProperty().unbind();
        fileHistoryMenu.setDisable(false);
        for (MenuItem item : fileHistoryMenu.getItems()) {
            Hyperlink recentLibraryLink = new Hyperlink(item.getText());
            // Shortened to whatever the column offers. Character-wise, not word-wise: a path has
            // hardly any word boundaries, so the word variant drops whole segments and leaves half
            // of the column empty.
            recentLibraryLink.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
            recentLibraryLink.setTooltip(new Tooltip(item.getText()));
            recentLibraryLink.getStyleClass().addAll("welcome-hyperlink", "h4");
            recentLibraryLink.setOnAction(item.getOnAction());
            recentLibrariesBox.getChildren().add(recentLibraryLink);
        }
    }

    private void displayNoRecentLibrariesMessage() {
        recentLibrariesBox.getChildren().clear();
        Label noRecentLibrariesLabel = new Label(Localization.lang("No recent libraries"));
        noRecentLibrariesLabel.getStyleClass().addAll("h4", "text-accent");
        recentLibrariesBox.getChildren().add(noRecentLibrariesLabel);
        fileHistoryMenu.disableProperty().unbind();
        fileHistoryMenu.setDisable(true);
    }

    private VBox createCommunityBox() {
        Label header = new Label(Localization.lang("Community"));
        header.getStyleClass().addAll(StyleClasses.WELCOME_HEADER);
        FlowPane iconLinksContainer = createIconLinksContainer();
        FlowPane textLinksContainer = createTextLinksContainer();
        VBox container = new VBox(12);
        container.getStyleClass().add("align-top-left");
        container.getChildren().addAll(iconLinksContainer, textLinksContainer);
        return createVBoxContainer(header, container);
    }

    private FlowPane createIconLinksContainer() {
        FlowPane container = new FlowPane();
        container.getStyleClass().addAll("gap-12", "align-center-left");

        Hyperlink onlineHelpLink = createFooterLink(Localization.lang("Online help"), StandardActions.HELP, IconTheme.JabRefIcons.HELP);
        Hyperlink privacyPolicyLink = createFooterLink(Localization.lang("Privacy policy"), StandardActions.OPEN_PRIVACY_POLICY, IconTheme.JabRefIcons.BOOK);
        Hyperlink forumLink = createFooterLink(Localization.lang("Community forum"), StandardActions.OPEN_FORUM, IconTheme.JabRefIcons.FORUM);
        Hyperlink mastodonLink = createFooterLink("Mastodon", StandardActions.OPEN_MASTODON, IconTheme.JabRefIcons.MASTODON);
        Hyperlink linkedInLink = createFooterLink("LinkedIn", StandardActions.OPEN_LINKEDIN, IconTheme.JabRefIcons.LINKEDIN);
        Hyperlink donationLink = createFooterLink(Localization.lang("Donation"), StandardActions.DONATE, IconTheme.JabRefIcons.DONATE);

        container.getChildren().addAll(onlineHelpLink, privacyPolicyLink, forumLink, mastodonLink, linkedInLink, donationLink);
        return container;
    }

    private FlowPane createTextLinksContainer() {
        FlowPane container = new FlowPane();
        container.getStyleClass().addAll("gap-12", "align-center-left");

        Hyperlink devVersionLink = createFooterLink(Localization.lang("Download development version"), StandardActions.OPEN_DEV_VERSION_LINK, null);

        Label versionLabel = new Label(Localization.lang("Current JabRef version: %0", buildInfo.version));
        versionLabel.getStyleClass().addAll("text-subtle");

        Hyperlink changelogLink = createFooterLink(Localization.lang("CHANGELOG"), StandardActions.OPEN_CHANGELOG, null);
        container.getChildren().addAll(devVersionLink, versionLabel, changelogLink);
        return container;
    }

    private Hyperlink createFooterLink(String text, StandardActions action, IconTheme.JabRefIcons icon) {
        Hyperlink link = new Hyperlink(text);
        link.getStyleClass().addAll("welcome-community-link", "text-accent");
        String url = switch (action) {
            case HELP ->
                    URLs.HELP_URL;
            case OPEN_FORUM ->
                    URLs.FORUM_URL;
            case OPEN_MASTODON ->
                    URLs.MASTODON_URL;
            case OPEN_LINKEDIN ->
                    URLs.LINKEDIN_URL;
            case DONATE ->
                    URLs.DONATE_URL;
            case OPEN_DEV_VERSION_LINK ->
                    URLs.DEV_VERSION_LINK_URL;
            case OPEN_CHANGELOG ->
                    URLs.CHANGELOG_URL;
            case OPEN_PRIVACY_POLICY ->
                    URLs.PRIVACY_POLICY_URL;
            default ->
                    null;
        };
        if (url != null) {
            link.setOnAction(_ -> new OpenBrowserAction(url, dialogService, nativeDesktop).execute());
        }
        if (icon != null) {
            link.setGraphic(icon.getGraphicNode());
        }
        return link;
    }

    private VBox createVBoxContainer(Node... nodes) {
        VBox box = new VBox(12);
        box.getStyleClass().add("align-top-left");
        box.getChildren().addAll(nodes);
        return box;
    }
}
