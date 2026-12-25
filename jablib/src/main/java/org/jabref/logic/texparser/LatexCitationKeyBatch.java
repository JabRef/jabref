package org.jabref.logic.texparser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/// One snapshot of the files found in the LaTeX citations tab.
public final class LatexCitationKeyBatch {
    private final Path root;
    private final List<LatexCitationKeyPreview> previews;

    private LatexCitationKeyBatch(Path root, List<LatexCitationKeyPreview> previews) {
        this.root = root;
        this.previews = List.copyOf(previews);
    }

    public static LatexCitationKeyBatch create(Path directory, Collection<Path> paths,
                                               String oldKey, String newKey) throws IOException {
        Path root = directory.toRealPath();
        var files = new TreeSet<Path>();
        for (Path path : paths) {
            files.add(checkedPath(root, path));
        }
        var previews = new ArrayList<LatexCitationKeyPreview>();
        for (Path file : files) {
            var preview = LatexCitationKeyPreview.create(file, oldKey, newKey);
            if (preview.hasChanges()) {
                previews.add(preview);
            }
        }
        return new LatexCitationKeyBatch(root, previews);
    }

    private static Path checkedPath(Path root, Path path) throws IOException {
        Path file = path.toRealPath();
        if (Files.isSymbolicLink(path) || !file.startsWith(root)
                || !Files.isRegularFile(file) || !file.getFileName().toString().endsWith(".tex")
                || !Files.isWritable(file)) {
            throw new IOException("Invalid LaTeX target: " + path);
        }
        return file;
    }

    public List<LatexCitationKeyPreview> previews() {
        return previews;
    }

    private void verify(Path file, String expected) throws IOException {
        if (!checkedPath(root, file).equals(file) || !Files.readString(file).equals(expected)) {
            throw new IOException("File changed since preview: " + file);
        }
    }

    /// Restore without running the normal writer again, which would replace the original .sav file.
    private void restore(LatexCitationKeyPreview preview) throws IOException {
        Path file = preview.file();
        if (!checkedPath(root, file).equals(file)) {
            throw new IOException("LaTeX target changed: " + file);
        }
        String current = Files.readString(file);
        if (current.equals(preview.originalContent())) {
            return;
        }
        if (!current.equals(preview.updatedContent())) {
            throw new IOException("External change during rollback: " + file);
        }

        Path temporary = Files.createTempFile(file.getParent(), ".jabref-restore-", ".tmp");
        try {
            Files.copy(file, temporary, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            Files.writeString(temporary, preview.originalContent());
            verify(file, preview.updatedContent());
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public void save() throws IOException {
        save(new LatexCitationKeySaver());
    }

    void save(LatexCitationKeySaver saver) throws IOException {
        for (var preview : previews) {
            verify(preview.file(), preview.originalContent());
        }
        var attempted = new ArrayList<LatexCitationKeyPreview>();
        try {
            for (var preview : previews) {
                verify(preview.file(), preview.originalContent());
                attempted.add(preview);
                saver.save(preview);
            }
        } catch (IOException | RuntimeException failure) {
            var conflicts = new ArrayList<Path>();
            for (var preview : attempted.reversed()) {
                try {
                    restore(preview);
                } catch (IOException | RuntimeException restoreFailure) {
                    conflicts.add(preview.file());
                    failure.addSuppressed(restoreFailure);
                }
            }
            if (!conflicts.isEmpty()) {
                throw new IOException("Could not restore these files. Check their backups: " + conflicts, failure);
            }
            throw failure;
        }
    }
}
