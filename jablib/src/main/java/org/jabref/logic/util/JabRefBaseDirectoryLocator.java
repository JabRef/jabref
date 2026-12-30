package org.jabref.logic.util;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import org.jabref.logic.os.OS;

/// Returns the base directory used for the packaged application.
/// Uses the `jpackage.app-path` system property when available.
public class JabRefBaseDirectoryLocator {

    private static Optional<Path> getMacAppBundle(Path path) {
        return Stream.iterate(path, Objects::nonNull, Path::getParent)
                     .filter(candidate -> {
                         Path fileName = candidate.getFileName();
                         return fileName != null && fileName.toString().endsWith(".app");
                     })
                     .findFirst();
    }

    public static Path getBaseDirectoryPath() {
        String appPath = System.getProperty("jpackage.app-path");

        Path cwdPath = Path.of("").toAbsolutePath().normalize();
        if (appPath == null) {
            // fallback: current working directory
            return cwdPath;
        }

        Path launcher = Path.of(appPath);
        if (OS.OS_X) {
            return getMacAppBundle(launcher).map(Path::getParent).orElse(cwdPath);
        }

        Path parent = launcher.getParent();
        return parent != null ? parent : cwdPath;
    }
}
