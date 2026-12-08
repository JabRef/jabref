package org.jabref.logic.openoffice.uno;

import java.util.Optional;

import org.jabref.logic.util.strings.StringUtil;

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
            throws
            WrappedTargetException {

        if (StringUtil.isBlank(styleName)) {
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
            Optional<XStyle> caseInsensitiveMatch = Optional.empty();
            for (String elementName : elementNames) {
                try {
                    Object styleObj = xFamily.getByName(elementName);
                    Optional<XStyle> candidateStyle = UnoInterfaces.query(XStyle.class, styleObj);
                    if (candidateStyle.isEmpty()) {
                        continue;
                    }

                    Optional<String> displayName = getDisplayName(styleObj);

                    // Exact match on UI DisplayName (e.g. "Hanging Indent", "Hängender Einzug")
                    if (displayName.filter(styleName::equals).isPresent()) {
                        return candidateStyle;
                    }

                    // Fallback case-insensitive match (e.g. "hanging indent")
                    if (caseInsensitiveMatch.isEmpty()
                            && (styleName.equalsIgnoreCase(elementName)
                            || displayName.filter(styleName::equalsIgnoreCase).isPresent())) {
                        caseInsensitiveMatch = candidateStyle;
                    }
                } catch (NoSuchElementException _) {
                    // Ignore and continue search
                }
            }
            return caseInsensitiveMatch;
        }
    }

    private static Optional<String> getDisplayName(Object styleObj) throws WrappedTargetException {
        Optional<XPropertySet> propSet = UnoInterfaces.query(XPropertySet.class, styleObj);
        if (propSet.isEmpty()) {
            return Optional.empty();
        }
        return UnoProperties.getValueAsObject(propSet.get(), "DisplayName")
                            .filter(String.class::isInstance)
                            .map(String.class::cast);
    }

    public static Optional<XStyle> getParagraphStyle(XTextDocument doc, String styleName)
            throws
            WrappedTargetException {
        return getStyleFromFamily(doc, PARAGRAPH_STYLES, styleName);
    }

    public static Optional<XStyle> getCharacterStyle(XTextDocument doc, String styleName)
            throws
            WrappedTargetException {
        return getStyleFromFamily(doc, CHARACTER_STYLES, styleName);
    }

    public static Optional<String> getInternalNameOfStyle(XTextDocument doc, String familyName,
                                                          String name)
            throws
            WrappedTargetException {
        return getStyleFromFamily(doc, familyName, name)
                .map(XStyle::getName);
    }

    public static Optional<String> getInternalNameOfParagraphStyle(XTextDocument doc, String name)
            throws
            WrappedTargetException {
        return getInternalNameOfStyle(doc, PARAGRAPH_STYLES, name);
    }

    public static Optional<String> getInternalNameOfCharacterStyle(XTextDocument doc, String name)
            throws
            WrappedTargetException {
        return getInternalNameOfStyle(doc, CHARACTER_STYLES, name);
    }
}
