package org.jabref.logic.layout.format;

import java.net.URI;

import org.jabref.logic.layout.LayoutFormatter;
import org.jabref.logic.preferences.DOIPreferences;
import org.jabref.model.entry.identifier.DOI;

/// Used to fix [1588028] export HTML table DOI URL.
///
/// Turns a DOI into a link with the resolver set in the [DOIPreferences] (see [DOIPreferences#getExternalURI]).
/// Text that is no DOI is returned as is.
public class DOICheck implements LayoutFormatter {

    private final DOIPreferences doiPreferences;

    public DOICheck(DOIPreferences doiPreferences) {
        this.doiPreferences = doiPreferences;
    }

    @Override
    public String format(String fieldText) {
        if (fieldText == null) {
            return null;
        }
        String result = fieldText;
        if (result.startsWith("/")) {
            result = result.substring(1);
        }

        return DOI.parse(result).flatMap(doiPreferences::getExternalURI)
                  .map(URI::toASCIIString)
                  .orElse(result);
    }
}
