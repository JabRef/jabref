package org.jabref.logic.importer.util;

import java.net.URI;
import java.util.Optional;

import org.jabref.logic.preferences.DOIPreferences;
import org.jabref.logic.preferences.ISBNPreferences;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.identifier.ARK;
import org.jabref.model.entry.identifier.ArXivIdentifier;
import org.jabref.model.entry.identifier.DOI;
import org.jabref.model.entry.identifier.ISBN;
import org.jabref.model.entry.identifier.Identifier;
import org.jabref.model.entry.identifier.MathSciNetId;

import org.jspecify.annotations.NonNull;

public class IdentifierParser {
    private final BibEntry entry;

    public IdentifierParser(@NonNull BibEntry entry) {
        this.entry = entry;
    }

    public Optional<? extends Identifier> parse(Field field) {
        String fieldValue = entry.getField(field).orElse("");

        if (StringUtil.isBlank(fieldValue)) {
            return Optional.empty();
        }

        if (StandardField.DOI == field) {
            return DOI.parse(fieldValue);
        } else if (StandardField.ISBN == field) {
            return ISBN.parse(fieldValue);
        } else if (StandardField.EPRINT == field) {
            return parseEprint(fieldValue);
        } else if (StandardField.MR_NUMBER == field) {
            return MathSciNetId.parse(fieldValue);
        }

        return Optional.empty();
    }

    // [impl->req~ux.identifier-links.selected-service~1]
    /// Builds the link the user gets for the identifier in the field, with the DOI and ISBN services set in the preferences.
    public Optional<URI> parseLink(Field field, DOIPreferences doiPreferences, ISBNPreferences isbnPreferences) {
        if (StandardField.DOI == field) {
            return parse(field).map(DOI.class::cast).flatMap(doiPreferences::getExternalURI);
        } else if (StandardField.ISBN == field) {
            return parse(field).map(ISBN.class::cast).flatMap(isbnPreferences::getExternalURI);
        }
        return parse(field).flatMap(Identifier::getExternalURI);
    }

    private Optional<? extends Identifier> parseEprint(String eprint) {
        Optional<String> eprintTypeOpt = entry.getField(StandardField.EPRINTTYPE);
        Optional<String> archivePrefixOpt = entry.getField(StandardField.ARCHIVEPREFIX);

        String eprintType = eprintTypeOpt.or(() -> archivePrefixOpt).orElse("");
        if ("arxiv".equalsIgnoreCase(eprintType)) {
            return ArXivIdentifier.parse(eprint);
        } else if ("ark".equalsIgnoreCase(eprintType)) {
            return ARK.parse(eprint);
        }

        return Optional.empty();
    }
}
