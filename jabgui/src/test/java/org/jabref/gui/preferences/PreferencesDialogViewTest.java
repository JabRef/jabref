package org.jabref.gui.preferences;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.http.server.manager.HttpServerManager;
import org.jabref.languageserver.controller.LanguageServerController;
import org.jabref.logic.UiMessageHandler;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.citedrive.OAuthSessionRegistry;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Language;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.protectedterms.ProtectedTermsLoader;
import org.jabref.logic.remote.server.RemoteListenerServerManager;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntryTypesManager;

import com.airhacks.afterburner.injection.Injector;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;

@NullMarked
class PreferencesDialogViewTest extends JavaFxTest {
    private PreferencesDialogView dialog;
    private Label target;

    @Override
    public void start(Stage stage) {
        Localization.setLanguage(Language.ENGLISH);
        Injector.setModelOrService(DialogService.class, mock(DialogService.class));
        Injector.setModelOrService(GuiPreferences.class, mock(GuiPreferences.class));
        Injector.setModelOrService(KeyBindingRepository.class, new KeyBindingRepository());
        Injector.setModelOrService(TaskExecutor.class, mock(TaskExecutor.class));
        // The services the dialog hands to its tabs; the tabs are mocked here, so none is used.
        for (Class<?> service : List.of(NativeDesktop.class, AiService.class, BibEntryTypesManager.class,
                JournalAbbreviationRepository.class, ProtectedTermsLoader.class, StateManager.class,
                HttpServerManager.class, LanguageServerController.class, UiMessageHandler.class,
                OAuthSessionRegistry.class, RemoteListenerServerManager.class)) {
            bindMock(service);
        }

        PreferencesTab firstTab = tab("First", new Label("First setting"));
        target = new Label("A setting near the bottom");
        Region spacer = new Region();
        spacer.setMinHeight(1200);
        VBox secondContent = new VBox(spacer, target);
        PreferencesTab secondTab = tab("Second", target, secondContent);

        stage.setScene(new Scene(new StackPane(), 900, 600));
        stage.show();
        try (MockedConstruction<PreferencesDialogViewModel> ignored = mockConstruction(PreferencesDialogViewModel.class,
                (viewModel, _) -> {
                    when(viewModel.getPreferenceTabs()).thenReturn(FXCollections.observableArrayList(firstTab, secondTab));
                    when(viewModel.getGroupedTabs()).thenReturn(new LinkedHashMap<>(Map.of(PreferencesGroup.GENERAL, List.of(firstTab, secondTab))));
                    when(viewModel.getMemoryStickProperty()).thenReturn(new SimpleBooleanProperty());
                    when(viewModel.savingProperty()).thenReturn(new ReadOnlyBooleanWrapper().getReadOnlyProperty());
                    when(viewModel.checkingKeyringProperty()).thenReturn(new ReadOnlyBooleanWrapper().getReadOnlyProperty());
                })) {
            dialog = new PreferencesDialogView(firstTab.getClass().asSubclass(PreferencesTab.class));
        }
        dialog.initOwner(stage);
        dialog.show();
        dialog.getDialogPane().applyCss();
        dialog.getDialogPane().layout();
    }

    private static <S> void bindMock(Class<S> service) {
        Injector.setModelOrService(service, mock(service));
    }

    @AfterAll
    static void tearDown() {
        Injector.forgetAll();
    }

    // [utest->req~ux.preferences.search-scroll~1]
    @Test
    void searchScrollsToMatchOnAFirstVisitAndClearingSearchReturnsToTop() {
        interact(() -> {
            searchBox().setText("setting near the bottom");
            scrollPane().layout();

            Bounds targetBounds = target.localToScene(target.getBoundsInLocal());
            Node viewport = scrollPane().lookup(".viewport");
            Bounds viewportBounds = viewport.localToScene(viewport.getBoundsInLocal());
            assertTrue(targetBounds.getMinY() >= viewportBounds.getMinY());
            assertTrue(targetBounds.getMaxY() <= viewportBounds.getMaxY());
            assertTrue(scrollPane().getVvalue() > 0);

            searchBox().clear();
            assertEquals(0, scrollPane().getVvalue());
        });
    }

    // [utest->req~ux.preferences.search-scroll~1]
    @Test
    void narrowingSearchWithinTheShownTabScrollsToTheMatchAgain() {
        interact(() -> {
            searchBox().setText("near");
            scrollPane().setVvalue(0);

            searchBox().setText("near the bottom");

            assertTrue(scrollPane().getVvalue() > 0);
        });
    }

    @Test
    void narrowingSearchSelectsTheMatchingTabOnce() {
        interact(() -> {
            TreeView<PreferencesNavigationItem> tabs = tree();
            searchBox().setText("setting");
            List<String> selectedTabs = new ArrayList<>();
            tabs.getSelectionModel().selectedItemProperty().addListener((_, _, item) -> {
                if (item != null) {
                    selectedTabs.add(item.getValue().displayName());
                }
            });
            searchBox().setText("setting near the bottom");

            assertEquals(List.of("Second"), selectedTabs);
        });
    }

    // [utest->req~ux.preferences.grouped-navigation~1]
    @Test
    void tabsOfOneGroupAreListedUnderItsHeading() {
        interact(() -> {
            TreeView<PreferencesNavigationItem> tabs = tree();
            List<TreeItem<PreferencesNavigationItem>> topLevel = tabs.getRoot().getChildren();

            assertEquals(1, topLevel.size());
            assertEquals(new PreferencesNavigationItem.Group(PreferencesGroup.GENERAL), topLevel.getFirst().getValue());
            assertEquals(List.of("First", "Second"), topLevel.getFirst().getChildren().stream()
                                                             .map(item -> item.getValue().displayName())
                                                             .toList());
        });
    }

    // [utest->req~ux.preferences.grouped-navigation~1]
    @Test
    void closedGroupKeepsItsTabShownAndOpensForASearch() {
        interact(() -> {
            TreeView<PreferencesNavigationItem> tabs = tree();
            TreeItem<PreferencesNavigationItem> heading = tabs.getRoot().getChildren().getFirst();
            heading.setExpanded(false);

            assertFalse(heading.isExpanded());
            assertEquals("First", ((Label) dialog.getDialogPane().lookup("#tabTitle")).getText());

            searchBox().setText("setting");
            assertTrue(tabs.getRoot().getChildren().getFirst().isExpanded());
        });
    }

    // [utest->req~ux.preferences.grouped-navigation~1]
    @Test
    void clickOnHeadingClosesAndOpensItsGroup() {
        interact(() -> {
            TreeItem<PreferencesNavigationItem> heading = tree().getRoot().getChildren().getFirst();

            headingCell().fireEvent(primaryPress());
            assertFalse(heading.isExpanded());

            headingCell().fireEvent(primaryPress());
            assertTrue(heading.isExpanded());
        });
    }

    @Test
    void rightClickOnHeadingLeavesItsGroupOpen() {
        interact(() -> {
            TreeItem<PreferencesNavigationItem> heading = tree().getRoot().getChildren().getFirst();

            headingCell().fireEvent(new MouseEvent(MouseEvent.MOUSE_PRESSED, 0, 0, 0, 0, MouseButton.SECONDARY, 1,
                    false, false, false, false, false, false, true, false, false, true, null));

            assertTrue(heading.isExpanded());
        });
    }

    // [utest->req~ux.preferences.grouped-navigation~1]
    @Test
    void enterOnSelectedHeadingClosesAndOpensItsGroupAndKeepsTheTabShown() {
        interact(() -> {
            TreeItem<PreferencesNavigationItem> heading = tree().getRoot().getChildren().getFirst();
            tree().getSelectionModel().select(heading);
            assertEquals("First", ((Label) dialog.getDialogPane().lookup("#tabTitle")).getText());

            tree().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            assertFalse(heading.isExpanded());

            tree().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            assertTrue(heading.isExpanded());
            assertEquals(heading, tree().getSelectionModel().getSelectedItem());
            assertEquals("First", ((Label) dialog.getDialogPane().lookup("#tabTitle")).getText());
        });
    }

    // [utest->req~ux.preferences.grouped-navigation~1]
    @Test
    void leftArrowOnTabClosesItsGroupAndSelectsItsHeading() {
        interact(() -> {
            TreeItem<PreferencesNavigationItem> heading = tree().getRoot().getChildren().getFirst();
            tree().getSelectionModel().select(heading.getChildren().getFirst());

            tree().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.LEFT, false, false, false, false));

            assertFalse(heading.isExpanded());
            assertEquals(heading, tree().getSelectionModel().getSelectedItem());
        });
    }

    // [utest->req~ux.preferences.grouped-navigation~1]
    @Test
    void clearingSearchKeepsGroupClosedByUser() {
        interact(() -> {
            tree().getRoot().getChildren().getFirst().setExpanded(false);
            searchBox().setText("setting");
            searchBox().clear();

            TreeItem<PreferencesNavigationItem> heading = tree().getRoot().getChildren().getFirst();
            assertFalse(heading.isExpanded());
            assertEquals(heading, tree().getSelectionModel().getSelectedItem());
            // The tab shown before stays shown, though only its heading is listed.
            assertFalse(((Label) dialog.getDialogPane().lookup("#tabTitle")).getText().isEmpty());
            assertNotNull(scrollPane().getContent());
        });
    }

    @SuppressWarnings("unchecked")
    private TreeView<PreferencesNavigationItem> tree() {
        return (TreeView<PreferencesNavigationItem>) dialog.getDialogPane().lookup("#preferencesTabList");
    }

    private TreeCell<?> headingCell() {
        tree().applyCss();
        tree().layout();
        return tree().lookupAll(".tree-cell").stream()
                     .map(node -> (TreeCell<?>) node)
                     .filter(cell -> cell.getItem() instanceof PreferencesNavigationItem.Group)
                     .findFirst()
                     .orElseThrow();
    }

    private static MouseEvent primaryPress() {
        return new MouseEvent(MouseEvent.MOUSE_PRESSED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, false, false, true, null);
    }

    private TextField searchBox() {
        return (TextField) dialog.getDialogPane().lookup("#searchBox");
    }

    private ScrollPane scrollPane() {
        return (ScrollPane) dialog.getDialogPane().lookup("#preferencesContainer");
    }

    private static PreferencesTab tab(String name, Label label) {
        return tab(name, label, new VBox(label));
    }

    private static PreferencesTab tab(String name, Label label, Node content) {
        PreferencesTab tab = mock(PreferencesTab.class);
        when(tab.getTabName()).thenReturn(name);
        when(tab.getTitle()).thenReturn(name);
        when(tab.getContent()).thenReturn(content);
        when(tab.getSearchableElements()).thenReturn(List.of(new SearchableElement(label.getText(), label)));
        when(tab.getSearchKeywords()).thenReturn(List.of(name));
        return tab;
    }
}
