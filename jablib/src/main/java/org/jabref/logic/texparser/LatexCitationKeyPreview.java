package org.jabref.logic.texparser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public record LatexCitationKeyPreview(
        Path file,
        String originalContent,
        String updatedContent) {

    public static LatexCitationKeyPreview create(
            Path file,
            String oldKey,
            String newKey) throws IOException {

        String originalContent = Files.readString(
                file, StandardCharsets.UTF_8);

        LatexCitationKeyUpdater updater =
                new LatexCitationKeyUpdater();

        String updatedContent = updater.updateCitationKey(
                originalContent, oldKey, newKey);

        return new LatexCitationKeyPreview(
                file, originalContent, updatedContent);
    }

    public boolean hasChanges() {
        return !originalContent.equals(updatedContent);
    }
}
