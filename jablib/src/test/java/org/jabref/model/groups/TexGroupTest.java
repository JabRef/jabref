package org.jabref.model.groups;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.jabref.architecture.AllowedToUseLogic;
import org.jabref.logic.auxparser.AuxParser;
import org.jabref.logic.auxparser.AuxParserResult;
import org.jabref.logic.auxparser.DefaultAuxParser;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.util.DummyFileUpdateMonitor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@AllowedToUseLogic("because class under test relies on logic classes")
class TexGroupTest {

    private MetaData metaData;

    @BeforeEach
    void setUp() {
        metaData = new MetaData();
    }

    @Test
    void containsReturnsTrueForEntryInAux() throws URISyntaxException {
        Path auxFile = Path.of(TexGroupTest.class.getResource("paper.aux").toURI());
        TexGroup group = new TexGroup("paper", GroupHierarchyType.INDEPENDENT, auxFile, new DefaultAuxParser(new BibDatabase()), new DummyFileUpdateMonitor(), metaData, "userandHost");
        BibEntry inAux = new BibEntry();
        inAux.setCitationKey("Darwin1888");

        assertTrue(group.contains(inAux));
    }

    @Test
    void containsReturnsTrueForEntryNotInAux() throws URISyntaxException {
        Path auxFile = Path.of(TexGroupTest.class.getResource("paper.aux").toURI());
        TexGroup group = new TexGroup("paper", GroupHierarchyType.INDEPENDENT, auxFile, new DefaultAuxParser(new BibDatabase()), new DummyFileUpdateMonitor(), metaData, "userandHost");
        BibEntry notInAux = new BibEntry();
        notInAux.setCitationKey("NotInAux2017");

        assertFalse(group.contains(notInAux));
    }

    @Test
    void containsCopesWithFileUpdateWhileMatching() throws URISyntaxException {
        Path auxFile = Path.of(TexGroupTest.class.getResource("paper.aux").toURI());
        TexGroup group = new TexGroup("paper", GroupHierarchyType.INDEPENDENT, auxFile, new DefaultAuxParser(new BibDatabase()), new DummyFileUpdateMonitor(), metaData, "userandHost");
        // Stands in for the file monitor thread, which can reset the parsed keys at this point
        BibEntry inAux = new BibEntry() {
            @Override
            public Optional<String> getCitationKey() {
                group.fileUpdated();
                return Optional.of("Darwin1888");
            }
        };

        assertTrue(group.contains(inAux));
    }

    @Test
    void fileUpdateWhileParsingDiscardsOutdatedKeys() throws InterruptedException {
        AtomicReference<TexGroup> group = new AtomicReference<>();
        Thread fileMonitor = new Thread(() -> group.get().fileUpdated());
        AuxParser auxParser = _ -> {
            AuxParserResult result = new AuxParserResult(new BibDatabase());
            if (fileMonitor.getState() == Thread.State.NEW) {
                result.getUniqueKeys().add("Outdated");
                fileMonitor.start();
                try {
                    // Gives the update the chance to run during parsing. It may also wait until parsing is done.
                    fileMonitor.join(Duration.ofMillis(500));
                } catch (InterruptedException _) {
                    Thread.currentThread().interrupt();
                }
            } else {
                result.getUniqueKeys().add("Current");
            }
            return result;
        };
        group.set(new TexGroup("paper", GroupHierarchyType.INDEPENDENT, Path.of("paper.aux"), auxParser, new DummyFileUpdateMonitor(), metaData, "userandHost"));
        BibEntry current = new BibEntry().withCitationKey("Current");

        assertFalse(group.get().contains(current));
        fileMonitor.join();
        assertTrue(group.get().contains(current));
    }

    @Test
    void getFilePathReturnsRelativePath() throws URISyntaxException {
        Path auxFile = Path.of(TexGroupTest.class.getResource("paper.aux").toURI());
        String user = "Darwin";
        metaData.setLatexFileDirectory(user, auxFile.getParent().toString());
        TexGroup group = new TexGroup("paper", GroupHierarchyType.INDEPENDENT, auxFile, new DefaultAuxParser(new BibDatabase()), new DummyFileUpdateMonitor(), metaData, user);

        assertEquals("paper.aux", group.getFilePath().toString());
    }
}
