package org.jabref.logic.util;

import java.nio.file.Path;
import java.util.Optional;

import org.jabref.logic.os.OS;

/// Returns the base directory used for the packaged application.
/// Uses the `jpackage.app-path` system property when available.
public class JabRefBaseDirectoryLocator {

    private static Optional<Path> getMacAppBundle(Path path) {
        for (Path current = path; current != null; current = current.getParent()) {
            Path fileName = current.getFileName();

            if (fileName != null && fileName.toString().endsWith(".app")) {
                return Optional.of(current);
            }
        }

        return Optional.empty();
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
