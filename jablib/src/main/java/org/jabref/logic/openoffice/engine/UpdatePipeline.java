package org.jabref.logic.openoffice.engine;

import java.util.List;

import org.jabref.logic.citationstyle.CitationStyle;
import org.jabref.logic.openoffice.OpenOfficePreferences;
import org.jabref.logic.openoffice.bst.BstStyle;
import org.jabref.logic.openoffice.engine.storage.CitationMarkerWriter;
import org.jabref.logic.openoffice.engine.storage.DocumentStyleStore;
import org.jabref.logic.openoffice.engine.storage.MarkStore;
import org.jabref.logic.openoffice.jstyle.JStyle;
import org.jabref.logic.openoffice.style.OOStyle;
import org.jabref.logic.openoffice.uno.UnoCrossRef;
import org.jabref.logic.openoffice.uno.UnoStyle;
import org.jabref.logic.openoffice.uno.WriterDocumentAccessException;
import org.jabref.logic.openoffice.uno.WriterOperationException;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.openoffice.style.CitationGroup;

import com.sun.star.beans.IllegalTypeException;
import com.sun.star.beans.NotRemoveableException;
import com.sun.star.beans.PropertyVetoException;
import com.sun.star.lang.WrappedTargetException;
import com.sun.star.text.XTextDocument;
import org.jspecify.annotations.NullMarked;

/// Shared render-before-write pipeline. There is no incremental insertion or persisted numbering path.
@NullMarked
public final class UpdatePipeline {

    private final XTextDocument document;
    private final OpenOfficePreferences preferences;
    private final CitationMarkerWriter writer;
    private final RendererFactory renderers;
    private final BibliographySection bibliography = new BibliographySection();
    private final DocumentStyleStore states = new DocumentStyleStore();

    public UpdatePipeline(XTextDocument document, OpenOfficePreferences preferences, CitationMarkerWriter writer, RendererFactory renderers) {
        this.document = document;
        this.preferences = preferences;
        this.writer = writer;
        this.renderers = renderers;
    }

    public RenderResult render(OOStyle style, List<CitationGroup> groups, List<BibDatabase> databases, boolean includeBibliography)
            throws RenderException, WrappedTargetException {
        OOStyle renderingStyle = style instanceof JStyle jStyle
                                 ? resolveWriterStyles(jStyle, includeBibliography)
                                 : style;
        CitationRenderer renderer = renderers.create(renderingStyle);
        RenderOptions options = new RenderOptions(preferences.getBstCitationFormat(),
                includeBibliography && renderer.capabilities().hasBibliography(),
                style instanceof JStyle ? "" : preferences.getCslBibliographyTitle(),
                preferences.getCslBibliographyHeaderFormat(), preferences.getCslBibliographyBodyFormat(),
                preferences.getAlwaysAddCitedOnPages());
        return renderer.render(new RenderRequest(groups, databases, options));
    }

    private JStyle resolveWriterStyles(JStyle style, boolean includeBibliography) throws WrappedTargetException, RenderException {
        String paragraphFormat = style.getReferenceParagraphFormat();
        String headerFormat = style.getReferenceHeaderParagraphFormat();
        String characterFormat = style.getCitationCharacterFormat();

        if (includeBibliography) {
            paragraphFormat = resolveParagraphStyle(paragraphFormat);
            headerFormat = resolveParagraphStyle(headerFormat);
        }

        if (style.isFormatCitations() && !characterFormat.isEmpty()) {
            String requestedFormat = characterFormat;
            characterFormat = UnoStyle.getInternalNameOfCharacterStyle(document, requestedFormat)
                                      .orElseThrow(() -> MissingWriterStyleException.character(requestedFormat));
        }

        return style.withWriterStyleNames(paragraphFormat, headerFormat, characterFormat);
    }

    private String resolveParagraphStyle(String name) throws WrappedTargetException, RenderException {
        if (name.isEmpty()) {
            return name;
        }
        return UnoStyle.getInternalNameOfParagraphStyle(document, name)
                       .orElseThrow(() -> MissingWriterStyleException.paragraph(name));
    }

    public void apply(OOStyle style, MarkStore store, List<CitationGroup> groups, RenderResult result, boolean rebuildBibliography)
            throws WriterDocumentAccessException, WriterOperationException, WrappedTargetException, NotRemoveableException,
            IllegalTypeException, PropertyVetoException, RenderException {
        writer.apply(store, groups, result.markers());
        if (rebuildBibliography && renderers.create(style).capabilities().hasBibliography()) {
            bibliography.rebuild(document, result.bibliography(), style instanceof JStyle);
        }
        DocumentStyleStore.State state = switch (style) {
            case JStyle jStyle ->
                    new DocumentStyleStore.State(DocumentStyleStore.Family.JSTYLE, jStyle.getPath());
            case CitationStyle csl ->
                    new DocumentStyleStore.State(DocumentStyleStore.Family.CSL, csl.getStyleId());
            case BstStyle bst ->
                    new DocumentStyleStore.State(DocumentStyleStore.Family.BST, bst.getPath());
            default ->
                    throw new WriterOperationException("Unsupported citation style");
        };
        states.store(document, state);
        if (result.refreshCitedOnPages()) {
            UnoCrossRef.refresh(document);
        }
    }
}
