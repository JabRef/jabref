package org.jabref.logic.biblog;

import java.nio.file.Path;
import java.util.Optional;

import org.jabref.model.metadata.MetaData;

/// Resolves custom or default .blg path for this library.
///
/// Priority:
///
/// 1. User-defined path from MetaData
/// 2. Default: same name as .bib file with .blg extension
public class BibLogPathResolver {

    public static Optional<Path> resolve(MetaData metaData, Optional<Path> databasePath, String user) {
        return metaData.getBlgFilePath(user)
                       .or(() -> databasePath.map(path ->
                               path.resolveSibling(
                                       path.getFileName().toString().replaceFirst("\\.bib$", ".blg")
                               )
                       ));
    }
}
