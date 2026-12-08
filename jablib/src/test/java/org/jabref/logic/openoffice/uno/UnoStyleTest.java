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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class UnoStyleTest {

    private XTextDocument doc;
    private XNameContainer paragraphStyles;

    @BeforeEach
    void setUp() throws Exception {
        doc = mock(XTextDocument.class, withSettings().extraInterfaces(XStyleFamiliesSupplier.class));
        XStyleFamiliesSupplier fss = (XStyleFamiliesSupplier) doc;

        XNameAccess styleFamilies = mock(XNameAccess.class);
        paragraphStyles = mock(XNameContainer.class);

        when(fss.getStyleFamilies()).thenReturn(styleFamilies);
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
        assertTrue(result.isPresent());
        assertEquals("Hanging indent", result.get().getName());
    }

    @Test
    void getParagraphStyleResolvesDisplayNameToInternalName() throws Exception {
        XStyle hangingIndent = createMockStyle("Hanging indent", "Hanging Indent");
        when(paragraphStyles.getByName("Hanging Indent")).thenThrow(new NoSuchElementException());
        when(paragraphStyles.getElementNames()).thenReturn(new String[] {"Standard", "Hanging indent"});
        when(paragraphStyles.getByName("Standard")).thenThrow(new NoSuchElementException());
        when(paragraphStyles.getByName("Hanging indent")).thenReturn(hangingIndent);

        Optional<XStyle> result = UnoStyle.getParagraphStyle(doc, "Hanging Indent");
        assertTrue(result.isPresent());
        assertEquals("Hanging indent", result.get().getName());
    }

    @Test
    void getParagraphStyleResolvesCaseInsensitive() throws Exception {
        XStyle hangingIndent = createMockStyle("Hanging indent", "Hanging Indent");
        when(paragraphStyles.getByName("hanging indent")).thenThrow(new NoSuchElementException());
        when(paragraphStyles.getElementNames()).thenReturn(new String[] {"Hanging indent"});
        when(paragraphStyles.getByName("Hanging indent")).thenReturn(hangingIndent);

        Optional<XStyle> result = UnoStyle.getParagraphStyle(doc, "hanging indent");
        assertTrue(result.isPresent());
        assertEquals("Hanging indent", result.get().getName());
    }

    @Test
    void getParagraphStyleResolvesLocalizedDisplayName() throws Exception {
        XStyle hangingIndent = createMockStyle("Hanging indent", "Hängender Einzug");
        when(paragraphStyles.getByName("Hängender Einzug")).thenThrow(new NoSuchElementException());
        when(paragraphStyles.getElementNames()).thenReturn(new String[] {"Hanging indent"});
        when(paragraphStyles.getByName("Hanging indent")).thenReturn(hangingIndent);

        Optional<XStyle> result = UnoStyle.getParagraphStyle(doc, "Hängender Einzug");
        assertTrue(result.isPresent());
        assertEquals("Hanging indent", result.get().getName());
    }

    @Test
    void getParagraphStyleReturnsEmptyForNonExistentStyle() throws Exception {
        when(paragraphStyles.getByName("Unknown Style")).thenThrow(new NoSuchElementException());
        when(paragraphStyles.getElementNames()).thenReturn(new String[] {"Standard"});
        when(paragraphStyles.getByName("Standard")).thenThrow(new NoSuchElementException());

        Optional<XStyle> result = UnoStyle.getParagraphStyle(doc, "Unknown Style");
        assertTrue(result.isEmpty());
    }
}
