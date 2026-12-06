package org.jabref.benchmarks;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.jabref.logic.bibtex.comparator.BibDatabaseDiff;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypeBuilder;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.UnknownEntryType;

import org.jspecify.annotations.NullMarked;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

@NullMarked
@State(Scope.Thread)
@BenchmarkMode(Mode.SingleShotTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 1)
@Measurement(iterations = 3)
@Fork(1)
public class BibDatabaseDiffBenchmark {
    @Param({"1000", "3000"})
    public int entryCount;

    @Param({"false", "true"})
    public boolean unrelated;

    private final BibEntryTypesManager entryTypesManager = new BibEntryTypesManager();
    private BibDatabaseContext originalDatabase = new BibDatabaseContext();
    private BibDatabaseContext changedDatabase = new BibDatabaseContext();

    @Setup
    public void setup() {
        EntryType type = new UnknownEntryType("measurement");
        entryTypesManager.addCustomOrModifiedType(
                new BibEntryTypeBuilder().withType(type).withRequiredFields(StandardField.NUMBER).build(), BibDatabaseMode.BIBLATEX);
        List<BibEntry> originalEntries = new ArrayList<>(entryCount);
        List<BibEntry> changedEntries = new ArrayList<>(entryCount);
        for (int i = 0; i < entryCount; i++) {
            originalEntries.add(new BibEntry(type)
                    .withField(StandardField.NUMBER, (unrelated ? "AAAAAAAA-" : "L-") + i)
                    .withField(StandardField.TITLE, "Original %06d".formatted(i))
                    .withField(StandardField.NOTE, "left"));
            changedEntries.add(new BibEntry(type)
                    .withField(StandardField.NUMBER, (unrelated ? "ZZZZZZZZ-" : "L-") + i)
                    .withField(StandardField.TITLE, "Changed %06d".formatted(entryCount - 1 - i))
                    .withField(StandardField.NOTE, "right"));
        }
        originalDatabase = new BibDatabaseContext(new BibDatabase(originalEntries));
        changedDatabase = new BibDatabaseContext(new BibDatabase(changedEntries));
    }

    @Benchmark
    public BibDatabaseDiff compare() {
        return BibDatabaseDiff.compare(originalDatabase, changedDatabase, entryTypesManager);
    }
}
