package org.jabref.logic.preferences;

import java.net.URI;
import java.util.Optional;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import org.jabref.logic.util.URLUtil;
import org.jabref.model.entry.identifier.ISBN;

import org.jspecify.annotations.NullMarked;

@NullMarked
public class ISBNPreferences {
    private final BooleanProperty useCustom;
    private final StringProperty defaultBaseURI;

    public ISBNPreferences(boolean useCustom, String defaultBaseURI) {
        this.useCustom = new SimpleBooleanProperty(useCustom);
        this.defaultBaseURI = new SimpleStringProperty(defaultBaseURI);
    }

    private ISBNPreferences() {
        this(
                false,                          // useCustom
                "https://openlibrary.org/isbn"  // defaultBaseURI
        );
    }

    public static ISBNPreferences getDefault() {
        return new ISBNPreferences();
    }

    public boolean shouldUseCustom() {
        return useCustom.get();
    }

    public BooleanProperty useCustomProperty() {
        return useCustom;
    }

    public void setUseCustom(boolean useCustom) {
        this.useCustom.set(useCustom);
    }

    public String getDefaultBaseURI() {
        return defaultBaseURI.get();
    }

    public StringProperty defaultBaseURIProperty() {
        return defaultBaseURI;
    }

    public void setDefaultBaseURI(String defaultBaseURI) {
        this.defaultBaseURI.set(defaultBaseURI);
    }

    // [impl->req~ux.identifier-links.selected-service~1]
    /// Builds the link the user gets for the ISBN: with the custom service if the user enabled one, otherwise with OpenLibrary.
    public Optional<URI> getExternalURI(ISBN isbn) {
        URI base = shouldUseCustom() ? URLUtil.createUri(getDefaultBaseURI()) : ISBN.RESOLVER;
        return isbn.getExternalURIFromBase(base);
    }
}
