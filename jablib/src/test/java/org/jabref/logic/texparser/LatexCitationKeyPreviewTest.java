package org.jabref.logic.texparser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LatexCitationKeyPreviewTest {

    @TempDir
    Path tempDirectory;

    @Test
    void generatesPreview() throws IOException {
        Path file = tempDirectory.resolve("test.tex");
        Files.writeString(file, "\\cite{Old}");

        var preview = LatexCitationKeyPreview.create(
                file, "Old", "New");

        assertEquals("\\cite{New}", preview.updatedContent());
        assertTrue(preview.hasChanges());
    }

    @Test
    void preservesOriginalFile() throws IOException {
        Path file = tempDirectory.resolve("test.tex");
        Files.writeString(file, "\\cite{Old}");

        LatexCitationKeyPreview.create(file, "Old", "New");

        assertEquals("\\cite{Old}", Files.readString(file));
    }

    @Test
    void detectsNoChanges() throws IOException {
        Path file = tempDirectory.resolve("test.tex");
        Files.writeString(file, "\\cite{Other}");

        var preview = LatexCitationKeyPreview.create(
                file, "Old", "New");

        assertFalse(preview.hasChanges());
    }

    @Test
    void rejectsMissingFile() {
        Path file = tempDirectory.resolve("missing.tex");

        assertThrows(IOException.class,
                () -> LatexCitationKeyPreview.create(
                        file, "Old", "New"));
    }
}
