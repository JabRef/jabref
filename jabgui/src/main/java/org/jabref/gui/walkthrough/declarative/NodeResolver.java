package org.jabref.gui.walkthrough.declarative;

import java.util.Arrays;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DialogPane;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeView;

import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.icon.JabRefIconView;

import com.google.common.collect.Streams;
import com.sun.javafx.scene.NodeHelper;
import com.sun.javafx.scene.control.LabeledText;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/// Resolves nodes from a Scene
@FunctionalInterface
public interface NodeResolver {
    /// Resolves a node from the given scene.
    ///
    /// @param scene the scene to search in
    /// @return an optional containing the found node, or empty if not found
    Optional<Node> resolve(@NonNull Scene scene);

    /// Creates a resolver that finds a node by CSS selector. The returned node is
    /// guaranteed to be visible.
    ///
    /// @param selector the CSS selector to find the node
    /// @return a resolver that finds the node by selector
    static NodeResolver selector(@NonNull String selector) {
        return scene -> scene.getRoot().lookupAll(selector).stream().filter(NodeResolver::isVisible).findFirst();
    }

    /// Creates a resolver that finds a node by its fx:id. The returned node is
    /// guaranteed to be visible.
    ///
    /// @param fxId the fx:id of the node
    /// @return a resolver that finds the node by fx:id
    static NodeResolver fxId(@NonNull String fxId) {
        return selector("#" + fxId);
    }

    /// Creates a resolver that finds a button by its graphic. The returned button is
    /// guaranteed to be visible.
    ///
    /// @param glyph the graphic of the button
    /// @return a resolver that finds the button by graphic
    static NodeResolver buttonWithGraphic(IconTheme.JabRefIcons glyph) {
        return scene -> Streams
                // .icon-button, .button selector is not used, because lookupAll doesn't support multiple selectors
                .concat(scene.getRoot().lookupAll(".button").stream(),
                        scene.getRoot().lookupAll(".icon-button").stream())
                .filter(node -> {
                    if (!(node instanceof ButtonBase button) || !NodeResolver.isVisible(button)) {
                        return false;
                    }
                    return containsGlyph(button.getGraphic(), glyph);
                })
                .findFirst();
    }

    /// Creates a resolver that finds a button by its graphic below the first visible node of
    /// type `container`. Use it when the same glyph occurs elsewhere in the scene (e.g. the
    /// DOI row's "Look up" button shares its icon with the file editor's "Get fulltext").
    static NodeResolver buttonWithGraphicIn(Class<? extends Node> container, IconTheme.JabRefIcons glyph) {
        return scene -> predicate(container::isInstance)
                .resolve(scene)
                .map(root -> findNode(root, node -> (node instanceof ButtonBase button)
                        && NodeResolver.isVisible(button)
                        && containsGlyph(button.getGraphic(), glyph)));
    }

    /// Creates a resolver that returns the first node any of the given resolvers finds, in order.
    static NodeResolver firstOf(NodeResolver... resolvers) {
        return scene -> Arrays.stream(resolvers)
                              .map(resolver -> resolver.resolve(scene))
                              .flatMap(Optional::stream)
                              .findFirst();
    }

    /// Creates a resolver that finds a node by a predicate. The returned node is
    /// guaranteed to be visible.
    ///
    /// @param predicate the predicate to match the node
    /// @return a resolver that finds the node matching the predicate
    static NodeResolver predicate(@NonNull Predicate<Node> predicate) {
        return scene -> Optional.ofNullable(findNode(scene.getRoot(),
                node -> NodeResolver.isVisible(node) && predicate.test(node)));
    }

    /// Creates a resolver that finds a button by its StandardAction. The button is
    /// matched by its tooltip text or button text. The returned button is guaranteed to
    /// be visible.
    ///
    /// @param action the StandardAction associated with the button
    /// @return a resolver that finds the button by action
    static NodeResolver action(@NonNull StandardActions action) {
        return scene -> Optional.ofNullable(findNode(scene.getRoot(), node -> {
            if (!(node instanceof ButtonBase button) || !NodeResolver.isVisible(button)) {
                return false;
            }

            if (button.getTooltip() != null) {
                String tooltipText = button.getTooltip().getText();
                if (tooltipText.equals(action.getText())) {
                    return true;
                }
            }

            if (button.getStyleClass().contains("icon-button")) {
                String actionText = action.getText();
                if (button.getTooltip() != null && button.getTooltip().getText() != null) {
                    String tooltipText = button.getTooltip().getText();
                    if (tooltipText.startsWith(actionText) || tooltipText.contains(actionText)) {
                        return true;
                    }
                }
                return button.getText().equals(actionText);
            }

            return false;
        }));
    }

    /// Creates a resolver that finds a button by its button type, assuming the node
    /// resolved is a [javafx.scene.control.DialogPane].
    ///
    /// @param buttonType the button type to find
    /// @return a resolver that finds the button by button type
    static NodeResolver buttonType(@NonNull ButtonType buttonType) {
        return scene -> predicate(DialogPane.class::isInstance)
                .resolve(scene)
                .map(node -> node instanceof DialogPane pane ? pane.lookupButton(buttonType) : null);
    }

    /// Creates a resolver that finds a node by selector first, then matches text
    /// content in the node and the node's LabeledText children. The returned node is
    /// guaranteed to be visible.
    ///
    /// @param selector    the style class to match
    /// @param textMatcher predicate to match text content in LabeledText children
    /// @return a resolver that finds the node by style class and text content
    static NodeResolver selectorWithText(@NonNull String selector, @NonNull Predicate<String> textMatcher) {
        return scene -> scene
                .getRoot()
                .lookupAll(selector)
                .stream()
                .filter(NodeHelper::isTreeVisible)
                .filter(node -> textMatcher.test(node.toString()) || node.lookupAll(".text").stream().anyMatch(child -> {
                            if (child instanceof LabeledText text) {
                                String textContent = text.getText();
                                return textContent != null && textMatcher.test(textContent);
                            }
                            return false;
                        }
                )).findFirst();
    }

    /// Creates a resolver that finds the cell of a tree row by the text of the row's item (its
    /// `toString()`). A tree renders cells only for the rows in view, so a row outside the view is
    /// scrolled into it first; otherwise the row could never be found.
    ///
    /// @param treeSelector the CSS selector of the tree
    /// @param textMatcher  predicate to match the text of the row's item
    /// @return a resolver that finds the cell of the matching row
    static NodeResolver treeCellWithText(@NonNull String treeSelector, @NonNull Predicate<String> textMatcher) {
        return scene -> scene.getRoot()
                             .lookupAll(treeSelector)
                             .stream()
                             .filter(NodeHelper::isTreeVisible)
                             .filter(TreeView.class::isInstance)
                             .map(node -> (TreeView<?>) node)
                             .findFirst()
                             .flatMap(tree -> IntStream.range(0, tree.getExpandedItemCount())
                                                       .filter(row -> textMatcher.test(String.valueOf(tree.getTreeItem(row).getValue())))
                                                       .boxed()
                                                       .findFirst()
                                                       .flatMap(row -> cellInView(tree, row).or(() -> {
                                                           tree.scrollTo(row);
                                                           tree.layout();
                                                           return cellInView(tree, row);
                                                       })));
    }

    private static Optional<Node> cellInView(TreeView<?> tree, int row) {
        Bounds view = tree.localToScene(tree.getLayoutBounds());
        return tree.lookupAll(".tree-cell").stream()
                   .filter(node -> node instanceof TreeCell<?> cell && cell.getIndex() == row && !cell.isEmpty())
                   .filter(cell -> view.contains(cell.localToScene(cell.getLayoutBounds())))
                   .findFirst();
    }

    /// Creates a resolver that finds a menu item by its text.
    ///
    /// @param text the already localized text of the menu item
    /// @return a resolver that finds the menu item by text
    static NodeResolver menuItem(@NonNull String text) {
        return scene -> {
            if (!(scene.getWindow() instanceof ContextMenu menu)) {
                return Optional.empty();
            }

            if (!menu.isShowing()) {
                return Optional.empty();
            }

            return menu.getItems().stream()
                       .filter(item -> NodeResolver.isVisible(item.getStyleableNode()))
                       .filter(item -> Optional
                               .ofNullable(item.getText())
                               .map(str -> str.contains(text))
                               .orElse(false))
                       .map(MenuItem::getStyleableNode).findFirst();
        };
    }

    @Nullable
    private static Node findNode(@NonNull Node root, @NonNull Predicate<Node> predicate) {
        if (predicate.test(root)) {
            return root;
        }

        if (root instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                Node result = findNode(child, predicate);
                if (result != null) {
                    return result;
                }
            }
        }

        return null;
    }

    private static boolean containsGlyph(@Nullable Node graphic, IconTheme.JabRefIcons glyph) {
        return graphic != null && findNode(graphic,
                node -> (node instanceof JabRefIconView jabRefIconView) && jabRefIconView.getGlyph() == glyph || glyph.matches(node)) != null;
    }

    private static boolean isVisible(@Nullable Node node) {
        return node != null && NodeHelper.isTreeVisible(node);
    }
}
