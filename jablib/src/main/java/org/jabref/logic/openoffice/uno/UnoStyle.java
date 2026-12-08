package org.jabref.logic.openoffice.uno;

import java.util.Optional;

import com.sun.star.beans.XPropertySet;
import com.sun.star.container.NoSuchElementException;
import com.sun.star.container.XNameAccess;
import com.sun.star.container.XNameContainer;
import com.sun.star.lang.WrappedTargetException;
import com.sun.star.style.XStyle;
import com.sun.star.style.XStyleFamiliesSupplier;
import com.sun.star.text.XTextDocument;

/// Styles in the document.
public class UnoStyle {

    public static final String CHARACTER_STYLES = "CharacterStyles";
    public static final String PARAGRAPH_STYLES = "ParagraphStyles";

    private UnoStyle() {
    }

    private static Optional<XStyle> getStyleFromFamily(XTextDocument doc, String familyName, String styleName)
        throws WrappedTargetException {

        if (styleName == null || styleName.isBlank()) {
            return Optional.empty();
        }

        XStyleFamiliesSupplier fss = UnoInterfaces.query(XStyleFamiliesSupplier.class, doc).get();
        XNameAccess families = UnoInterfaces.query(XNameAccess.class, fss.getStyleFamilies()).get();
        XNameContainer xFamily;
        try {
            xFamily = UnoInterfaces.query(XNameContainer.class, families.getByName(familyName)).get();
        } catch (NoSuchElementException ex) {
            String msg = "Style family name '%s' is not recognized".formatted(familyName);
            throw new IllegalArgumentException(msg, ex);
        }

        // 1. Direct lookup by internal programmatic name (e.g. "Hanging indent")
        try {
            Object style = xFamily.getByName(styleName);
            return UnoInterfaces.query(XStyle.class, style);
        } catch (NoSuchElementException _) {
            // 2. Fallback: match by UI DisplayName or case-insensitively
            String[] elementNames = xFamily.getElementNames();
            XStyle caseInsensitiveMatch = null;
            for (String elementName : elementNames) {
                try {
                    Object styleObj = xFamily.getByName(elementName);
                    Optional<XStyle> candidateStyle = UnoInterfaces.query(XStyle.class, styleObj);
                    if (candidateStyle.isEmpty()) {
                        continue;
                    }

                    Optional<XPropertySet> propSet = UnoInterfaces.query(XPropertySet.class, styleObj);
                    Optional<String> displayName = Optional.empty();
                    if (propSet.isPresent()) {
                        displayName = UnoProperties.getValueAsObject(propSet.get(), "DisplayName")
                                                   .filter(String.class::isInstance)
                                                   .map(String.class::cast);
                    }

                    // Exact match on UI DisplayName (e.g. "Hanging Indent", "Hängender Einzug")
                    if (displayName.isPresent() && styleName.equals(displayName.get())) {
                        return candidateStyle;
                    }

                    // Fallback case-insensitive match (e.g. "hanging indent")
                    if (caseInsensitiveMatch == null) {
                        if (styleName.equalsIgnoreCase(elementName)
                            || (displayName.isPresent() && styleName.equalsIgnoreCase(displayName.get()))) {
                            caseInsensitiveMatch = candidateStyle.get();
                        }
                    }
                } catch (NoSuchElementException _) {
                    // Ignore and continue search
                }
            }
            return Optional.ofNullable(caseInsensitiveMatch);
        }
    }

    public static Optional<XStyle> getParagraphStyle(XTextDocument doc, String styleName)
        throws WrappedTargetException {
        return getStyleFromFamily(doc, PARAGRAPH_STYLES, styleName);
    }

    public static Optional<XStyle> getCharacterStyle(XTextDocument doc, String styleName)
        throws WrappedTargetException {
        return getStyleFromFamily(doc, CHARACTER_STYLES, styleName);
    }

    public static Optional<String> getInternalNameOfStyle(XTextDocument doc, String familyName,
                                                          String name)
        throws WrappedTargetException {
        return getStyleFromFamily(doc, familyName, name)
                                                        .map(XStyle::getName);
    }

    public static Optional<String> getInternalNameOfParagraphStyle(XTextDocument doc, String name)
        throws WrappedTargetException {
        return getInternalNameOfStyle(doc, PARAGRAPH_STYLES, name);
    }

    public static Optional<String> getInternalNameOfCharacterStyle(XTextDocument doc, String name)
        throws WrappedTargetException {
        return getInternalNameOfStyle(doc, CHARACTER_STYLES, name);
    }
}
