package org.jabref.benchmarks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.jabref.logic.util.io.AutoLinkPreferences;
import org.jabref.logic.util.io.FileFinder;
import org.jabref.logic.util.io.FileFinders;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.StandardField;

import org.apache.commons.io.FileUtils;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.infra.Blackhole;

@NullMarked
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class RegExpFileSearchBenchmark {
    private static final int ENTRY_COUNT = 32;
    private static final List<String> EXTENSIONS = List.of("pdf");

    @Param({"0", "1", "8"})
    public int stringDepth;

    @Param({"256", "1000"})
    public int stringCount;

    private @Nullable Path rootDirectory;
    private List<Path> directories = List.of();
    private List<BibEntry> entries = List.of();
    // JMH calls setup before any benchmark.
    @SuppressWarnings("NullAway.Init")
    private FileFinder fileFinder;
    @SuppressWarnings("NullAway.Init")
    private FileFinder dateFileFinder;

    @Setup
    public void setup() throws IOException {
        Path root = Files.createTempDirectory("jabref-benchmark-file-search");
        rootDirectory = root;
        directories = List.of(root);
        BibDatabase database = new BibDatabase();
        for (int i = 0; i < stringCount - ENTRY_COUNT * stringDepth; i++) {
            database.addString(new BibtexString("unused" + i, "Filler " + i));
        }

        List<BibEntry> searchEntries = new ArrayList<>(ENTRY_COUNT);
        for (int i = 0; i < ENTRY_COUNT; i += 2) {
            Path subdirectory = Files.createDirectory(root.resolve("dir" + i / 2));
            for (int j = 0; j < 8; j++) {
                Files.createFile(subdirectory.resolve("unrelated" + j + ".pdf"));
            }
            searchEntries.add(createEntry(i, subdirectory, database));
            searchEntries.add(createEntry(i + 1, subdirectory, database));
        }
        entries = searchEntries;
        AutoLinkPreferences preferences = new AutoLinkPreferences(
                AutoLinkPreferences.CitationKeyDependency.REGEX, "**/[journal]\\\\.[extension]", true, ',');
        fileFinder = FileFinders.constructFromConfiguration(preferences, database);
        AutoLinkPreferences datePreferences = new AutoLinkPreferences(
                AutoLinkPreferences.CitationKeyDependency.REGEX, "**/[journal]_[date]\\\\.[extension]", true, ',');
        dateFileFinder = FileFinders.constructFromConfiguration(datePreferences, database);
        for (BibEntry entry : entries) {
            if (fileFinder.findAssociatedFiles(entry, directories, EXTENSIONS).size() != 1) {
                throw new IOException("Expected one matching PDF for " + entry);
            }
            if (!dateFileFinder.findAssociatedFiles(entry, directories, EXTENSIONS).isEmpty()) {
                throw new IOException("Expected no date-specific PDF for " + entry);
            }
        }
    }

    private BibEntry createEntry(int index, Path directory, BibDatabase database) throws IOException {
        String venue = "Venue " + index;
        Files.createFile(directory.resolve(venue + ".pdf"));
        String journal = venue;
        for (int level = stringDepth - 1; level >= 0; level--) {
            String label = "venue" + index + "level" + level;
            database.addString(new BibtexString(label, journal));
            journal = "#" + label + "#";
        }
        return new BibEntry()
                .withField(StandardField.JOURNAL, journal)
                .withField(StandardField.DATE, "2024-07-14");
    }

    @Benchmark
    @OperationsPerInvocation(ENTRY_COUNT)
    public void findAssociatedFiles(Blackhole blackhole) throws IOException {
        for (BibEntry entry : entries) {
            blackhole.consume(fileFinder.findAssociatedFiles(entry, directories, EXTENSIONS));
        }
    }

    @Benchmark
    @OperationsPerInvocation(ENTRY_COUNT)
    public void findAssociatedFilesWithDateMiss(Blackhole blackhole) throws IOException {
        for (BibEntry entry : entries) {
            blackhole.consume(dateFileFinder.findAssociatedFiles(entry, directories, EXTENSIONS));
        }
    }

    @TearDown
    public void tearDown() throws IOException {
        if (rootDirectory != null) {
            FileUtils.deleteDirectory(rootDirectory.toFile());
        }
    }
}
