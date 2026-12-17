package org.jabref.logic.openoffice.engine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.layout.LayoutFormatterPreferences;
import org.jabref.logic.openoffice.OpenOfficePreferences;
import org.jabref.logic.openoffice.engine.storage.CitationMarkerWriter;
import org.jabref.logic.openoffice.jstyle.JStyle;
import org.jabref.logic.openoffice.uno.UnoStyle;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.openoffice.ootext.OOText;
import org.jabref.model.openoffice.style.CitationGroup;
import org.jabref.model.openoffice.style.CitationType;

import com.sun.star.text.XTextDocument;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@NullMarked
@ResourceLock("Localization.lang")
class UpdatePipelineTest {

    @Test
    void citationOnlyRenderingDoesNotValidateBibliographyParagraphStyles() throws Exception {
        XTextDocument document = mock(XTextDocument.class);
        JStyle style = mock(JStyle.class);
        when(style.getReferenceParagraphFormat()).thenReturn("Missing bibliography body");
        when(style.getReferenceHeaderParagraphFormat()).thenReturn("Missing bibliography heading");
        when(style.isFormatCitations()).thenReturn(true);
        when(style.getCitationCharacterFormat()).thenReturn("Citation");
        RendererFactory renderers = mock(RendererFactory.class);
        CitationRenderer renderer = mock(CitationRenderer.class);
        JStyle resolvedStyle = mock(JStyle.class);
        when(style.withWriterStyleNames("Missing bibliography body", "Missing bibliography heading", "Citation")).thenReturn(resolvedStyle);
        when(renderers.create(resolvedStyle)).thenReturn(renderer);
        RenderResult expected = new RenderResult(Map.of(), List.of(), List.of());
        when(renderer.render(any())).thenReturn(expected);
        CitationMarkerWriter writer = mock(CitationMarkerWriter.class);
        OpenOfficePreferences preferences = OpenOfficePreferences.getDefault();
        UpdatePipeline pipeline = new UpdatePipeline(document, preferences, writer, renderers);
        try (MockedStatic<UnoStyle> styles = mockStatic(UnoStyle.class)) {
            styles.when(() -> UnoStyle.getInternalNameOfCharacterStyle(document, "Citation")).thenReturn(Optional.of("Citation"));

            assertEquals(expected, pipeline.render(style, List.of(), List.of(), false));

            verify(renderer).render(new RenderRequest(List.of(), List.of(),
                    new RenderOptions(preferences.getBstCitationFormat(), false, "", preferences.getCslBibliographyHeaderFormat(),
                            preferences.getCslBibliographyBodyFormat(), preferences.getAlwaysAddCitedOnPages())));
            styles.verify(() -> UnoStyle.getInternalNameOfCharacterStyle(document, "Citation"));
            styles.verifyNoMoreInteractions();
            verifyNoInteractions(writer);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void requiredCharacterStyleIsValidatedWithOrWithoutBibliography(boolean includeBibliography) throws Exception {
        XTextDocument document = mock(XTextDocument.class);
        JStyle style = mock(JStyle.class);
        when(style.getReferenceParagraphFormat()).thenReturn("");
        when(style.getReferenceHeaderParagraphFormat()).thenReturn("");
        when(style.isFormatCitations()).thenReturn(true);
        when(style.getCitationCharacterFormat()).thenReturn("Missing citation character style");
        RendererFactory renderers = mock(RendererFactory.class);
        CitationRenderer renderer = mock(CitationRenderer.class);
        when(renderers.create(style)).thenReturn(renderer);
        CitationMarkerWriter writer = mock(CitationMarkerWriter.class);
        UpdatePipeline pipeline = new UpdatePipeline(document, mock(OpenOfficePreferences.class), writer, renderers);
        try (MockedStatic<UnoStyle> styles = mockStatic(UnoStyle.class)) {
            MissingWriterStyleException error = assertThrows(MissingWriterStyleException.class,
                    () -> pipeline.render(style, List.of(), List.of(), includeBibliography));

            assertEquals(Optional.of(Localization.lang("You must create the following character style in LibreOffice: %0",
                    "Missing citation character style")), error.localizedMessage());
            styles.verify(() -> UnoStyle.getInternalNameOfCharacterStyle(document, "Missing citation character style"));
            verifyNoInteractions(renderer, writer);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"paragraph", "header", "character"})
    void missingWriterStyleReportsItsNameAndCorrectiveActionBeforeRendering(String family) throws Exception {
        String missingStyle = "Required research " + family + " style";
        XTextDocument document = mock(XTextDocument.class);
        JStyle style = mock(JStyle.class);
        when(style.getReferenceParagraphFormat()).thenReturn("paragraph".equals(family) ? missingStyle : "Standard");
        when(style.getReferenceHeaderParagraphFormat()).thenReturn("header".equals(family) ? missingStyle : "Heading 2");
        when(style.isFormatCitations()).thenReturn(true);
        when(style.getCitationCharacterFormat()).thenReturn(missingStyle);
        RendererFactory renderers = mock(RendererFactory.class);
        CitationRenderer renderer = mock(CitationRenderer.class);
        when(renderers.create(style)).thenReturn(renderer);
        CitationMarkerWriter writer = mock(CitationMarkerWriter.class);
        UpdatePipeline pipeline = new UpdatePipeline(document, mock(OpenOfficePreferences.class), writer, renderers);
        try (MockedStatic<UnoStyle> styles = mockStatic(UnoStyle.class)) {
            styles.when(() -> UnoStyle.getInternalNameOfParagraphStyle(document, "Standard")).thenReturn(Optional.of("Standard"));
            styles.when(() -> UnoStyle.getInternalNameOfParagraphStyle(document, "Heading 2")).thenReturn(Optional.of("Heading 2"));

            MissingWriterStyleException error = assertThrows(MissingWriterStyleException.class,
                    () -> pipeline.render(style, List.of(), List.of(), true));

            String expected = "character".equals(family)
                              ? Localization.lang("You must create the following character style in LibreOffice: %0", missingStyle)
                              : Localization.lang("You must create the following paragraph style in LibreOffice: %0", missingStyle);
            assertEquals(Optional.of(expected), error.localizedMessage());
            verifyNoInteractions(renderer, writer);
        }
    }

    @Test
    void resolvedInternalStyleNamesReachGeneratedFormatting(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("display-name-propagation.jstyle");
        Files.writeString(path, """
                NAME
                Display name propagation
                PROPERTIES
                Title="References"
                ReferenceParagraphFormat="Hanging Indent"
                ReferenceHeaderParagraphFormat="Default Paragraph Style"
                CITATION
                BibTeXKeyCitations=true
                FormatCitations=true
                CitationCharacterFormat="Bullet Symbols"
                LAYOUT
                default=\\title
                """);
        JStyle style = new JStyle(path, LayoutFormatterPreferences.getDefault(), new JournalAbbreviationRepository());
        XTextDocument document = mock(XTextDocument.class);
        RendererFactory renderers = mock(RendererFactory.class);
        when(renderers.create(any(JStyle.class))).thenAnswer(invocation -> new JStyleRenderer(invocation.getArgument(0)));
        UpdatePipeline pipeline = new UpdatePipeline(document, OpenOfficePreferences.getDefault(), mock(CitationMarkerWriter.class), renderers);
        CitationGroup group = RendererTestData.group("g1", CitationType.AUTHORYEAR_PAR, "alpha");
        BibDatabase database = new BibDatabase(List.of(RendererTestData.entry("alpha", "Alpha title")));

        try (MockedStatic<UnoStyle> styles = mockStatic(UnoStyle.class)) {
            styles.when(() -> UnoStyle.getInternalNameOfParagraphStyle(document, "Hanging Indent")).thenReturn(Optional.of("Hanging indent"));
            styles.when(() -> UnoStyle.getInternalNameOfParagraphStyle(document, "Default Paragraph Style")).thenReturn(Optional.of("Standard"));
            styles.when(() -> UnoStyle.getInternalNameOfCharacterStyle(document, "Bullet Symbols")).thenReturn(Optional.of("Bullets"));

            RenderResult result = pipeline.render(style, List.of(group), List.of(database), true);

            assertEquals(OOText.fromString("<span oo:CharStyleName=\"Bullets\"><span lang=\"zxx\">alpha</span></span>"),
                    result.markers().get(group.groupId));
            assertEquals(List.of(
                            "<p oo:ParaStyleName=\"Standard\">References</p>",
                            "<p oo:ParaStyleName=\"Hanging indent\">Alpha title</p>"),
                    result.bibliography().stream().map(text -> text.toString()).toList());
        }
    }
}
