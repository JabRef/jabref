package org.jabref.model.entry.identifier;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.jabref.architecture.AllowedToUseLogic;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.entry.field.Field;

/// All implementing classes should additionally offer
///
///
/// - `public static Optional&lt;Class> parse(String value)`
/// - `public static boolean isValid(String value)`
///
@AllowedToUseLogic("Uses StringUtil temporarily")
public interface Identifier {

    /// Returns the identifier as String
    ///
    /// @return the identifier as String
    String asString();

    Field getDefaultField();

    Optional<URI> getExternalURI();

    /// Appends the identifier to the path of the base, keeping its user info, port and path (e.g., `https://resolver.example.org:8443/resolve/`).
    static URI appendToBase(URI base, String identifier) throws URISyntaxException {
        String basePath = Optional.ofNullable(base.getPath())
                                  .map(path -> path.endsWith("/") ? path.substring(0, path.length() - 1) : path)
                                  .orElse("");
        return new URI(base.getScheme(), base.getUserInfo(), base.getHost(), base.getPort(), basePath + "/" + identifier, null, null);
    }

    /// @implNote Should be consistent with [org.jabref.logic.importer.WebFetchers#getIdBasedFetcherFoIdentifier(Identifier, ImportFormatPreferences)
    static Optional<Identifier> from(String identifier) {
        if (StringUtil.isBlank(identifier)) {
            return Optional.empty();
        }
        String trimmedIdentifier = identifier.trim();
        return Stream.<Supplier<Optional<? extends Identifier>>>of(
                             () -> DOI.findInText(trimmedIdentifier),
                             () -> ArXivIdentifier.findInText(trimmedIdentifier),
                             () -> ISBN.parse(trimmedIdentifier),
                             () -> SSRN.parse(trimmedIdentifier),
                             () -> RFC.parse(trimmedIdentifier),
                             () -> IacrEprint.parse(trimmedIdentifier),
                             () -> SWHID.parse(trimmedIdentifier)

                     )
                     .map(Supplier::get)
                     .filter(Optional::isPresent)
                     .map(Optional::get)
                     .map(id -> (Identifier) id)
                     .findFirst();
    }
}
