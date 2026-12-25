package org.jabref.logic.texparser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LatexCitationKeyBatchTest {
    @TempDir
    Path root;

    private Path write(String name) throws IOException {
        return Files.writeString(root.resolve(name), "\\cite{Old}\r\n");
    }

    @Test
    void previewsOnceAndSavesNestedFilesWithBackups() throws IOException {
        Path first = write("main.tex");
        Files.createDirectory(root.resolve("sections"));
        Path second = Files.writeString(root.resolve("sections/a.tex"), "\\cite{A, Old} % \\cite{Old}");
        Path ignored = Files.writeString(root.resolve("comment.tex"), "% \\cite{Old}");
        var batch = LatexCitationKeyBatch.create(root, List.of(first, second, first, ignored), "Old", "New");
        assertEquals(2, batch.previews().size());
        assertEquals("\\cite{Old}\r\n", Files.readString(first));
        batch.save();
        assertEquals("\\cite{New}\r\n", Files.readString(first));
        assertEquals("\\cite{A, New} % \\cite{Old}", Files.readString(second));
        assertEquals("% \\cite{Old}", Files.readString(ignored));
        assertEquals("\\cite{Old}\r\n", Files.readString(root.resolve("main.tex.sav")));
        assertEquals("\\cite{A, Old} % \\cite{Old}", Files.readString(root.resolve("sections/a.tex.sav")));
    }

    @Test
    void rejectsStalePreviewBeforeAnyWrite() throws IOException {
        Path first = write("a.tex");
        Path second = write("b.tex");
        var batch = LatexCitationKeyBatch.create(root, List.of(first, second), "Old", "New");
        Files.writeString(second, "external");
        assertThrows(IOException.class, batch::save);
        assertEquals("\\cite{Old}\r\n", Files.readString(first));
        assertEquals("external", Files.readString(second));
    }

    @Test
    void rejectsOutsideFile() throws IOException {
        Path inside = Files.createDirectory(root.resolve("sub"));
        Path outside = write("outside.tex");
        assertThrows(IOException.class, () -> LatexCitationKeyBatch.create(inside, List.of(outside), "Old", "New"));
    }

    @Test
    void restoresFirstFileAfterFailure() throws IOException {
        simulateFailure(false);
    }

    @Test
    void preservesExternalEditDuringRollback() throws IOException {
        simulateFailure(true);
    }

    private void simulateFailure(boolean externalEdit) throws IOException {
        Path first = write("a.tex");
        Path second = write("b.tex");
        var batch = LatexCitationKeyBatch.create(root, List.of(first, second), "Old", "New");
        var saver = new LatexCitationKeySaver() {
            @Override
            public void save(LatexCitationKeyPreview preview) throws IOException {
                if (Files.isSameFile(preview.file(), second)) {
                    if (externalEdit) {
                        Files.writeString(first, "external");
                    }
                    throw new IOException("Simulated failure");
                }
                super.save(preview);
            }
        };
        assertThrows(IOException.class, () -> batch.save(saver));
        assertEquals(externalEdit ? "external" : "\\cite{Old}\r\n", Files.readString(first));
        assertEquals("\\cite{Old}\r\n", Files.readString(second));
    }

    @Test
    void restoresCommittedWriteAndPreservesBothBackups() throws IOException {
        Path first = write("first.tex");
        Path second = write("second.tex");
        var batch = LatexCitationKeyBatch.create(root, List.of(first, second), "Old", "New");
        var saver = new LatexCitationKeySaver() {
            @Override
            public void save(LatexCitationKeyPreview preview) throws IOException {
                super.save(preview);
                if (Files.isSameFile(preview.file(), second)) {
                    throw new IOException("Failure after replacement");
                }
            }
        };
        IOException failure = assertThrows(IOException.class, () -> batch.save(saver));
        assertEquals("Failure after replacement", failure.getMessage());
        for (Path file : List.of(first, second)) {
            assertEquals("\\cite{Old}\r\n", Files.readString(file));
            assertEquals("\\cite{Old}\r\n", Files.readString(file.resolveSibling(file.getFileName() + ".sav")));
        }
    }

    @Test
    void leavesUnexpectedContentInFailedTargetUntouched() throws IOException {
        Path file = write("paper.tex");
        var batch = LatexCitationKeyBatch.create(root, List.of(file), "Old", "New");
        var saver = new LatexCitationKeySaver() {
            @Override
            public void save(LatexCitationKeyPreview preview) throws IOException {
                Files.writeString(file, "external edit");
                throw new IOException("Concurrent edit");
            }
        };
        IOException failure = assertThrows(IOException.class, () -> batch.save(saver));
        assertEquals("external edit", Files.readString(file));
        assertEquals(1, failure.getCause().getSuppressed().length);
    }
}
