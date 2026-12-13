package org.jabref.logic.openoffice.uno;

import java.util.Optional;

import com.sun.star.beans.Property;
import com.sun.star.beans.XPropertySet;
import com.sun.star.beans.XPropertySetInfo;
import com.sun.star.container.NoSuchElementException;
import com.sun.star.container.XNameAccess;
import com.sun.star.container.XNameContainer;
import com.sun.star.style.XStyle;
import com.sun.star.style.XStyleFamiliesSupplier;
import com.sun.star.text.XTextDocument;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

@NullMarked
class UnoStyleTest {

    private XNameContainer characterStyles;
    private XTextDocument doc;
    private XNameContainer paragraphStyles;

    @BeforeEach
    void setUp() throws Exception {
        doc = mock(XTextDocument.class, withSettings().extraInterfaces(XStyleFamiliesSupplier.class));
        XStyleFamiliesSupplier fss = (XStyleFamiliesSupplier) doc;

        XNameAccess styleFamilies = mock(XNameAccess.class);
        characterStyles = mock(XNameContainer.class);
        paragraphStyles = mock(XNameContainer.class);

        when(fss.getStyleFamilies()).thenReturn(styleFamilies);
        when(styleFamilies.getByName(UnoStyle.CHARACTER_STYLES)).thenReturn(characterStyles);
        when(styleFamilies.getByName(UnoStyle.PARAGRAPH_STYLES)).thenReturn(paragraphStyles);
    }

    private XStyle createMockStyle(String internalName, String displayName) throws Exception {
        XStyle style = mock(XStyle.class, withSettings().extraInterfaces(XPropertySet.class));
        when(style.getName()).thenReturn(internalName);

        XPropertySet propSet = (XPropertySet) style;
        XPropertySetInfo propSetInfo = mock(XPropertySetInfo.class);
        when(propSet.getPropertySetInfo()).thenReturn(propSetInfo);
        when(propSetInfo.getProperties()).thenReturn(new Property[0]);
        when(propSet.getPropertyValue("DisplayName")).thenReturn(displayName);

        return style;
    }

    @Test
    void getParagraphStyleFindsDirectInternalName() throws Exception {
        XStyle hangingIndent = createMockStyle("Hanging indent", "Hanging Indent");
        when(paragraphStyles.getByName("Hanging indent")).thenReturn(hangingIndent);

        Optional<XStyle> result = UnoStyle.getParagraphStyle(doc, "Hanging indent");
        assertEquals(Optional.of("Hanging indent"), result.map(XStyle::getName));
    }

    @ParameterizedTest
    @CsvSource({
            "Hanging Indent, Hanging indent",
            "Body Text, Text body",
            "Default Paragraph Style, Standard"
    })
    void getParagraphStyleResolvesDisplayNameToInternalName(String displayName, String internalName) throws Exception {
        XStyle targetStyle = createMockStyle(internalName, displayName);
        when(paragraphStyles.getByName(displayName)).thenThrow(new NoSuchElementException());
        when(paragraphStyles.getElementNames()).thenReturn(new String[] {"Other", internalName});
        when(paragraphStyles.getByName("Other")).thenThrow(new NoSuchElementException());
        when(paragraphStyles.getByName(internalName)).thenReturn(targetStyle);

        Optional<XStyle> result = UnoStyle.getParagraphStyle(doc, displayName);
        assertEquals(Optional.of(internalName), result.map(XStyle::getName));
    }

    @Test
    void getParagraphStyleDoesNotMatchCaseMismatch() throws Exception {
        XStyle hangingIndent = createMockStyle("Hanging indent", "Hanging Indent");
        when(paragraphStyles.getByName("hanging indent")).thenThrow(new NoSuchElementException());
        when(paragraphStyles.getElementNames()).thenReturn(new String[] {"Hanging indent"});
        when(paragraphStyles.getByName("Hanging indent")).thenReturn(hangingIndent);

        Optional<XStyle> result = UnoStyle.getParagraphStyle(doc, "hanging indent");
        assertEquals(Optional.empty(), result);
    }

    @Test
    void getParagraphStyleResolvesLocalizedDisplayName() throws Exception {
        XStyle hangingIndent = createMockStyle("Hanging indent", "Hängender Einzug");
        when(paragraphStyles.getByName("Hängender Einzug")).thenThrow(new NoSuchElementException());
        when(paragraphStyles.getElementNames()).thenReturn(new String[] {"Hanging indent"});
        when(paragraphStyles.getByName("Hanging indent")).thenReturn(hangingIndent);

        Optional<XStyle> result = UnoStyle.getParagraphStyle(doc, "Hängender Einzug");
        assertEquals(Optional.of("Hanging indent"), result.map(XStyle::getName));
    }

    @Test
    void getParagraphStyleReturnsEmptyForNonExistentStyle() throws Exception {
        when(paragraphStyles.getByName("Unknown Style")).thenThrow(new NoSuchElementException());
        when(paragraphStyles.getElementNames()).thenReturn(new String[] {"Standard"});
        when(paragraphStyles.getByName("Standard")).thenThrow(new NoSuchElementException());

        Optional<XStyle> result = UnoStyle.getParagraphStyle(doc, "Unknown Style");
        assertEquals(Optional.empty(), result);
    }

    @Test
    void getCharacterStyleResolvesDisplayNameToInternalName() throws Exception {
        XStyle bulletStyle = createMockStyle("Bullets", "Bullet Symbols");
        when(characterStyles.getByName("Bullet Symbols")).thenThrow(new NoSuchElementException());
        when(characterStyles.getElementNames()).thenReturn(new String[] {"Standard", "Bullets"});
        when(characterStyles.getByName("Standard")).thenThrow(new NoSuchElementException());
        when(characterStyles.getByName("Bullets")).thenReturn(bulletStyle);

        Optional<XStyle> result = UnoStyle.getCharacterStyle(doc, "Bullet Symbols");
        assertEquals(Optional.of("Bullets"), result.map(XStyle::getName));
        assertEquals(Optional.of("Bullets"), UnoStyle.getInternalNameOfCharacterStyle(doc, "Bullet Symbols"));
    }
}
