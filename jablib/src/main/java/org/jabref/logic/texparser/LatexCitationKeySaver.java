package org.jabref.logic.texparser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.jabref.logic.exporter.AtomicFileWriter;
import org.jabref.logic.util.io.FileSnapshot;

public class LatexCitationKeySaver {

    public void save(LatexCitationKeyPreview preview) throws IOException {
        if (!preview.hasChanges()) {
            return;
        }

        var file = preview.file();
        var snapshot = FileSnapshot.read(file);

        String currentContent = Files.readString(
                file, StandardCharsets.UTF_8);

        if (!currentContent.equals(preview.originalContent())) {
            throw new IOException(
                    "The LaTeX file has changed since the preview was created.");
        }

        try (var writer = new AtomicFileWriter(
                file, StandardCharsets.UTF_8, true, snapshot)) {
            try {
                writer.write(preview.updatedContent());
                writer.flush();

                if (writer.hasEncodingProblems()) {
                    throw new IOException("Unable to encode LaTeX content.");
                }
            } catch (IOException | RuntimeException exception) {
                writer.abort();
                throw exception;
            }
        }
    }
}
