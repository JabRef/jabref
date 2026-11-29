package org.jabref.gui.theme;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.Property;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.TraversalDirection;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.StackPane;

import org.jabref.gui.icon.IconTheme;
import org.jabref.logic.l10n.Localization;

import org.jspecify.annotations.NullMarked;

/// Picks a theme by its look: one card per theme, showing its bundled screenshot in the selected
/// color scheme above its name, the selected one highlighted. Unlike a combo box, every option is
/// visible at once, which is the point of choosing a theme.
///
/// The last card stands for a custom theme, a stylesheet of the user's own. It is applied on top
/// of the theme selected before, which therefore stays selected underneath while the custom card is.
@NullMarked
public class ThemeGalleryView extends FlowPane {

    private static final double THUMBNAIL_WIDTH = 160;
    private static final double THUMBNAIL_HEIGHT = 100;
    private static final double GAP = 12;
    private static final Set<KeyCode> ARROWS = EnumSet.of(KeyCode.LEFT, KeyCode.RIGHT, KeyCode.UP, KeyCode.DOWN);

    private final ToggleGroup cards = new ToggleGroup();
    private final List<ToggleButton> presetCards = new ArrayList<>();
    private final ToggleButton customCard = new ToggleButton(Localization.lang("Custom theme"));

    public ThemeGalleryView() {
        super(GAP, GAP);
        getStyleClass().add("theme-gallery");
        addEventFilter(KeyEvent.KEY_PRESSED, this::moveFocus);
    }

    /// Shows `themes` plus the custom card and keeps the selected card in sync with `theme` and
    /// `customThemeEnabled`. The cards follow `colorScheme`, as a theme's screenshot and, for some
    /// themes, its name depend on it.
    ///
    /// A click on a card writes the properties, and the properties alone decide which card is
    /// selected: a click on the selected card, which would deselect it, therefore leaves it selected.
    public void bind(List<ThemePreset> themes,
                     Property<ThemePreset> theme,
                     BooleanProperty customThemeEnabled,
                     ObservableValue<ThemeColorScheme> colorScheme) {
        Runnable select = () -> select(theme.getValue(), customThemeEnabled.get());
        for (ThemePreset preset : themes) {
            ToggleButton card = card(new ToggleButton(), () -> {
                customThemeEnabled.set(false);
                theme.setValue(preset);
            }, select);
            card.setUserData(preset);
            presetCards.add(card);
        }
        StackPane plus = new StackPane(IconTheme.JabRefIcons.ADD_NOBOX.getGraphicNode());
        plus.setPrefSize(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT);
        plus.getStyleClass().add("theme-card-custom");
        customCard.setGraphic(plus);
        card(customCard, () -> customThemeEnabled.set(true), select);

        show(colorScheme.getValue());
        colorScheme.addListener((_, _, newColorScheme) -> show(newColorScheme));

        select.run();
        theme.addListener(_ -> select.run());
        customThemeEnabled.addListener(_ -> select.run());
    }

    private ToggleButton card(ToggleButton card, Runnable onClick, Runnable select) {
        card.setToggleGroup(cards);
        card.setContentDisplay(ContentDisplay.TOP);
        card.getStyleClass().add("theme-card");
        card.setOnAction(_ -> {
            onClick.run();
            select.run();
        });
        getChildren().add(card);
        return card;
    }

    /// The cards share a toggle group, whose arrow keys cycle through all cards and never leave
    /// them. In the gallery the arrows move through the grid instead, and past its first or last
    /// card out of it, so that the row above and the settings below stay reachable by keyboard.
    private void moveFocus(KeyEvent event) {
        KeyCode code = event.getCode();
        if (!ARROWS.contains(code) || !(event.getTarget() instanceof ToggleButton card) || !getChildren().contains(card)) {
            return;
        }
        event.consume();
        List<ToggleButton> all = cards();
        int index = all.indexOf(card);
        Optional<ToggleButton> target = switch (code) {
            case LEFT ->
                    index > 0 ? Optional.of(all.get(index - 1)) : Optional.empty();
            case RIGHT ->
                    index < all.size() - 1 ? Optional.of(all.get(index + 1)) : Optional.empty();
            case UP ->
                    cardInNeighbouringRow(card, all, false);
            default ->
                    cardInNeighbouringRow(card, all, true);
        };
        boolean forward = code == KeyCode.RIGHT || code == KeyCode.DOWN;
        target.ifPresentOrElse(Node::requestFocus,
                () -> (forward ? all.getLast() : all.getFirst())
                        .requestFocusTraversal(forward ? TraversalDirection.NEXT : TraversalDirection.PREVIOUS));
    }

    private List<ToggleButton> cards() {
        return getChildren().stream()
                            .filter(ToggleButton.class::isInstance)
                            .map(ToggleButton.class::cast)
                            .toList();
    }

    /// The card in the row above or below `card` that is closest to it horizontally.
    ///
    /// Cards differ in height (a name on two lines, the custom card) and each row is centred
    /// vertically, so the cards of one row do not share a top edge. The row is therefore found
    /// first, as the cards overlapping the nearest card vertically, and only then the column.
    private static Optional<ToggleButton> cardInNeighbouringRow(ToggleButton card, List<ToggleButton> all, boolean below) {
        Bounds from = card.getBoundsInParent();
        List<ToggleButton> beyond = all.stream()
                                       .filter(other -> below
                                                        ? other.getBoundsInParent().getMinY() >= from.getMaxY()
                                                        : other.getBoundsInParent().getMaxY() <= from.getMinY())
                                       .toList();
        return beyond.stream()
                     .min(Comparator.comparingDouble(other -> below ? other.getBoundsInParent().getMinY() : -other.getBoundsInParent().getMaxY()))
                     .flatMap(nearest -> beyond.stream()
                                               .filter(other -> overlapVertically(other, nearest))
                                               .min(Comparator.comparingDouble(other -> Math.abs(other.getBoundsInParent().getCenterX() - from.getCenterX()))));
    }

    private static boolean overlapVertically(Node first, Node second) {
        Bounds a = first.getBoundsInParent();
        Bounds b = second.getBoundsInParent();
        return a.getMinY() < b.getMaxY() && b.getMinY() < a.getMaxY();
    }

    private void show(ThemeColorScheme colorScheme) {
        for (ToggleButton card : presetCards) {
            ThemePreset preset = (ThemePreset) card.getUserData();
            card.setText(preset.getLocalizedName(colorScheme));
            // A theme without a screenshot for this color scheme shows its name only.
            preset.getPreview(colorScheme)
                  .map(url -> ThemePreviewView.screenshot(url, THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT))
                  .ifPresentOrElse(card::setGraphic, () -> card.setGraphic(null));
        }
    }

    private void select(ThemePreset theme, boolean customThemeEnabled) {
        if (customThemeEnabled) {
            cards.selectToggle(customCard);
            return;
        }
        presetCards.stream()
                   .filter(card -> card.getUserData() == theme)
                   .findFirst()
                   .ifPresent(cards::selectToggle);
    }
}
