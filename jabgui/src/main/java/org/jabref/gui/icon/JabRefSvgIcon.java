package org.jabref.gui.icon;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javafx.css.CssMetaData;
import javafx.css.StyleOrigin;
import javafx.css.Styleable;
import javafx.css.StyleableProperty;
import javafx.css.converter.PaintConverter;
import javafx.css.converter.SizeConverter;
import javafx.geometry.Bounds;
import javafx.scene.paint.Paint;
import javafx.scene.shape.SVGPath;

import tools.maran.svgnode.SvgNode;

/// Renders an SVG path as an icon that follows the same theme CSS as Ikonli font icons, so SVG icons need no
/// special styling.
///
/// Bridges two CSS properties (which font icons already honor) onto this node:
///
/// - `-fx-icon-color` -> [#setColor(Paint)]
/// - `-fx-font-size` -> [#setSize(double)], resolved against the root font-size (inherited)
public class JabRefSvgIcon extends SvgNode {

    private static final double MATERIAL_DESIGN_VIEWPORT_SIZE = 24;

    private static final CssMetaData<JabRefSvgIcon, Paint> ICON_COLOR =
            new CssMetaData<>("-fx-icon-color", PaintConverter.getInstance()) {
                /// A color set from code -- [SvgIcon#withColor], or an `-fx-icon-color` forwarded by
                /// [JabRefIconView] -- has to outlive the next CSS pass. JavaFX lets an author stylesheet win
                /// over a programmatic value, so the theme's `.ikonli-font-icon { -fx-icon-color }` rule would
                /// otherwise repaint the icon; withholding the property is the way to keep it.
                @Override
                public boolean isSettable(JabRefSvgIcon node) {
                    return node.colorProperty().getStyleOrigin() != StyleOrigin.USER && !node.colorProperty().isBound();
                }

                @Override
                public StyleableProperty<Paint> getStyleableProperty(JabRefSvgIcon node) {
                    return node.colorProperty();
                }
            };

    private static final CssMetaData<JabRefSvgIcon, Number> FONT_SIZE =
            new CssMetaData<>("-fx-font-size", SizeConverter.getInstance()) {
                @Override
                public boolean isSettable(JabRefSvgIcon node) {
                    return !node.sizeProperty().isBound();
                }

                @Override
                public StyleableProperty<Number> getStyleableProperty(JabRefSvgIcon node) {
                    return node.sizeProperty();
                }
            };

    private static final List<CssMetaData<? extends Styleable, ?>> CSS_META_DATA;

    static {
        List<CssMetaData<? extends Styleable, ?>> metaData = new ArrayList<>(SvgNode.getClassCssMetaData());
        metaData.add(ICON_COLOR);
        metaData.add(FONT_SIZE);
        CSS_META_DATA = Collections.unmodifiableList(metaData);
    }

    public JabRefSvgIcon(String path, double size) {
        super(path, size);
        getStyleClass().addAll("glyph-icon");

        // SvgNode fits the path bounds to the requested size, which drops the padding from the
        // 24×24 Material Design viewport. Restore those proportions so the drawing fits the
        // same CSS-sized box as a font icon. See https://github.com/Maran-Tools/svgnode/issues/8
        SVGPath outline = new SVGPath();
        outline.setContent(path);
        Bounds bounds = outline.getLayoutBounds();
        double scale = Math.max(bounds.getWidth(), bounds.getHeight()) / MATERIAL_DESIGN_VIEWPORT_SIZE;
        setScaleX(scale);
        setScaleY(scale);
    }

    public static List<CssMetaData<? extends Styleable, ?>> getClassCssMetaData() {
        return CSS_META_DATA;
    }

    @Override
    public List<CssMetaData<? extends Styleable, ?>> getCssMetaData() {
        return CSS_META_DATA;
    }
}
