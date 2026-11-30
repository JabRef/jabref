package org.jabref.logic.preferences;

import java.net.URI;
import java.util.Optional;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import org.jabref.logic.util.URLUtil;
import org.jabref.model.entry.identifier.DOI;

public class DOIPreferences {
    private final BooleanProperty useCustom;
    private final StringProperty defaultBaseURI;

    public DOIPreferences(boolean useCustom, String defaultBaseURI) {
        this.useCustom = new SimpleBooleanProperty(useCustom);
        this.defaultBaseURI = new SimpleStringProperty(defaultBaseURI);
    }

    private DOIPreferences() {
        this(
                false,            // useCustom
                "https://doi.org" // defaultBaseURI
        );
    }

    public static DOIPreferences getDefault() {
        return new DOIPreferences();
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
    /// Builds the link the user gets for the DOI: with the custom resolver if the user enabled one, otherwise with https://doi.org.
    /// Fetchers that query a service's API need that service instead and use [DOI#getExternalURI()].
    public Optional<URI> getExternalURI(DOI doi) {
        URI base = shouldUseCustom() ? URLUtil.createUri(getDefaultBaseURI()) : DOI.RESOLVER;
        return doi.getExternalURIFromBase(base);
    }
}
