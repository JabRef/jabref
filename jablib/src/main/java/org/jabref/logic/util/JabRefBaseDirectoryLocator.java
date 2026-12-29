package org.jabref.logic.util;

import java.nio.file.Path;
import java.util.Optional;

import org.jabref.logic.os.OS;

/// Returns the base directory used for the packaged application.
/// Uses the `jpackage.app-path` system property when available.
public class JabRefBaseDirectoryLocator {

    private static Optional<Path> getMacAppBundle(Path path) {
        while (path != null) {
            Path fileName = path.getFileName();

            if (fileName != null && fileName.toString().endsWith(".app")) {
                return Optional.of(path);
            }

            path = path.getParent();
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
        Optional<Path> application = OS.OS_X ? getMacAppBundle(launcher) : Optional.of(launcher);
        return application.map(Path::getParent).orElse(cwdPath);
    }
}
