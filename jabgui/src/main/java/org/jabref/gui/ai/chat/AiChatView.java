package org.jabref.gui.ai.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javafx.application.Platform;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.ListProperty;
import javafx.collections.ListChangeListener;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;

import org.jabref.gui.DialogService;
import org.jabref.gui.ai.AiPrivacyNoticeView;
import org.jabref.gui.ai.statuspane.UniversalStatusPaneView;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.icon.JabRefIcon;
import org.jabref.gui.keyboard.KeyBinding;
import org.jabref.gui.keyboard.SearchShortcutTarget;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.ScrollUtils;
import org.jabref.gui.util.ViewModelListCellFactory;
import org.jabref.gui.util.component.HistoryTextArea;
import org.jabref.gui.util.component.ListScrollPane;
import org.jabref.gui.util.component.MarkdownTextFlow;
import org.jabref.gui.util.component.SimpleListView;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.chatting.ChatMessage;
import org.jabref.model.ai.identifiers.FullBibEntry;

import com.airhacks.afterburner.views.ViewLoader;
import jakarta.inject.Inject;
import org.jspecify.annotations.Nullable;

/// General AI chat component with [org.jabref.model.entry.BibEntry]. Can be used for chatting with one entry ([AiEntryChatView]) or with several entries (like [AiGroupChatView]).
///
/// To set up this component, set or bind the [#entriesProperty()] and [#chatHistoryProperty()] properties.
// [impl->feat~ai.chatting~1]
public class AiChatView extends StackPane implements SearchShortcutTarget {
    private static final AgentComboItem.ConfigureAgentsChoice CONFIGURE_AGENTS_CHOICE = new AgentComboItem.ConfigureAgentsChoice();

    @FXML private AiPrivacyNoticeView privacyNotice;
    @FXML private UniversalStatusPaneView noAgentConfiguredPane;
    @FXML private UniversalStatusPaneView noFilesErrorPane;
    @FXML private BorderPane mainContainer;

    @FXML private ListScrollPane<ChatMessage> chatHistoryScrollPane;

    @FXML private Pane transparentPane;
    @FXML private ProgressIndicator loadingIndicator;

    @FXML private AiChatFindBar findBar;

    @FXML private HBox followUpQuestionsArea;
    @FXML private SimpleListView<String> followUpQuestionsSimpleListView;

    @FXML private Button infoButton;
    // [impl->req~ai.chat.model-visibility~1]
    @FXML private ComboBox<AgentComboItem> agentComboBox;
    // [impl->feat~ai.chat.smart-prompt-field~1]
    @FXML private HistoryTextArea userMessageTextArea;
    @FXML private Button sendButton;
    @FXML private Button retryButton;
    @FXML private Button cancelButton;

    @Inject private GuiPreferences preferences;
    @Inject private AiService aiService;
    @Inject private DialogService dialogService;
    @Inject private TaskExecutor taskExecutor;

    private AiChatViewModel viewModel;
    private Optional<Node> focusBeforeFind = Optional.empty();
    private boolean updatingAgentCombo;

    private sealed interface AgentComboItem {
        record AgentChoice(AiAgent agent) implements AgentComboItem {
        }

        record ConfigureAgentsChoice() implements AgentComboItem {
        }
    }

    public AiChatView() {
        ViewLoader.view(this)
                  .root(this)
                  .load();
    }

    @FXML
    private void initialize() {
        viewModel = new AiChatViewModel(
                preferences.getAiPreferences(),
                preferences.getFilePreferences(),
                dialogService,
                aiService,
                taskExecutor
        );

        setupAgentComboBox();
        setupBindings();
        setupValues();
        setupFollowUpQuestions();
        setupFind();
    }

    /// Ctrl+F inside the chat searches the chat messages instead of the library, see [org.jabref.gui.frame.JabRefFrame].
    // [impl->req~ai.chat.find.open~1, req~ai.chat.find.close~1, req~ai.chat.find.navigation~1]
    private void setupFind() {
        findBar.setOnNavigate(_ -> updateFind(true));
        findBar.setOnClose(_ -> closeFind());

        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (canHandleSearch() && preferences.getKeyBindingRepository().matches(event, KeyBinding.SEARCH)) {
                if (!findBar.isVisible()) {
                    focusBeforeFind = Optional.ofNullable(getScene().getFocusOwner());
                }
                findBar.show();
                findBar.focusQuery();
                event.consume();
            } else if (findBar.isVisible()
                    && preferences.getKeyBindingRepository().matches(event, KeyBinding.CLOSE)) {
                closeFind();
                event.consume();
            }
        });
        mainContainer.visibleProperty().addListener((_, _, visible) -> {
            if (!visible) {
                findBar.hide();
                focusBeforeFind = Optional.empty();
            }
        });

        findBar.queryProperty().addListener((_, _, _) -> updateFind(true));
        findBar.visibleProperty().addListener((_, _, _) -> updateFind(false));
        chatHistoryScrollPane.getRenderedNodes().addListener((ListChangeListener<Node>) _ -> updateFind(false));
    }

    /// Highlights all occurrences of the find query in the rendered messages and scrolls to the current one.
    // [impl->req~ai.chat.find.matches~1]
    private void updateFind(boolean scrollToCurrent) {
        String query = findBar.getActiveQuery();
        int current = findBar.getCurrent();
        List<MarkdownTextFlow> flows = chatHistoryScrollPane.getRenderedNodes().stream()
                                                            .filter(AiChatMessageView.class::isInstance)
                                                            .map(node -> ((AiChatMessageView) node).getMarkdownTextFlow())
                                                            .toList();

        int total = 0;
        for (MarkdownTextFlow flow : flows) {
            total += flow.highlightOccurrences(query, current - total);
        }
        if (!findBar.setTotal(total)) {
            updateFind(scrollToCurrent);
            return;
        }

        if (scrollToCurrent) {
            flows.stream()
                 .flatMap(flow -> flow.getCurrentOccurrence().stream())
                 .findFirst()
                 .ifPresent(node -> ScrollUtils.scrollIntoScrollPane(chatHistoryScrollPane, node.localToScene(node.getBoundsInLocal())));
        }
    }

    // [impl->req~ai.chat.find.restore-focus~1]
    private void closeFind() {
        findBar.hide();
        focusBeforeFind.filter(node -> node.getScene() == getScene() && isVisibleAndEnabled(node))
                       .ifPresentOrElse(Node::requestFocus, () -> {
                           if (isVisibleAndEnabled(userMessageTextArea)) {
                               userMessageTextArea.requestFocus();
                           } else {
                               chatHistoryScrollPane.requestFocus();
                           }
                       });
        focusBeforeFind = Optional.empty();
    }

    /// A hidden ancestor makes requestFocus a no-op, so reject it before choosing the focus-restoration fallback.
    private static boolean isVisibleAndEnabled(Node node) {
        return node.isVisible() && !node.isDisabled()
                && Optional.ofNullable(node.getParent()).map(AiChatView::isVisibleAndEnabled).orElse(true);
    }

    @Override
    public boolean canHandleSearch() {
        return isVisibleAndEnabled(mainContainer);
    }

    private void setupBindings() {
        chatHistoryScrollPane.itemsProperty().bind(viewModel.chatHistoryProperty());
        chatHistoryScrollPane.setRenderer(this::renderChatMessage);
        chatHistoryScrollPane.setAutoScrollToBottom(true);

        // [impl->req~ai.ingestion.trigger-on-demand.privacy-policy~1]
        privacyNotice.managedProperty().bind(privacyNotice.visibleProperty());
        noAgentConfiguredPane.managedProperty().bind(noAgentConfiguredPane.visibleProperty());
        noFilesErrorPane.managedProperty().bind(noFilesErrorPane.visibleProperty());
        mainContainer.managedProperty().bind(mainContainer.visibleProperty());
        loadingIndicator.managedProperty().bind(loadingIndicator.visibleProperty());
        transparentPane.managedProperty().bind(transparentPane.visibleProperty());
        infoButton.managedProperty().bind(infoButton.visibleProperty());
        agentComboBox.managedProperty().bind(agentComboBox.visibleProperty());
        userMessageTextArea.managedProperty().bind(userMessageTextArea.visibleProperty());
        sendButton.managedProperty().bind(sendButton.visibleProperty());
        retryButton.managedProperty().bind(retryButton.visibleProperty());
        cancelButton.managedProperty().bind(cancelButton.visibleProperty());
        followUpQuestionsArea.managedProperty().bind(followUpQuestionsArea.visibleProperty());

        BooleanBinding isAiTurnedOff = viewModel.stateProperty().isEqualTo(AiChatViewModel.State.AI_TURNED_OFF);
        BooleanBinding isNoAgentConfigured = viewModel.stateProperty().isEqualTo(AiChatViewModel.State.NO_AGENT_CONFIGURED);
        BooleanBinding isNoFiles = viewModel.stateProperty().isEqualTo(AiChatViewModel.State.NO_FILES);
        BooleanBinding isWaiting = viewModel.stateProperty().isEqualTo(AiChatViewModel.State.WAITING_FOR_MESSAGE);
        BooleanBinding isError = viewModel.stateProperty().isEqualTo(AiChatViewModel.State.ERROR);
        BooleanBinding isIdle = viewModel.stateProperty().isEqualTo(AiChatViewModel.State.IDLE);

        privacyNotice.visibleProperty().bind(isAiTurnedOff);
        noAgentConfiguredPane.visibleProperty().bind(isNoAgentConfigured);
        noFilesErrorPane.visibleProperty().bind(isNoFiles);
        mainContainer.visibleProperty().bind(isAiTurnedOff.not()
                                                          .and(isNoFiles.not())
                                                          .and(isNoAgentConfigured.not()));

        loadingIndicator.visibleProperty().bind(isWaiting);
        transparentPane.visibleProperty().bind(isWaiting);
        agentComboBox.disableProperty().bind(isWaiting);
        userMessageTextArea.visibleProperty().bind(isIdle);
        sendButton.visibleProperty().bind(isIdle);
        retryButton.visibleProperty().bind(isError);
        cancelButton.visibleProperty().bind(isWaiting.or(isError));
    }

    private void setupAgentComboBox() {
        ViewModelListCellFactory<AgentComboItem> buttonCellFactory = new ViewModelListCellFactory<AgentComboItem>()
                .withText(AiChatView::formatAgentComboButtonText);
        agentComboBox.setButtonCell(buttonCellFactory.call(null));

        ViewModelListCellFactory<AgentComboItem> dropdownCellFactory = new ViewModelListCellFactory<AgentComboItem>()
                .withText(this::formatAgentComboDropdownText)
                .withIcon(AiChatView::getAgentComboDropdownIcon);
        agentComboBox.setCellFactory(dropdownCellFactory);

        rebuildAgentComboItems();
        syncSelectedAgentToCombo();

        aiService.getAgents().addListener((ListChangeListener<AiAgent>) _ -> {
            rebuildAgentComboItems();
            syncSelectedAgentToCombo();
        });

        viewModel.selectedAgentProperty().addListener((_, _, _) -> syncSelectedAgentToCombo());

        agentComboBox.valueProperty().addListener((_, _, newValue) -> {
            if (updatingAgentCombo || newValue == null) {
                return;
            }
            switch (newValue) {
                case AgentComboItem.AgentChoice choice ->
                        viewModel.selectedAgentProperty().set(choice.agent());
                case AgentComboItem.ConfigureAgentsChoice _ ->
                        Platform.runLater(() -> {
                            syncSelectedAgentToCombo();
                            viewModel.openAiPreferences();
                        });
            }
        });
    }

    private static String formatAgentComboButtonText(AgentComboItem item) {
        if (item instanceof AgentComboItem.AgentChoice choice) {
            return choice.agent().name();
        }
        return "";
    }

    private String formatAgentComboDropdownText(AgentComboItem item) {
        return switch (item) {
            case AgentComboItem.AgentChoice choice -> {
                AiAgent agent = choice.agent();
                String providerLabel = preferences.getAiPreferences()
                                                  .getProvider(agent.providerId())
                                                  .map(LlmProvider::label)
                                                  .orElse("");
                yield Localization.lang("%0 (%1 — %2)", agent.name(), providerLabel, agent.chatModel());
            }
            case AgentComboItem.ConfigureAgentsChoice _ ->
                    Localization.lang("Configure AI agents...");
        };
    }

    private static @Nullable JabRefIcon getAgentComboDropdownIcon(AgentComboItem item) {
        if (item instanceof AgentComboItem.ConfigureAgentsChoice) {
            return IconTheme.JabRefIcons.PREFERENCES;
        }
        return null;
    }

    private void rebuildAgentComboItems() {
        updatingAgentCombo = true;
        try {
            List<AgentComboItem> items = new ArrayList<>();
            for (AiAgent agent : aiService.getAgents()) {
                items.add(new AgentComboItem.AgentChoice(agent));
            }
            items.add(CONFIGURE_AGENTS_CHOICE);
            agentComboBox.getItems().setAll(items);
        } finally {
            updatingAgentCombo = false;
        }
    }

    private void syncSelectedAgentToCombo() {
        updatingAgentCombo = true;
        try {
            AiAgent selected = viewModel.selectedAgentProperty().get();
            if (selected == null) {
                agentComboBox.setValue(null);
                return;
            }
            agentComboBox.getItems().stream()
                         .filter(AgentComboItem.AgentChoice.class::isInstance)
                         .map(AgentComboItem.AgentChoice.class::cast)
                         .filter(choice -> choice.agent().id().equals(selected.id()))
                         .findFirst()
                         .ifPresentOrElse(agentComboBox::setValue, () -> agentComboBox.setValue(null));
        } finally {
            updatingAgentCombo = false;
        }
    }

    private void setupFollowUpQuestions() {
        followUpQuestionsArea.visibleProperty().bind(
                viewModel.followUpQuestionsProperty().emptyProperty().not()
                         .and(preferences.getAiPreferences().generateFollowUpQuestionsProperty())
                         .and(viewModel.stateProperty().isEqualTo(AiChatViewModel.State.IDLE))
        );

        followUpQuestionsSimpleListView.itemsProperty().bind(viewModel.followUpQuestionsProperty());
        followUpQuestionsSimpleListView.setRenderer(question -> {
            Button button = new Button(question);
            button.getStyleClass().addAll("exampleQuestionStyle", "padding-4-12");
            button.setOnAction(_ -> viewModel.sendFollowUpMessage(question));
            return button;
        });
    }

    private void setupValues() {
        userMessageTextArea.getHistory().addAll(
                viewModel
                        .chatHistoryProperty()
                        .stream()
                        .map(ChatMessage::content)
                        .filter(StringUtil::isNotBlank)
                        .toList()
        );
    }

    private Node renderChatMessage(ChatMessage chatMessage) {
        AiChatMessageView aiChatMessageView = new AiChatMessageView();

        aiChatMessageView.setChatMessage(chatMessage);
        aiChatMessageView.setOnDelete(_ -> viewModel.delete(chatMessage.id()));
        aiChatMessageView.setOnRegenerate(_ -> viewModel.regenerate(chatMessage.id()));

        return aiChatMessageView;
    }

    @FXML
    private void openAiPreferences() {
        viewModel.openAiPreferences();
    }

    @FXML
    private void showInfo() {
        viewModel.showInfo();
    }

    @FXML
    private void send() {
        viewModel.sendMessage(userMessageTextArea.getText());
        userMessageTextArea.clear();
    }

    // [impl->feat~ai.chat.retry-error~1]
    @FXML
    private void retry() {
        viewModel.regenerate();
    }

    // [impl->feat~ai.chat.cancel-generation~1]
    // [impl->feat~ai.chat.cancel-error-state~1]
    @FXML
    private void cancel() {
        viewModel.cancel();
    }

    public ListProperty<ChatMessage> chatHistoryProperty() {
        return viewModel.chatHistoryProperty();
    }

    public ListProperty<FullBibEntry> entriesProperty() {
        return viewModel.entriesProperty();
    }
}
