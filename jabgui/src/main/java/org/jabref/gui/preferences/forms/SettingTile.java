package org.jabref.gui.preferences.forms;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import org.jabref.gui.icon.IconTheme;

import org.controlsfx.control.ToggleSwitch;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// One setting as a row of its own: the caption (with optional description lines beneath) on the
/// left, then the controls. Below that row, a tile can hold details: the settings that depend on
/// its switch, or what an expanding tile opens.
///
/// Controls start at a common line, the end of a caption column of fixed width, so that the
/// controls of all tiles line up whatever their captions; a control that shows more than a single
/// value grows from there to the end of the row. A switch, or the chevron of a tile that expands,
/// is no control of that kind: it sits at the end of the row, and a tile with nothing else lets its
/// caption take the whole row.
///
/// The caption follows the control's disabled state, so that a setting disabled by a condition
/// reads as disabled as a whole and not only at its control. A switch tile toggles when clicked
/// anywhere outside its controls, as the whole row is the setting.
@NullMarked
final class SettingTile extends VBox {

    static final String STYLE_CLASS = "setting-tile";

    private final Label title;
    private final VBox captions;
    private final HBox controls = new HBox(FormMetrics.GAP);
    /// The end of the row, before the switch or chevron: help, which is about the setting as a
    /// whole, so that the help buttons of a page line up whatever the setting is.
    private final HBox trailing = new HBox(FormMetrics.GAP);
    private final Header header;
    /// No spacing: its rows touch, so that each row's hover covers the band edge to edge.
    private final VBox details = new VBox();
    private final BooleanProperty expanded = new SimpleBooleanProperty(false);
    /// The vertical line along the details of a switch, in their indent; laid out by [#layoutChildren],
    /// so that it takes no room of its own.
    private final Region guide = new Region();
    private final Node control;
    private boolean expandable;
    /// How deep the tile sits in the details of other tiles; see [#setLevel].
    private int level;

    SettingTile(String titleText, Node control) {
        this.control = control;
        getStyleClass().add(STYLE_CLASS);

        title = new Label(titleText);
        title.getStyleClass().add("setting-tile-title");
        wrap(title);
        followControl(title);

        captions = new VBox(2, title);
        captions.setAlignment(Pos.CENTER_LEFT);

        controls.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(controls, Priority.ALWAYS);

        trailing.setAlignment(Pos.CENTER_RIGHT);
        trailing.visibleProperty().bind(Bindings.isNotEmpty(trailing.getChildren()));
        trailing.managedProperty().bind(trailing.visibleProperty());

        header = new Header(captions, controls, trailing);
        header.getStyleClass().add("setting-tile-header");
        header.setAlignment(Pos.CENTER_LEFT);

        details.getStyleClass().add("setting-tile-details");
        details.managedProperty().bind(details.visibleProperty());
        details.setVisible(false);

        getChildren().addAll(header, details);

        controls.getChildren().addListener((ListChangeListener<Node>) _ -> fitCaption());
        control.getProperties().put(SettingTile.class, this);
        if (control instanceof ToggleSwitch toggle) {
            header.getChildren().add(toggle);
            header.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
                if (isPlainClick(event) && !toggle.isDisabled() && !hitsControls(event)) {
                    toggle.setSelected(!toggle.isSelected());
                }
            });
        } else {
            controls.getChildren().add(control);
        }
        fitCaption();
    }

    Label title() {
        return title;
    }

    Node control() {
        return control;
    }

    /// What sits beside the caption: the control (unless it is a switch) and the attachments.
    List<Node> controls() {
        return controls.getChildren();
    }

    /// Where the settings go that depend on this tile's switch.
    VBox details() {
        return details;
    }

    /// Shows the details whether the switch is on or off, but enables them only while it is on, so
    /// that one sees what turning it on offers. A setting that depends on a switch cannot be changed
    /// while the switch itself cannot.
    void enableDetailsWhenOn(ToggleSwitch toggle) {
        guide.getStyleClass().add("setting-tile-guide");
        guide.setManaged(false);
        guide.visibleProperty().bind(details.visibleProperty());
        getChildren().add(guide);
        details.visibleProperty().bind(Bindings.isNotEmpty(details.getChildren()));
        details.disableProperty().bind(toggle.selectedProperty().not().or(toggle.disabledProperty()));
    }

    /// Makes the row close and open the details on a click, with a chevron at the end of the row
    /// showing which way: for a setting whose options need more room than fits in the row, such as
    /// a gallery to pick from. The details start open, so that the options are in sight.
    void expandOnClick() {
        expandable = true;
        expanded.set(true);
        Node chevron = IconTheme.JabRefIcons.EXPAND.getGraphicNode();
        chevron.rotateProperty().bind(Bindings.when(expanded).then(180).otherwise(0));
        header.getChildren().add(chevron);
        header.getStyleClass().add("setting-tile-expander");
        header.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (isPlainClick(event)) {
                expanded.set(!expanded.get());
            }
        });
        // The row is the only way to open the details, so it has to work without a mouse, too.
        header.setFocusTraversable(true);
        // A collapsible panel's role, as only that exposes the open or closed state to screen readers.
        header.setAccessibleRole(AccessibleRole.TITLED_PANE);
        header.setAccessibleText(title.getText());
        expanded.addListener((_, _, _) -> header.notifyAccessibleAttributeChanged(AccessibleAttribute.EXPANDED));
        header.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.SPACE || event.getCode() == KeyCode.ENTER) {
                expanded.set(!expanded.get());
                event.consume();
            }
        });
        details.visibleProperty().bind(expanded);
    }

    /// The row of the tile. For a tile that expands, it tells assistive technology whether the
    /// details are open, however they were opened, and opens or closes them on its request.
    private final class Header extends HBox {

        Header(Node... children) {
            super(FormMetrics.TILE_HEADER_GAP, children);
        }

        @Override
        public @Nullable Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
            if (expandable && attribute == AccessibleAttribute.EXPANDED) {
                return expanded.get();
            }
            return super.queryAccessibleAttribute(attribute, parameters);
        }

        @Override
        public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
            if (expandable && action == AccessibleAction.EXPAND) {
                expanded.set(true);
            } else if (expandable && action == AccessibleAction.COLLAPSE) {
                expanded.set(false);
            } else {
                super.executeAccessibleAction(action, parameters);
            }
        }
    }

    /// A click of the primary button that was no drag. A double click toggles twice, as two clicks
    /// on the switch itself would.
    private static boolean isPlainClick(MouseEvent event) {
        return event.getButton() == MouseButton.PRIMARY && event.isStillSincePress();
    }

    /// Whether `child` is the details of this tile and only hidden because the tile is closed.
    boolean isClosedDetails(Node child) {
        return expandable && child == details && !expanded.get();
    }

    void expand() {
        expanded.set(true);
    }

    void collapse() {
        expanded.set(false);
    }

    void addDescription(Label description) {
        followControl(description);
        addCaptionLine(description);
    }

    /// Adds the line saying why the setting is disabled. Unlike a description, it does not follow
    /// the control's disabled state, which it explains, and so stays readable.
    void addReason(Label reason) {
        addCaptionLine(reason);
    }

    private void addCaptionLine(Label line) {
        line.getStyleClass().add("setting-tile-description");
        wrap(line);
        captions.getChildren().add(line);
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        if (guide.getParent() == this) {
            // Below where the caption of this tile's row starts, so that the rows below hang from it.
            double x = (level + 1) * FormMetrics.TILE_SUBLEVEL_INDENT;
            guide.resizeRelocate(snapPositionX(x), details.getLayoutY(), guide.prefWidth(-1), details.getHeight());
        }
    }

    /// Marks the tile as a setting that depends on another, `level` steps deep. Its row is indented
    /// by that many [FormMetrics#TILE_SUBLEVEL_INDENT]s (in the stylesheet), and its caption column
    /// is narrower by as much, so that its controls still start at the common line.
    void setLevel(int level) {
        this.level = level;
        fitCaption();
    }

    /// Places `node` at the end of the row, before the switch or chevron. It does not follow the
    /// control's disabled state: help stays available while the setting is not.
    void attachTrailing(Node node) {
        node.getProperties().put(SettingTile.class, this);
        trailing.getChildren().add(node);
    }

    /// Places `attachment` after what the row's controls hold so far, so attachments follow in the
    /// order they were attached. An attachment to a switch goes there too, so that it starts at the
    /// common line and the switch stays at the end of the row.
    void attach(Node attachment) {
        attachment.getProperties().put(SettingTile.class, this);
        // In a narrow dialog the input before it shrinks; a button keeps its whole text.
        if (attachment instanceof ButtonBase button) {
            button.setMinWidth(Region.USE_PREF_SIZE);
        }
        controls.getChildren().add(attachment);
    }

    /// The tile `node` sits in as its control or as one of the attachments beside it. Each tile
    /// registers these with itself, so the answer does not depend on how the tile nests its rows.
    static Optional<SettingTile> holding(Node node) {
        return Optional.ofNullable(node.getProperties().get(SettingTile.class))
                       .map(SettingTile.class::cast);
    }

    /// With controls in the row, the caption is a column of fixed width, so that the controls start
    /// at the same line in every tile; with only a switch, the caption takes the whole row. In a
    /// dialog too narrow for that column and the controls' preferred widths, both shrink rather
    /// than the tab scrolling sideways, and the controls no longer line up exactly.
    private void fitCaption() {
        boolean hasControls = !controls.getChildren().isEmpty();
        double indent = level * FormMetrics.TILE_SUBLEVEL_INDENT;
        double width = hasControls ? FormMetrics.TILE_CAPTION_COLUMN_WIDTH - indent : Region.USE_COMPUTED_SIZE;
        captions.setMinWidth(hasControls ? FormMetrics.TILE_CAPTION_MIN_WIDTH - indent : 0);
        captions.setPrefWidth(width);
        captions.setMaxWidth(hasControls ? width : Double.MAX_VALUE);
        HBox.setHgrow(captions, hasControls ? Priority.NEVER : Priority.ALWAYS);
        controls.setVisible(hasControls);
        controls.setManaged(hasControls);
    }

    /// Whether the click went to a control, an attachment or a help button itself. The controls'
    /// row stretches up to the switch, so a click on its empty part is a click on the tile and
    /// toggles it.
    private boolean hitsControls(MouseEvent event) {
        return Stream.iterate(event.getPickResult().getIntersectedNode(), Objects::nonNull, Node::getParent)
                     .anyMatch(node -> node == control || node.getParent() == controls || node.getParent() == trailing);
    }

    /// Greys `caption` out with the control, so that a disabled setting reads as disabled as a whole.
    private void followControl(Label caption) {
        caption.disableProperty().bind(control.disabledProperty());
    }

    private static void wrap(Label caption) {
        caption.setWrapText(true);
        caption.setMaxWidth(Double.MAX_VALUE);
    }
}
