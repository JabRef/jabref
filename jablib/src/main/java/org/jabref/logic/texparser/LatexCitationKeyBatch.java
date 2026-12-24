package org.jabref.logic.texparser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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

    public void save() throws IOException {
        save(new LatexCitationKeySaver());
    }

    void save(LatexCitationKeySaver saver) throws IOException {
        for (var preview : previews) {
            verify(preview.file(), preview.originalContent());
        }
        var saved = new ArrayList<LatexCitationKeyPreview>();
        try {
            for (var preview : previews) {
                verify(preview.file(), preview.originalContent());
                saver.save(preview);
                saved.add(preview);
            }
        } catch (IOException | RuntimeException failure) {
            var conflicts = new ArrayList<Path>();
            for (var preview : saved.reversed()) {
                try {
                    verify(preview.file(), preview.updatedContent());
                    saver.save(new LatexCitationKeyPreview(preview.file(),
                            preview.updatedContent(), preview.originalContent()));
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
