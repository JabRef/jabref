package org.jabref.logic.texparser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LatexCitationKeySaverTest {

    @TempDir
    Path tempDirectory;

    private final LatexCitationKeySaver saver =
            new LatexCitationKeySaver();

    @Test
    void savesUpdatedCitation() throws IOException {
        Path file = tempDirectory.resolve("test.tex");
        Files.writeString(file, "\\cite{Old}");

        var preview = LatexCitationKeyPreview.create(
                file, "Old", "New");

        saver.save(preview);

        assertEquals("\\cite{New}", Files.readString(file));
    }

    @Test
    void preventsOverwritingExternalChanges() throws IOException {
        Path file = tempDirectory.resolve("test.tex");
        Files.writeString(file, "\\cite{Old}");

        var preview = LatexCitationKeyPreview.create(
                file, "Old", "New");

        Files.writeString(file, "External modification");

        assertThrows(IOException.class, () -> saver.save(preview));

        assertEquals("External modification", Files.readString(file));
    }

    @Test
    void preservesUnchangedFile() throws IOException {
        Path file = tempDirectory.resolve("test.tex");
        Files.writeString(file, "\\cite{Other}");

        var preview = LatexCitationKeyPreview.create(
                file, "Old", "New");

        saver.save(preview);

        assertEquals("\\cite{Other}", Files.readString(file));
    }

    @Test
    void preservesDocumentFormatting() throws IOException {
        Path file = tempDirectory.resolve("test.tex");

        Files.writeString(file, "\\cite{Old}\r\n% Comment\r\n");

        var preview = LatexCitationKeyPreview.create(
                file, "Old", "New");

        saver.save(preview);

        assertEquals("\\cite{New}\r\n% Comment\r\n",
                Files.readString(file));
    }
}
