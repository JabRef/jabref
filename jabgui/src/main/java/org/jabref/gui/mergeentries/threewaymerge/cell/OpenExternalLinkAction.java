package org.jabref.gui.mergeentries.threewaymerge.cell;

import java.io.IOException;
import java.net.URI;

import org.jabref.gui.actions.SimpleCommand;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.logic.preferences.DOIPreferences;
import org.jabref.model.entry.identifier.DOI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// A command for opening DOIs and URLs. This was created primarily for simplifying [FieldValueCell].
public class OpenExternalLinkAction extends SimpleCommand {
    private final Logger LOGGER = LoggerFactory.getLogger(OpenExternalLinkAction.class);

    private final DOIPreferences doiPreferences;
    private final NativeDesktop nativeDesktop;

    private final String urlOrDoi;

    public OpenExternalLinkAction(String urlOrDoi, DOIPreferences doiPreferences, NativeDesktop nativeDesktop) {
        this.doiPreferences = doiPreferences;
        this.nativeDesktop = nativeDesktop;
        this.urlOrDoi = urlOrDoi;
    }

    @Override
    public void execute() {
        try {
            String link = DOI.parse(urlOrDoi)
                             .flatMap(doiPreferences::getExternalURI)
                             .map(URI::toASCIIString)
                             .orElse(urlOrDoi);
            nativeDesktop.openBrowser(link);
        } catch (IOException e) {
            LOGGER.warn("Cannot open the given external link '{}'", urlOrDoi, e);
        }
    }
}
