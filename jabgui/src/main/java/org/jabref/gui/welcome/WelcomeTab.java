package org.jabref.gui.welcome;

import java.util.List;

import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.edit.OpenBrowserAction;
import org.jabref.gui.frame.FileHistoryMenu;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.gui.util.URLs;
import org.jabref.gui.util.component.ResponsiveColumnsPane;
import org.jabref.gui.welcome.components.DonationProvider;
import org.jabref.gui.welcome.components.QuickSettings;
import org.jabref.gui.welcome.components.RecentSection;
import org.jabref.gui.welcome.components.StartSection;
import org.jabref.gui.welcome.components.Walkthroughs;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.BuildInfo;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.util.FileUpdateMonitor;

public class WelcomeTab extends Tab {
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

        VBox main = new VBox(createTopTitles(), createBlockSpacer(), createSections(), createBlockSpacer(), createCommunityBox());
        main.getStyleClass().addAll("welcome-main-container", "align-center");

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

    /// Grows on tall windows up to a cap from CSS; height beyond that is split above and below the content.
    private static Region createBlockSpacer() {
        Region spacer = new Region();
        spacer.getStyleClass().add("welcome-block-spacer");
        VBox.setVgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    private VBox createTopTitles() {
        Label welcomeLabel = new Label(Localization.lang("Welcome to JabRef"));
        welcomeLabel.getStyleClass().addAll("h1", "text-accent");
        Label descriptionLabel = new Label(Localization.lang("Stay on top of your literature"));
        descriptionLabel.getStyleClass().addAll("h2", "text-muted");
        VBox topTitles = new VBox(welcomeLabel, descriptionLabel);
        topTitles.getStyleClass().addAll("align-top-left", "spacing-12");
        return topTitles;
    }

    private ResponsiveColumnsPane createSections() {
        List<VBox> sections = List.of(
                new StartSection(tabContainer, preferences, aiService, dialogService, stateManager, fileUpdateMonitor,
                        entryTypesManager, clipBoardManager, taskExecutor, gitHandlerRegistry, nativeDesktop),
                new RecentSection(fileHistoryMenu),
                new QuickSettings(preferences, dialogService, taskExecutor),
                new Walkthroughs(stage, tabContainer, stateManager, preferences));
        sections.forEach(section -> section.getStyleClass().add("welcome-section"));

        ResponsiveColumnsPane columns = new ResponsiveColumnsPane(sections.toArray(VBox[]::new));
        columns.getStyleClass().add("welcome-sections");
        VBox.setVgrow(columns, Priority.ALWAYS);
        return columns;
    }

    private VBox createCommunityBox() {
        Label header = new Label(Localization.lang("Community"));
        header.getStyleClass().addAll(StyleClasses.WELCOME_HEADER);
        FlowPane iconLinksContainer = createIconLinksContainer();
        FlowPane textLinksContainer = createTextLinksContainer();
        VBox container = new VBox();
        container.getStyleClass().addAll("align-top-left", "spacing-12");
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
        VBox box = new VBox();
        box.getStyleClass().addAll("align-top-left", "spacing-12");
        box.getChildren().addAll(nodes);
        return box;
    }
}
