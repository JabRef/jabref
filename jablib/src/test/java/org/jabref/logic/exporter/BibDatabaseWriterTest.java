package org.jabref.logic.exporter;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import javafx.beans.property.SimpleObjectProperty;

import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.citationkeypattern.AbstractCitationKeyPatterns;
import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.logic.citationkeypattern.DatabaseCitationKeyPatterns;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.cleanup.FieldFormatterCleanup;
import org.jabref.logic.cleanup.FieldFormatterCleanupActions;
import org.jabref.logic.formatter.casechanger.LowerCaseFormatter;
import org.jabref.logic.formatter.casechanger.TitleCaseFormatter;
import org.jabref.logic.formatter.casechanger.UpperCaseFormatter;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.Importer;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.importer.fileformat.BibtexImporter;
import org.jabref.logic.importer.fileformat.BibtexParser;
import org.jabref.logic.importer.util.MetaDataParser;
import org.jabref.logic.lint.JabFixMode;
import org.jabref.logic.lint.rule.Finding;
import org.jabref.logic.lint.rules.EntryBracketsRule;
import org.jabref.logic.os.OS;
import org.jabref.logic.protectedterms.ProtectedTermsList;
import org.jabref.logic.protectedterms.ProtectedTermsLoader;
import org.jabref.logic.protectedterms.ProtectedTermsPreferences;
import org.jabref.model.FieldChange;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryType;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.BibField;
import org.jabref.model.entry.field.FieldPriority;
import org.jabref.model.entry.field.FieldProperty;
import org.jabref.model.entry.field.OrFields;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.entry.types.UnknownEntryType;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.LintSettings;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.metadata.RuleMode;
import org.jabref.model.metadata.RuleSelector;
import org.jabref.model.metadata.RuleSettings;
import org.jabref.model.metadata.SaveOrder;
import org.jabref.model.util.DummyFileUpdateMonitor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/// Tests for reading can be found at [org.jabref.logic.importer.fileformat.BibtexImporterTest]
@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("exporter")
@ResourceLock("Localization.lang")
class BibDatabaseWriterTest {

    private static final String IN_PARENTHESES = """
            @Article( key,
                title = {A title}
            )
            """;

    private BibDatabaseWriter databaseWriter;
    private BibDatabase database;
    private MetaData metaData;
    private BibDatabaseContext bibtexContext;
    private ImportFormatPreferences importFormatPreferences;
    private SelfContainedSaveConfiguration saveConfiguration;
    private FieldPreferences fieldPreferences;
    private CitationKeyPatternPreferences citationKeyPatternPreferences;
    private BibEntryTypesManager entryTypesManager;
    private StringWriter stringWriter;
    private BibWriter bibWriter;

    @BeforeEach
    void setUp() {
        fieldPreferences = new FieldPreferences(true, List.of(), List.of());
        saveConfiguration = new SelfContainedSaveConfiguration(SaveOrder.getDefaultSaveOrder(), false, BibDatabaseWriter.SaveType.WITH_JABREF_META_DATA, false);
        citationKeyPatternPreferences = mock(CitationKeyPatternPreferences.class, Answers.RETURNS_DEEP_STUBS);
        entryTypesManager = new BibEntryTypesManager();
        stringWriter = new StringWriter();
        bibWriter = new BibWriter(stringWriter, OS.NEWLINE);
        initializeDatabaseWriter();
        database = new BibDatabase();
        metaData = new MetaData();
        bibtexContext = new BibDatabaseContext(database, metaData);
        importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(importFormatPreferences.fieldPreferences()).thenReturn(fieldPreferences);
    }

    private void initializeDatabaseWriter() {
        databaseWriter = new BibDatabaseWriter(
                bibWriter,
                saveConfiguration,
                fieldPreferences,
                citationKeyPatternPreferences,
                entryTypesManager);
    }

    @Test
    void writeWithNullContextThrowsException() {
        assertThrows(NullPointerException.class, () -> databaseWriter.writePartOfDatabase(null, List.of()));
    }

    @Test
    void writeWithNullEntriesThrowsException() {
        assertThrows(NullPointerException.class, () -> databaseWriter.writePartOfDatabase(bibtexContext, null));
    }

    @Test
    void writeEncodingUsAsciiWhenSetInPreferencesAndHeader() throws IOException {
        metaData.setEncoding(StandardCharsets.US_ASCII);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("% Encoding: US-ASCII" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeEncodingWindows1252WhenSetInPreferencesAndHeader() throws IOException {
        metaData.setEncoding(Charset.forName("windows-1252"));

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("% Encoding: windows-1252" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writePreamble() throws IOException {
        database.setPreamble("Test preamble");

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Preamble{Test preamble}" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writePreambleAndEncoding() throws IOException {
        metaData.setEncoding(StandardCharsets.US_ASCII);
        database.setPreamble("Test preamble");

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("% Encoding: US-ASCII" + OS.NEWLINE + OS.NEWLINE +
                "@Preamble{Test preamble}" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeEntry() throws IOException {
        BibEntry entry = new BibEntry();
        entry.setType(StandardEntryType.Article);
        database.insertEntry(entry);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of(entry));

        assertEquals("@Article{," + OS.NEWLINE + "}"
                        + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeEntryWithDuplicateKeywords() throws IOException {
        BibEntry entry = new BibEntry();
        entry.setType(StandardEntryType.Article);
        entry.setField(StandardField.KEYWORDS, "asdf,asdf,asdf");
        database.insertEntry(entry);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of(entry));

        assertEquals("@Article{," + OS.NEWLINE
                        + "  keywords = {asdf,asdf,asdf}," + OS.NEWLINE
                        + "}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void putKeyWordsRemovesDuplicateKeywordsIsVisibleDuringWrite() throws IOException {
        BibEntry entry = new BibEntry(StandardEntryType.Article);
        entry.putKeywords(List.of("asdf", "asdf", "asdf"), ',');

        database.insertEntry(entry);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of(entry));

        assertEquals("@Article{," + OS.NEWLINE
                        + "  keywords = {asdf}," + OS.NEWLINE
                        + "}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeEncodingAndEntry() throws IOException {
        BibEntry entry = new BibEntry();
        entry.setType(StandardEntryType.Article);
        database.insertEntry(entry);
        metaData.setEncoding(StandardCharsets.US_ASCII);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of(entry));

        assertEquals(
                "% Encoding: US-ASCII" + OS.NEWLINE + OS.NEWLINE +
                        "@Article{," + OS.NEWLINE + "}"
                        + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeEpilogue() throws IOException {
        database.setEpilog("Test epilog");

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("Test epilog" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeEpilogueAndEncoding() throws IOException {
        database.setEpilog("Test epilog");
        metaData.setEncoding(StandardCharsets.US_ASCII);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("% Encoding: US-ASCII" + OS.NEWLINE + OS.NEWLINE +
                "Test epilog" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void utf8EncodingWrittenIfExplicitlyDefined() throws IOException {
        metaData.setEncoding(StandardCharsets.UTF_8);
        metaData.setEncodingExplicitlySupplied(true);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("% Encoding: UTF-8" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void utf8EncodingNotWrittenIfNotExplicitlyDefined() throws IOException {
        metaData.setEncoding(StandardCharsets.UTF_8);
        metaData.setEncodingExplicitlySupplied(false);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("", stringWriter.toString());
    }

    @Test
    void writeMetadata() throws IOException {
        DatabaseCitationKeyPatterns bibtexKeyPattern = new DatabaseCitationKeyPatterns(mock(GlobalCitationKeyPatterns.class));
        bibtexKeyPattern.setDefaultValue("test");
        metaData.setCiteKeyPattern(bibtexKeyPattern);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: keypatterndefault:test;}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeMetadataAndEncoding() throws IOException {
        DatabaseCitationKeyPatterns bibtexKeyPattern = new DatabaseCitationKeyPatterns(mock(GlobalCitationKeyPatterns.class));
        bibtexKeyPattern.setDefaultValue("test");
        metaData.setCiteKeyPattern(bibtexKeyPattern);
        metaData.setEncoding(StandardCharsets.US_ASCII);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("% Encoding: US-ASCII" + OS.NEWLINE + OS.NEWLINE
                +
                "@Comment{jabref-meta: keypatterndefault:test;}" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeGroups() throws IOException {
        GroupTreeNode groupRoot = GroupTreeNode.fromGroup(new AllEntriesGroup(""));
        groupRoot.addSubgroup(new ExplicitGroup("test", GroupHierarchyType.INCLUDING, ','));
        metaData.setGroups(groupRoot);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        // @formatter:off
        assertEquals("@Comment{jabref-meta: grouping:" + OS.NEWLINE
                + "0 AllEntriesGroup:;" + OS.NEWLINE
                + "1 StaticGroup:test\\;2\\;1\\;\\;\\;\\;;" + OS.NEWLINE
                + "}" + OS.NEWLINE, stringWriter.toString());
        // @formatter:on
    }

    @Test
    void writeGroupsAndEncoding() throws IOException {
        GroupTreeNode groupRoot = GroupTreeNode.fromGroup(new AllEntriesGroup(""));
        groupRoot.addChild(GroupTreeNode.fromGroup(new ExplicitGroup("test", GroupHierarchyType.INCLUDING, ',')));
        metaData.setGroups(groupRoot);
        metaData.setEncoding(StandardCharsets.US_ASCII);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        // @formatter:off
        assertEquals(
                "% Encoding: US-ASCII" + OS.NEWLINE +
                        OS.NEWLINE
                        + "@Comment{jabref-meta: grouping:" + OS.NEWLINE
                        + "0 AllEntriesGroup:;" + OS.NEWLINE
                        + "1 StaticGroup:test\\;2\\;1\\;\\;\\;\\;;" + OS.NEWLINE
                        + "}" + OS.NEWLINE, stringWriter.toString());
        // @formatter:on
    }

    @Test
    void writeString() throws IOException {
        database.addString(new BibtexString("name", "content"));

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@String{name = {content}}" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeStringWithQuotes() throws IOException {
        String parsedSerialization = "@String{name = \"content\"}";
        BibtexString bibtexString = new BibtexString("name", "content", parsedSerialization);
        database.addString(bibtexString);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals(parsedSerialization + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeStringAndEncoding() throws IOException {
        metaData.setEncoding(StandardCharsets.US_ASCII);
        database.addString(new BibtexString("name", "content"));

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("% Encoding: US-ASCII" + OS.NEWLINE + OS.NEWLINE +
                "@String{name = {content}}" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void doNotWriteUtf8StringAndEncoding() throws IOException {
        database.addString(new BibtexString("name", "content"));

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@String{name = {content}}" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeEntryWithCustomizedTypeAlsoWritesTypeDeclaration() throws IOException {
        EntryType customizedType = new UnknownEntryType("customizedType");
        BibEntryType customizedBibType = new BibEntryType(
                customizedType,
                Arrays.asList(
                        new BibField(StandardField.TITLE, FieldPriority.IMPORTANT),
                        new BibField(StandardField.AUTHOR, FieldPriority.IMPORTANT),
                        new BibField(StandardField.DATE, FieldPriority.IMPORTANT),
                        new BibField(StandardField.YEAR, FieldPriority.IMPORTANT),
                        new BibField(StandardField.MONTH, FieldPriority.IMPORTANT),
                        new BibField(StandardField.PUBLISHER, FieldPriority.IMPORTANT)),
                Arrays.asList(
                        new OrFields(StandardField.TITLE),
                        new OrFields(StandardField.AUTHOR),
                        new OrFields(StandardField.DATE)));
        entryTypesManager.addCustomOrModifiedType(customizedBibType, BibDatabaseMode.BIBTEX);
        BibEntry entry = new BibEntry(customizedType).withCitationKey("key");
        // needed to get a proper serialization
        entry.setChanged(true);
        database.insertEntry(entry);
        bibtexContext.setMode(BibDatabaseMode.BIBTEX);

        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("@Customizedtype{key," + OS.NEWLINE + "}" + OS.NEWLINE + OS.NEWLINE
                        + "@Comment{jabref-meta: databaseType:bibtex;}"
                        + OS.NEWLINE + OS.NEWLINE
                        + "@Comment{jabref-entrytype-v2: customizedtype: req[title;author;date] opt[year;month;publisher]}" + OS.NEWLINE + OS.NEWLINE
                        + "@Comment{jabref-entrytype: customizedtype: req[title;author;date] opt[year;month;publisher]}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeEntryWithCustomizedTypeAndPropertiesAlsoWritesTypeDeclaration() throws IOException {
        EntryType customizedType = new UnknownEntryType("person");
        BibEntryType customizedBibType = new BibEntryType(
                customizedType,
                Arrays.asList(
                        new BibField(new UnknownField("Name", FieldProperty.PERSON_NAMES), FieldPriority.IMPORTANT),
                        new BibField(new UnknownField("Googlescholar", FieldProperty.EXTERNAL), FieldPriority.IMPORTANT),
                        new BibField(new UnknownField("Orcid", FieldProperty.EXTERNAL), FieldPriority.IMPORTANT)),
                Arrays.asList(
                        new OrFields(new UnknownField("Name", FieldProperty.PERSON_NAMES))));
        entryTypesManager.addCustomOrModifiedType(customizedBibType, BibDatabaseMode.BIBTEX);
        BibEntry entry = new BibEntry(customizedType).withCitationKey("key");
        // needed to get a proper serialization
        entry.setChanged(true);
        database.insertEntry(entry);
        bibtexContext.setMode(BibDatabaseMode.BIBTEX);

        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("""
                @Person{key,
                }

                @Comment{jabref-meta: databaseType:bibtex;}

                @Comment{jabref-entrytype-v2: person: req[Name|PERSON_NAMES] opt[Googlescholar|EXTERNAL;Orcid|EXTERNAL]}

                @Comment{jabref-entrytype: person: req[Name] opt[Googlescholar;Orcid]}
                """.replace("\n", OS.NEWLINE), stringWriter.toString());
    }

    @Test
    void writeCustomizedTypesInAlphabeticalOrder() throws IOException {
        EntryType customizedType = new UnknownEntryType("customizedType");
        EntryType otherCustomizedType = new UnknownEntryType("otherCustomizedType");
        BibEntryType customizedBibType = new BibEntryType(
                customizedType,
                List.of(new BibField(StandardField.TITLE, FieldPriority.IMPORTANT)),
                List.of(new OrFields(StandardField.TITLE)));
        BibEntryType otherCustomizedBibType = new BibEntryType(
                otherCustomizedType,
                List.of(new BibField(StandardField.TITLE, FieldPriority.IMPORTANT)),
                List.of(new OrFields(StandardField.TITLE)));
        entryTypesManager.addCustomOrModifiedType(otherCustomizedBibType, BibDatabaseMode.BIBTEX);
        entryTypesManager.addCustomOrModifiedType(customizedBibType, BibDatabaseMode.BIBTEX);
        BibEntry entry = new BibEntry(customizedType);
        BibEntry otherEntry = new BibEntry(otherCustomizedType);
        database.insertEntry(otherEntry);
        database.insertEntry(entry);
        bibtexContext.setMode(BibDatabaseMode.BIBTEX);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of(entry, otherEntry));

        assertEquals(
                "@Customizedtype{," + OS.NEWLINE + "}" + OS.NEWLINE + OS.NEWLINE
                        + "@Othercustomizedtype{," + OS.NEWLINE + "}" + OS.NEWLINE + OS.NEWLINE
                        + "@Comment{jabref-meta: databaseType:bibtex;}"
                        + OS.NEWLINE + OS.NEWLINE
                        + "@Comment{jabref-entrytype-v2: customizedtype: req[title] opt[]}" + OS.NEWLINE + OS.NEWLINE
                        + "@Comment{jabref-entrytype: customizedtype: req[title] opt[]}" + OS.NEWLINE + OS.NEWLINE
                        + "@Comment{jabref-entrytype-v2: othercustomizedtype: req[title] opt[]}" + OS.NEWLINE + OS.NEWLINE
                        + "@Comment{jabref-entrytype: othercustomizedtype: req[title] opt[]}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void roundtripWithArticleMonths() throws IOException {
        Path testBibtexFile = Path.of("src/test/resources/testbib/articleWithMonths.bib");
        Charset encoding = StandardCharsets.UTF_8;
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Importer.getReader(testBibtexFile));

        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        // .gitattributes sets the .bib files to have LF line endings
        // This needs to be reflected here
        bibWriter = new BibWriter(stringWriter, "\n");
        initializeDatabaseWriter();
        databaseWriter.writePartOfDatabase(context, result.getDatabase().getEntries());
        assertEquals(Files.readString(testBibtexFile, encoding), stringWriter.toString());
    }

    @Test
    void roundtripUtf8EncodingHeaderRemoved() throws Exception {
        // @formatter:off
        String bibtexEntry = OS.NEWLINE + "% Encoding: UTF8" + OS.NEWLINE +
                OS.NEWLINE +
                "@Article{," + OS.NEWLINE +
                "  author  = {Foo Bar}," + OS.NEWLINE +
                "  journal = {International Journal of Something}," + OS.NEWLINE +
                "  note    = {some note}," + OS.NEWLINE +
                "  number  = {1}," + OS.NEWLINE +
                "}" + OS.NEWLINE;
        // @formatter:on

        BibDatabaseContext context = BibDatabaseContext.of(bibtexEntry, importFormatPreferences);
        databaseWriter.writeDatabase(context);
        // @formatter:off
        String expected = "@Article{," + OS.NEWLINE +
                "  author  = {Foo Bar}," + OS.NEWLINE +
                "  journal = {International Journal of Something}," + OS.NEWLINE +
                "  note    = {some note}," + OS.NEWLINE +
                "  number  = {1}," + OS.NEWLINE +
                "}" + OS.NEWLINE;
        // @formatter:on
        assertEquals(expected, stringWriter.toString());
    }

    @Test
    void roundtripWin1252HeaderKept(@TempDir Path bibFolder) throws IOException, URISyntaxException {
        Path testFile = Path.of(BibDatabaseWriterTest.class.getResource("encoding-windows-1252-with-header.bib").toURI());
        ParserResult result = new BibtexImporter(importFormatPreferences, new DummyFileUpdateMonitor()).importDatabase(testFile);
        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        Path pathToFile = bibFolder.resolve("JabRef.bib");
        Path file = Files.createFile(pathToFile);
        Charset charset = Charset.forName("windows-1252");

        try (BufferedWriter fileWriter = Files.newBufferedWriter(file, charset)) {
            BibWriter bibWriter = new BibWriter(fileWriter, context.getDatabase().getNewLineSeparator());
            BibDatabaseWriter databaseWriter = new BibDatabaseWriter(
                    bibWriter,
                    saveConfiguration,
                    fieldPreferences,
                    citationKeyPatternPreferences,
                    entryTypesManager);
            databaseWriter.writeDatabase(context);
        }

        assertEquals(Files.readString(testFile, charset), Files.readString(file, charset));
    }

    @Test
    void roundtripUtf8HeaderKept(@TempDir Path bibFolder) throws URISyntaxException, IOException {
        Path testFile = Path.of(BibDatabaseWriterTest.class.getResource("encoding-utf-8-with-header-with-databasetypecomment.bib").toURI());
        ParserResult result = new BibtexImporter(importFormatPreferences, new DummyFileUpdateMonitor()).importDatabase(testFile);
        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        Path pathToFile = bibFolder.resolve("JabRef.bib");
        Path file = Files.createFile(pathToFile);
        Charset charset = StandardCharsets.UTF_8;

        try (BufferedWriter fileWriter = Files.newBufferedWriter(file, charset)) {
            BibWriter bibWriter = new BibWriter(fileWriter, context.getDatabase().getNewLineSeparator());
            BibDatabaseWriter databaseWriter = new BibDatabaseWriter(
                    bibWriter,
                    saveConfiguration,
                    fieldPreferences,
                    citationKeyPatternPreferences,
                    entryTypesManager);
            databaseWriter.writeDatabase(context);
        }

        assertEquals(Files.readString(testFile, charset), Files.readString(file, charset));
    }

    @Test
    void roundtripNotExplicitUtf8HeaderNotInsertedDuringWrite(@TempDir Path bibFolder) throws URISyntaxException, IOException {
        Path testFile = Path.of(BibDatabaseWriterTest.class.getResource("encoding-utf-8-without-header-with-databasetypecomment.bib").toURI());
        ParserResult result = new BibtexImporter(importFormatPreferences, new DummyFileUpdateMonitor()).importDatabase(testFile);
        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        Path pathToFile = bibFolder.resolve("JabRef.bib");
        Path file = Files.createFile(pathToFile);
        Charset charset = StandardCharsets.UTF_8;

        try (BufferedWriter fileWriter = Files.newBufferedWriter(file, charset)) {
            BibWriter bibWriter = new BibWriter(fileWriter, context.getDatabase().getNewLineSeparator());
            BibDatabaseWriter databaseWriter = new BibDatabaseWriter(
                    bibWriter,
                    saveConfiguration,
                    fieldPreferences,
                    citationKeyPatternPreferences,
                    entryTypesManager);
            databaseWriter.writeDatabase(context);
        }

        assertEquals(Files.readString(testFile, charset), Files.readString(file, charset));
    }

    @Test
    void roundtripWithComplexBib() throws IOException {
        Path testBibtexFile = Path.of("src/test/resources/testbib/complex.bib");
        Charset encoding = StandardCharsets.UTF_8;
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Importer.getReader(testBibtexFile));

        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        BibWriter bibWriter = new BibWriter(stringWriter, context.getDatabase().getNewLineSeparator());
        BibDatabaseWriter databaseWriter = new BibDatabaseWriter(
                bibWriter,
                saveConfiguration,
                fieldPreferences,
                citationKeyPatternPreferences,
                entryTypesManager);
        databaseWriter.writePartOfDatabase(context, result.getDatabase().getEntries());
        assertEquals(Files.readString(testBibtexFile, encoding), stringWriter.toString());
    }

    @Test
    void roundtripWithUserComment() throws IOException {
        Path testBibtexFile = Path.of("src/test/resources/testbib/bibWithUserComments.bib");
        Charset encoding = StandardCharsets.UTF_8;
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Importer.getReader(testBibtexFile));

        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        // .gitattributes sets the .bib files to have LF line endings
        // This needs to be reflected here
        bibWriter = new BibWriter(stringWriter, "\n");
        initializeDatabaseWriter();
        databaseWriter.writePartOfDatabase(context, result.getDatabase().getEntries());
        assertEquals(Files.readString(testBibtexFile, encoding), stringWriter.toString());
    }

    @Test
    void roundtripWithOneUserCommentAndEntryChange() throws IOException {
        String bibEntry = "@Comment this in an unbracketed comment that should be preserved as well\n" +
                "\n" +
                "This is some arbitrary user comment that should be preserved\n" +
                "\n" +
                "@InProceedings{1137631,\n" +
                "  author     = {Mr. Author},\n" +
                "}\n";

        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Reader.of(bibEntry));

        BibEntry entry = result.getDatabase().getEntryByCitationKey("1137631").get();
        entry.setField(StandardField.AUTHOR, "Mr. Author");

        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        // we need a new writer because "\n" instead of "OS.NEWLINE"
        bibWriter = new BibWriter(stringWriter, "\n");
        databaseWriter = new BibDatabaseWriter(
                bibWriter,
                saveConfiguration,
                fieldPreferences,
                citationKeyPatternPreferences,
                entryTypesManager);
        databaseWriter.writePartOfDatabase(context, result.getDatabase().getEntries());
        assertEquals(bibEntry, stringWriter.toString());
    }

    @Test
    void roundtripWithTwoEntriesAndOneUserCommentAndEntryChange() throws IOException {
        String bibEntry = "@Article{test,}\n" +
                "\n" +
                "@Comment this in an unbracketed comment that should be preserved as well\n" +
                "\n" +
                "This is some arbitrary user comment that should be preserved\n" +
                "\n" +
                "@InProceedings{1137631,\n" +
                "  author     = {Mr. Author},\n" +
                "}\n";

        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Reader.of(bibEntry));

        BibEntry entry = result.getDatabase().getEntryByCitationKey("1137631").get();
        entry.setField(StandardField.AUTHOR, "Mr. Author");

        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        // we need a new writer because "\n" instead of "OS.NEWLINE"
        bibWriter = new BibWriter(stringWriter, "\n");
        databaseWriter = new BibDatabaseWriter(
                bibWriter,
                saveConfiguration,
                fieldPreferences,
                citationKeyPatternPreferences,
                entryTypesManager);
        databaseWriter.writePartOfDatabase(context, result.getDatabase().getEntries());
        assertEquals(bibEntry, stringWriter.toString());
    }

    @Test
    void roundtripWithUserCommentAndEntryChange() throws IOException {
        Path testBibtexFile = Path.of("src/test/resources/testbib/bibWithUserComments.bib");
        Charset encoding = StandardCharsets.UTF_8;
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Importer.getReader(testBibtexFile));

        BibEntry entry = result.getDatabase().getEntryByCitationKey("1137631").get();
        entry.setField(StandardField.AUTHOR, "Mr. Author");

        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        // .gitattributes sets the .bib files to have LF line endings
        // This needs to be reflected here
        bibWriter = new BibWriter(stringWriter, "\n");
        initializeDatabaseWriter();
        databaseWriter.writePartOfDatabase(context, result.getDatabase().getEntries());
        assertEquals(Files.readString(Path.of("src/test/resources/testbib/bibWithUserCommentAndEntryChange.bib"), encoding), stringWriter.toString());
    }

    @Test
    void roundtripWithUserCommentBeforeStringAndChange() throws IOException {
        Path testBibtexFile = Path.of("src/test/resources/testbib/complex.bib");
        Charset encoding = StandardCharsets.UTF_8;
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Importer.getReader(testBibtexFile));

        for (BibtexString string : result.getDatabase().getStringValues()) {
            // Mark them as changed
            string.setContent(string.getContent());
        }

        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        // .gitattributes sets the .bib files to have LF line endings
        // This needs to be reflected here
        bibWriter = new BibWriter(stringWriter, "\n");
        initializeDatabaseWriter();
        databaseWriter.writePartOfDatabase(context, result.getDatabase().getEntries());

        assertEquals(Files.readString(testBibtexFile, encoding), stringWriter.toString());
    }

    @Test
    void roundtripWithUnknownMetaData() throws IOException {
        Path testBibtexFile = Path.of("src/test/resources/testbib/unknownMetaData.bib");
        Charset encoding = StandardCharsets.UTF_8;
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Importer.getReader(testBibtexFile));

        BibDatabaseContext context = new BibDatabaseContext(result.getDatabase(), result.getMetaData());

        // .gitattributes sets the .bib files to have LF line endings
        // This needs to be reflected here
        bibWriter = new BibWriter(stringWriter, "\n");
        initializeDatabaseWriter();
        databaseWriter.writePartOfDatabase(context, result.getDatabase().getEntries());
        assertEquals(Files.readString(testBibtexFile, encoding), stringWriter.toString());
    }

    @Test
    void writeSavedSerializationOfEntryIfUnchanged() throws IOException {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Mr. author");
        entry.setParsedSerialization("presaved serialization");
        entry.setChanged(false);
        database.insertEntry(entry);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of(entry));

        assertEquals("presaved serialization" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void reformatEntryIfAskedToDoSo() throws IOException {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Mr. author");
        entry.setParsedSerialization("wrong serialization");
        entry.setChanged(false);
        database.insertEntry(entry);

        saveConfiguration = new SelfContainedSaveConfiguration(SaveOrder.getDefaultSaveOrder(), false, BibDatabaseWriter.SaveType.WITH_JABREF_META_DATA, true);
        initializeDatabaseWriter();
        databaseWriter.writePartOfDatabase(bibtexContext, List.of(entry));

        assertEquals("@Article{," + OS.NEWLINE + "  author = {Mr. author}," + OS.NEWLINE + "}"
                        + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeSavedSerializationOfStringIfUnchanged() throws IOException {
        BibtexString string = new BibtexString("name", "content", "serialization");
        database.addString(string);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("serialization" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void reformatStringIfAskedToDoSo() throws IOException {
        BibtexString string = new BibtexString("name", "content", "wrong serialization");
        database.addString(string);

        saveConfiguration = new SelfContainedSaveConfiguration(SaveOrder.getDefaultSaveOrder(), false, BibDatabaseWriter.SaveType.WITH_JABREF_META_DATA, true);
        initializeDatabaseWriter();
        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@String{name = {content}}" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeSaveActions() throws IOException {
        FieldFormatterCleanupActions saveActions = new FieldFormatterCleanupActions(true,
                Arrays.asList(
                        new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()),
                        new FieldFormatterCleanup(StandardField.JOURNAL, new TitleCaseFormatter()),
                        new FieldFormatterCleanup(StandardField.DAY, new UpperCaseFormatter())));
        metaData.setSaveActions(saveActions);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        // The order should be kept (the cleanups are a list, not a set)
        assertEquals("@Comment{jabref-meta: saveActions:enabled;"
                + OS.NEWLINE
                + "title[lower_case]" + OS.NEWLINE
                + "journal[title_case]" + OS.NEWLINE
                + "day[upper_case]" + OS.NEWLINE
                + ";}"
                + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeSaveOrderConfig() throws IOException {
        SaveOrder saveOrder = new SaveOrder(SaveOrder.OrderType.SPECIFIED,
                List.of(new SaveOrder.SortCriterion(StandardField.AUTHOR, false),
                        new SaveOrder.SortCriterion(StandardField.YEAR, true),
                        new SaveOrder.SortCriterion(StandardField.ABSTRACT, false)));
        metaData.setSaveOrder(saveOrder);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: saveOrderConfig:specified;author;false;year;true;abstract;false;}"
                + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeCustomKeyPattern() throws IOException {
        AbstractCitationKeyPatterns pattern = new DatabaseCitationKeyPatterns(mock(GlobalCitationKeyPatterns.class));
        pattern.setDefaultValue("test");
        pattern.addCitationKeyPattern(StandardEntryType.Article, "articleTest");
        metaData.setCiteKeyPattern(pattern);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: keypattern_article:articleTest;}" + OS.NEWLINE
                        + OS.NEWLINE + "@Comment{jabref-meta: keypatterndefault:test;}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeBiblatexMode() throws IOException {
        metaData.setMode(BibDatabaseMode.BIBLATEX);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: databaseType:biblatex;}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeProtectedFlag() throws IOException {
        metaData.markAsProtected();

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: protectedFlag:true;}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeGitAutoPull() throws IOException {
        metaData.setGitAutoPull(true);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: gitAutoPull:true;}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeGitAutoCommit() throws IOException {
        metaData.setGitAutoCommit(true);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: gitAutoCommit:true;}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeGitAutoPush() throws IOException {
        metaData.setGitAutoPush(true);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: gitAutoPush:true;}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeAiLibraryId() throws IOException {
        metaData.setAiLibraryId("test-ai-library-id");

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: aiLibraryId:test-ai-library-id;}" + OS.NEWLINE,
                stringWriter.toString());
    }

    /// The whole point of the embedded JSON: a library written by a newer JabRef is handed back
    /// with what it arrived with, rather than with the parts this one happens to understand.
    @Test
    void writeJsonMetaDataOfANewerJabRef() throws IOException {
        metaData.putUnknownJsonMetaDataItem("somethingElse", "{\"a\":[1,2]}");

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("""
                @Comment{jabref-meta-0.1.0
                {
                  "somethingElse" : {
                    "a" : [ 1, 2 ]
                  }
                }
                }
                """.replace("\n", OS.NEWLINE), stringWriter.toString());
    }

    @Test
    void writeFormattingBlock() throws IOException {
        metaData.setFormatting(LintSettings.of(RuleSelector.of("surrounding-whitespace"), RuleMode.FIX)
                                           .and(RuleSelector.on(StandardField.TITLE, "lower-case"), RuleMode.CHECK));

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("""
                @Comment{jabref-meta-0.1.0
                {
                  "formatting" : {
                    "rules" : {
                      "surrounding-whitespace" : "fix",
                      "title:lower-case" : "check"
                    }
                  }
                }
                }
                """.replace("\n", OS.NEWLINE), stringWriter.toString());
    }

    // [utest->adr~per-rule-modes-in-the-formatting-configuration~1]
    @ParameterizedTest
    @MethodSource
    void aFormattingBlockSurvivesARoundTrip(LintSettings formatting) throws IOException {
        metaData.setFormatting(formatting);

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());
        ParserResult read = new BibtexParser(importFormatPreferences).parse(Reader.of(stringWriter.toString()));

        assertEquals(metaData.getFormatting(), read.getMetaData().getFormatting());
    }

    /// The empty one included: it says the library enables nothing, which a library without one
    /// does not say.
    static Stream<LintSettings> aFormattingBlockSurvivesARoundTrip() {
        return Stream.of(
                LintSettings.of(RuleSelector.of("surrounding-whitespace"), RuleMode.FIX)
                            .and(RuleSelector.on(StandardField.TITLE, "lower-case"), RuleMode.CHECK)
                            .and(RuleSelector.of("repeated-whitespace"), RuleMode.OFF),
                LintSettings.of(RuleSelector.of("surrounding-whitespace"), RuleMode.OFF).withMode("whitespace"),
                LintSettings.NONE.withMode("mode-of-a-newer-jabfix"),
                LintSettings.NONE,
                inParentheses(RuleMode.FIX),
                LintSettings.NONE.and(RuleSelector.of(EntryBracketsRule.ID),
                        new RuleSettings(RuleMode.FIX, new LinkedHashMap<>(Map.of(EntryBracketsRule.BRACKET, "bracket-of-a-newer-jabfix")))));
    }

    /// The form the decision record describes: a rule given a value opens into an object, its mode
    /// first, beside rules that only name a mode.
    // [utest->adr~per-rule-modes-in-the-formatting-configuration~1]
    @Test
    void writeFormattingBlockWithARuleGivenAValue() throws IOException {
        metaData.setFormatting(LintSettings.of(RuleSelector.of("surrounding-whitespace"), RuleMode.FIX)
                                           .and(RuleSelector.of(EntryBracketsRule.ID),
                                                   new RuleSettings(RuleMode.CHECK, new LinkedHashMap<>(Map.of(EntryBracketsRule.BRACKET, "parentheses")))));

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("""
                @Comment{jabref-meta-0.1.0
                {
                  "formatting" : {
                    "rules" : {
                      "surrounding-whitespace" : "fix",
                      "entry-brackets" : {
                        "mode" : "check",
                        "bracket" : "parentheses"
                      }
                    }
                  }
                }
                }
                """.replace("\n", OS.NEWLINE), stringWriter.toString());
    }

    private static LintSettings inParentheses(RuleMode mode) {
        return LintSettings.NONE.and(RuleSelector.of(EntryBracketsRule.ID),
                new RuleSettings(mode, new LinkedHashMap<>(Map.of(EntryBracketsRule.BRACKET, "parentheses"))));
    }

    /// A library configured by a newer JabFix still saves here, and is handed back with what it
    /// arrived with rather than with the parts this version happens to understand.
    // [utest->adr~per-rule-modes-in-the-formatting-configuration~1]
    @Test
    void whatANewerJabFixConfiguredSurvivesARoundTrip() throws IOException {
        ParserResult written = new BibtexParser(importFormatPreferences).parse(Reader.of("""
                @Comment{jabref-meta-0.1.0
                {
                  "formatting" : {
                    "rules" : {
                      "surrounding-whitespace" : "fix",
                      "rule-of-a-newer-jabfix" : "fix",
                      "title:lower-case" : "warn",
                      "author,editor:lower-case" : "fix",
                      "line-length" : {"mode" : "check", "max" : 120}
                    },
                    "ruleset" : "recommended"
                  },
                  "somethingElse" : [1, 2]
                }
                }
                """));

        BibDatabaseContext context = new BibDatabaseContext(written.getDatabase(), written.getMetaData());
        databaseWriter.writePartOfDatabase(context, List.of());
        ParserResult read = new BibtexParser(importFormatPreferences).parse(Reader.of(stringWriter.toString()));

        assertEquals(written.getMetaData().getFormatting(), read.getMetaData().getFormatting());
        assertEquals(written.getMetaData().getUnknownJsonMetaData(), read.getMetaData().getUnknownJsonMetaData());
    }

    /// The comment ends where its braces balance, so a brace inside a key or a value must not be
    /// read back as one of the comment's own -- an escaped one that came in included.
    @Test
    void bracesInsideTheJsonMetaDataSurviveARoundTrip() throws IOException {
        metaData.putUnknownJsonMetaDataItem("pattern{", "\"} {\\\\}\\u007d\"");

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());
        ParserResult read = new BibtexParser(importFormatPreferences).parse(Reader.of(stringWriter.toString()));

        assertEquals(Map.of("pattern{", "\"} {\\\\}}\""), read.getMetaData().getUnknownJsonMetaData());
    }

    /// A library that keeps nothing that way is written exactly as it was before the comment
    /// existed, which is what every other test in this class goes on asserting.
    @Test
    void writeNoJsonMetaDataCommentForALibraryThatHasNone() throws IOException {
        metaData.setAiLibraryId("test-ai-library-id");

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: aiLibraryId:test-ai-library-id;}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeFileDirectories() throws IOException {
        metaData.setLibrarySpecificFileDirectory("\\Literature\\");
        metaData.setUserFileDirectory("defaultOwner-user", "D:\\Documents");
        metaData.setLatexFileDirectory("defaultOwner-user", "D:\\Latex");

        databaseWriter.writePartOfDatabase(bibtexContext, List.of());

        assertEquals("@Comment{jabref-meta: fileDirectory:\\\\Literature\\\\;}" + OS.NEWLINE +
                OS.NEWLINE + "@Comment{jabref-meta: fileDirectory-defaultOwner-user:D:\\\\Documents;}"
                + OS.NEWLINE + OS.NEWLINE + "@Comment{jabref-meta: fileDirectoryLatex-defaultOwner-user:D:\\\\Latex;}" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void writeEntriesSorted() throws IOException {
        SaveOrder saveOrder = new SaveOrder(SaveOrder.OrderType.SPECIFIED,
                List.of(new SaveOrder.SortCriterion(StandardField.AUTHOR, false),
                        new SaveOrder.SortCriterion(StandardField.YEAR, true),
                        new SaveOrder.SortCriterion(StandardField.ABSTRACT, false)));
        metaData.setSaveOrder(saveOrder);

        BibEntry firstEntry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Smith, John")
                .withField(StandardField.YEAR, "2010")
                .withChanged(true);

        BibEntry secondEntry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Smith, Jane")
                .withField(StandardField.YEAR, "2000")
                .withChanged(true);

        BibEntry thirdEntry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Taylor, Beatrice")
                .withField(StandardField.YEAR, "2000")
                .withChanged(true);

        database.insertEntries(secondEntry, thirdEntry, firstEntry);

        databaseWriter.writePartOfDatabase(bibtexContext, database.getEntries());

        assertEquals("@Article{," + OS.NEWLINE +
                        "  author = {Smith, John}," + OS.NEWLINE +
                        "  year   = {2010}," + OS.NEWLINE +
                        "}" + OS.NEWLINE + OS.NEWLINE +
                        "@Article{," + OS.NEWLINE +
                        "  author = {Smith, Jane}," + OS.NEWLINE +
                        "  year   = {2000}," + OS.NEWLINE +
                        "}" + OS.NEWLINE + OS.NEWLINE +
                        "@Article{," + OS.NEWLINE +
                        "  author = {Taylor, Beatrice}," + OS.NEWLINE +
                        "  year   = {2000}," + OS.NEWLINE +
                        "}" + OS.NEWLINE + OS.NEWLINE +
                        "@Comment{jabref-meta: saveOrderConfig:specified;author;false;year;true;abstract;false;}" +
                        OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void writeEntriesInOriginalOrderWhenNoSaveOrderConfigIsSetInMetadata() throws IOException {
        BibEntry firstEntry = new BibEntry();
        firstEntry.setType(StandardEntryType.Article);
        firstEntry.setField(StandardField.AUTHOR, "A");
        firstEntry.setField(StandardField.YEAR, "2010");

        BibEntry secondEntry = new BibEntry();
        secondEntry.setType(StandardEntryType.Article);
        secondEntry.setField(StandardField.AUTHOR, "B");
        secondEntry.setField(StandardField.YEAR, "2000");

        BibEntry thirdEntry = new BibEntry();
        thirdEntry.setType(StandardEntryType.Article);
        thirdEntry.setField(StandardField.AUTHOR, "A");
        thirdEntry.setField(StandardField.YEAR, "2000");

        database.insertEntry(firstEntry);
        database.insertEntry(secondEntry);
        database.insertEntry(thirdEntry);

        databaseWriter.writePartOfDatabase(bibtexContext, database.getEntries());

        assertEquals("@Article{," + OS.NEWLINE +
                        "  author = {A}," + OS.NEWLINE +
                        "  year   = {2010}," + OS.NEWLINE +
                        "}" + OS.NEWLINE + OS.NEWLINE +
                        "@Article{," + OS.NEWLINE +
                        "  author = {B}," + OS.NEWLINE +
                        "  year   = {2000}," + OS.NEWLINE +
                        "}" + OS.NEWLINE + OS.NEWLINE +
                        "@Article{," + OS.NEWLINE +
                        "  author = {A}," + OS.NEWLINE +
                        "  year   = {2000}," + OS.NEWLINE +
                        "}"
                        + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void normalizeWhitespacesCleanupOnlyInTextFields() throws IOException {
        BibEntry firstEntry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Firstname1 Lastname1   and   Firstname2 Lastname2")
                .withField(StandardField.FILE, "some  --  filename  -- spaces.pdf")
                .withChanged(true);

        database.insertEntry(firstEntry);

        databaseWriter.writePartOfDatabase(bibtexContext, database.getEntries());

        assertEquals("""
                @Article{,
                  author = {Firstname1 Lastname1 and Firstname2 Lastname2},
                  file   = {some  --  filename  -- spaces.pdf},
                }
                """.replace("\n", OS.NEWLINE), stringWriter.toString());
    }

    @Test
    void trimFieldContents() throws IOException {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.NOTE, "        some note    \t")
                .withChanged(true);
        database.insertEntry(entry);

        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("@Article{," + OS.NEWLINE +
                        "  note = {some note}," + OS.NEWLINE +
                        "}" + OS.NEWLINE,
                stringWriter.toString());
    }

    /// For a library that asks for rules, they are the only thing that changes an entry, so its Save
    /// Actions run as rules -- reported, and repairing exactly what they reported. They are rule
    /// settings of the library, so they run beside a configuration that does not name them.
    // [utest->req~logic.exporter.lint-on-save~1]
    @Test
    void theSaveActionsOfTheLibraryAreAppliedAsRules() throws IOException {
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "SOME TITLE");
        database.insertEntry(entry);

        metaData.setFormatting(LintSettings.of(RuleSelector.of("surrounding-whitespace"), RuleMode.FIX));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("some title", entry.getField(StandardField.TITLE).orElseThrow());
        assertEquals(List.of("lower-case"),
                databaseWriter.getFindings().stream().map(finding -> finding.rule().id()).toList());
    }

    /// Which is what the writer's own Save Actions cannot express: they are all or nothing.
    @Test
    void aSaveActionTheLibrarySwitchedOffIsNotApplied() throws IOException {
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "SOME TITLE");
        database.insertEntry(entry);

        metaData.setFormatting(LintSettings.of(RuleSelector.of("lower-case"), RuleMode.OFF));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("SOME TITLE", entry.getField(StandardField.TITLE).orElseThrow());
        assertEquals(List.of(), databaseWriter.getFindings());
    }

    /// A rule the library only wants checked says what it found and leaves the value alone, which
    /// neither switching it off nor letting it repair can express.
    @Test
    void aSaveActionTheLibraryOnlyChecksIsReportedButNotApplied() throws IOException {
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "SOME TITLE");
        database.insertEntry(entry);

        metaData.setFormatting(LintSettings.of(RuleSelector.of("lower-case"), RuleMode.CHECK));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("SOME TITLE", entry.getField(StandardField.TITLE).orElseThrow());
        assertEquals(List.of("lower-case"),
                databaseWriter.getFindings().stream().map(finding -> finding.rule().id()).toList());
        assertEquals(List.of(), databaseWriter.getSaveActionsFieldChanges());
    }

    /// Whoever reports a finding has to be able to tell the two apart.
    @Test
    void aFindingOfACheckedRuleSaysItCarriesNoRepair() throws IOException {
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        database.insertEntry(new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "SOME TITLE"));

        metaData.setFormatting(LintSettings.of(RuleSelector.of("lower-case"), RuleMode.CHECK));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals(List.of(false),
                databaseWriter.getFindings().stream().map(Finding::isFixable).toList());
    }

    /// One library, three rules, three answers -- which is the point of a mode per rule.
    @Test
    void oneLibraryCanCheckOneRuleAndRepairAnother() throws IOException {
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()),
                new FieldFormatterCleanup(StandardField.JOURNAL, new UpperCaseFormatter()))));
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.TITLE, "SOME TITLE")
                .withField(StandardField.JOURNAL, "a journal")
                .withField(StandardField.AUTHOR, " Doe, Jane ");
        database.insertEntry(entry);

        metaData.setFormatting(LintSettings.of(RuleSelector.on(StandardField.TITLE, "lower-case"), RuleMode.CHECK)
                                           .and(RuleSelector.on(StandardField.JOURNAL, "upper-case"), RuleMode.FIX)
                                           .and(RuleSelector.of("surrounding-whitespace"), RuleMode.OFF));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("SOME TITLE", entry.getField(StandardField.TITLE).orElseThrow());
        assertEquals("A JOURNAL", entry.getField(StandardField.JOURNAL).orElseThrow());
        assertEquals(" Doe, Jane ", entry.getField(StandardField.AUTHOR).orElseThrow());
    }

    /// A stored setting may name a rule a newer JabFix has and this one does not; the library still
    /// has to save, and the rules it does know still run.
    @Test
    void aModeForARuleThatDoesNotExistIsPassedOver() throws IOException {
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.AUTHOR, " Doe, Jane ");
        database.insertEntry(entry);

        metaData.setFormatting(LintSettings.of(RuleSelector.of("rule-of-a-newer-jabfix"), RuleMode.CHECK)
                                           .and(RuleSelector.of("surrounding-whitespace"), RuleMode.FIX));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("Doe, Jane", entry.getField(StandardField.AUTHOR).orElseThrow());
    }

    /// A magic comment above an entry is an exception to a rule of the library, which the writer
    /// applying the Save Actions itself could not honour.
    @Test
    void aMagicCommentSwitchesASaveActionOffForItsEntry() throws IOException {
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        BibEntry exempt = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.TITLE, "SOME TITLE")
                .withUserComments("% jabref-format-ignore lower-case");
        BibEntry other = new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "ANOTHER TITLE");
        database.insertEntries(exempt, other);

        metaData.setFormatting(LintSettings.of(RuleSelector.of("lower-case"), RuleMode.FIX));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("SOME TITLE", exempt.getField(StandardField.TITLE).orElseThrow());
        assertEquals("another title", other.getField(StandardField.TITLE).orElseThrow());
    }

    /// The undo manager of the GUI collects these, so a repair has to reach the same list a Save
    /// Action reaches for a library that asks for no rules.
    @Test
    void whatARuleRepairedIsReportedAsAFieldChange() throws IOException {
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        database.insertEntry(new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "SOME TITLE"));

        metaData.setFormatting(LintSettings.of(RuleSelector.of("lower-case"), RuleMode.FIX));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals(List.of("some title"),
                databaseWriter.getSaveActionsFieldChanges().stream().map(FieldChange::newValue).toList());
    }

    @Test
    void rulesUseConfiguredMutationScheduler() throws IOException {
        AtomicInteger scheduledMutations = new AtomicInteger();
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "SOME TITLE");
        database.insertEntry(entry);

        databaseWriter.withMutationScheduler(mutation -> {
            scheduledMutations.incrementAndGet();
            mutation.run();
        });
        metaData.setFormatting(LintSettings.of(RuleSelector.of("lower-case"), RuleMode.FIX));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals(1, scheduledMutations.get());
        assertEquals("some title", entry.getField(StandardField.TITLE).orElseThrow());
    }

    /// A formatter run changes nothing that no rule reported, and no rule generates a key yet.
    // [utest->req~logic.exporter.lint-on-save~1]
    @Test
    void aFormatterRunGeneratesNoCitationKeys() throws IOException {
        when(citationKeyPatternPreferences.shouldGenerateCiteKeysBeforeSaving()).thenReturn(true);
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.AUTHOR, "Doe, Jane");
        database.insertEntry(entry);

        databaseWriter.asFormatterRun(LintSettings.of(RuleSelector.of("surrounding-whitespace"), RuleMode.FIX))
                      .writeDatabase(bibtexContext);

        assertEquals(Optional.empty(), entry.getCitationKey());
    }

    /// Whoever configured the library did not decide for its other users that their keys go
    /// ungenerated.
    // [utest->req~logic.exporter.lint-on-save~1]
    @Test
    void anOrdinarySaveOfAConfiguredLibraryStillGeneratesCitationKeys() throws IOException {
        citationKeyPatternPreferences = new CitationKeyPatternPreferences(false, false, false, true,
                CitationKeyPatternPreferences.KeySuffix.SECOND_WITH_A, "", "",
                CitationKeyPatternPreferences.DEFAULT_UNWANTED_CHARACTERS,
                GlobalCitationKeyPatterns.fromPattern("[auth][year]"), new SimpleObjectProperty<>(','));
        initializeDatabaseWriter();
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Doe, Jane")
                .withField(StandardField.YEAR, "2024");
        database.insertEntry(entry);

        metaData.setFormatting(LintSettings.of(RuleSelector.of("surrounding-whitespace"), RuleMode.FIX));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals(Optional.of("Doe2024"), entry.getCitationKey());
    }

    /// What a command asks for outranks what the library says, for that one save.
    @Test
    void settingsOfTheSaveOutrankThoseOfTheLibrary() throws IOException {
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "SOME TITLE");
        database.insertEntry(entry);

        metaData.setFormatting(LintSettings.of(RuleSelector.of("lower-case"), RuleMode.OFF));
        databaseWriter.asFormatterRun(LintSettings.of(RuleSelector.of("lower-case"), RuleMode.FIX))
                      .writeDatabase(bibtexContext);

        assertEquals("some title", entry.getField(StandardField.TITLE).orElseThrow());
    }

    /// The settings of one save are not what the library says about itself, so they are not written.
    @Test
    void settingsOfTheSaveFormatALibraryWithoutGivingItAConfiguration() throws IOException {
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.AUTHOR, " Doe, Jane ");
        database.insertEntry(entry);

        databaseWriter.asFormatterRun(LintSettings.of(RuleSelector.of("surrounding-whitespace"), RuleMode.FIX))
                      .writeDatabase(bibtexContext);

        assertEquals("Doe, Jane", entry.getField(StandardField.AUTHOR).orElseThrow());
        assertEquals(Optional.empty(), metaData.getFormatting());
    }

    @Test
    void aModeTheLibraryNamesIsApplied() throws IOException {
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.AUTHOR, " Doe,  Jane ");
        database.insertEntry(entry);

        metaData.setFormatting(LintSettings.NONE.withMode(JabFixMode.WHITESPACE.getKey()));
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("Doe, Jane", entry.getField(StandardField.AUTHOR).orElseThrow());
    }

    /// Off by default: a library that is configured but enables nothing has nothing done to it --
    /// not even the cleanups a save applies to a library that is not configured.
    @Test
    void aConfigurationEnablingNothingChangesNothing() throws IOException {
        metaData.setSaveActions(new FieldFormatterCleanupActions(false, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, " SOME TITLE ");
        entry.setChanged(true);
        database.insertEntry(entry);

        metaData.setFormatting(LintSettings.NONE);
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals(" SOME TITLE ", entry.getField(StandardField.TITLE).orElseThrow());
    }

    /// Carrying no settings at all, that is: the save applies its own Save Actions, as always.
    // [utest->req~logic.exporter.lint-on-save~1]
    @Test
    void aLibraryThatAsksForNoRulesIsSavedAsAlways() throws IOException {
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "SOME TITLE");
        database.insertEntry(entry);

        databaseWriter.writeDatabase(bibtexContext);

        assertEquals(List.of(), databaseWriter.getFindings());
        assertEquals("some title", entry.getField(StandardField.TITLE).orElseThrow());
    }

    /// A save writes an entry nothing changed back the way it was read, and Save Actions only change
    /// what a field holds, so neither touches the parentheses.
    @Test
    void anEntryInParenthesesOfALibraryAskingForNoRulesKeepsThem() throws IOException {
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Reader.of(IN_PARENTHESES));

        writeParsed(result);

        assertEquals(IN_PARENTHESES, stringWriter.toString());
    }

    /// The delimiters are the whole repair: the rest of the entry is still written the way it was
    /// read, not in the layout a save gives an entry it writes anew.
    @Test
    void anEntryInParenthesesIsEnclosedInBracesAndKeepsItsLayout() throws IOException {
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Reader.of(IN_PARENTHESES));
        result.getMetaData().setFormatting(LintSettings.of(RuleSelector.of(EntryBracketsRule.ID), RuleMode.FIX));

        writeParsed(result);

        assertEquals(List.of("@Article{ key,", "    title = {A title}", "}"), stringWriter.toString().lines().limit(3).toList());
    }

    /// The same repair the other way round, for a library that asks for parentheses.
    @Test
    void anEntryInBracesIsEnclosedInParenthesesAndKeepsItsLayout() throws IOException {
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Reader.of("""
                @Article{ key,
                    title = {A title}
                }
                """));
        result.getMetaData().setFormatting(inParentheses(RuleMode.FIX));

        writeParsed(result);

        assertEquals(List.of("@Article( key,", "    title = {A title}", ")"), stringWriter.toString().lines().limit(3).toList());
    }

    /// An edited entry is written anew, so the repair of what was read would not reach the file.
    // [utest->req~logic.exporter.entry-bracket~1]
    @Test
    void anEditedEntryIsWrittenInTheBracketTheLibraryAsksFor() throws IOException {
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Reader.of(IN_PARENTHESES));
        result.getMetaData().setFormatting(inParentheses(RuleMode.FIX));
        result.getDatabase().getEntries().getFirst().setField(StandardField.TITLE, "Another title");

        writeParsed(result);

        assertEquals(List.of("@Article(key,", "  title = {Another title},", ")"), stringWriter.toString().lines().limit(3).toList());
    }

    /// A suppressed finding is neither reported nor repaired, so the writer must not repair it
    /// either when it writes the entry anew -- which a formatter run does to every entry.
    @Test
    void anEditedEntryWhoseCommentSwitchesTheRuleOffKeepsItsBracket() throws IOException {
        ParserResult result = new BibtexParser(importFormatPreferences).parse(Reader.of("% jabref-format-ignore entry-brackets\n" + IN_PARENTHESES));
        result.getMetaData().setFormatting(LintSettings.of(RuleSelector.of(EntryBracketsRule.ID), RuleMode.FIX));
        result.getDatabase().getEntries().getFirst().setField(StandardField.TITLE, "Another title");

        writeParsed(result);

        assertEquals(List.of("% jabref-format-ignore entry-brackets", "@Article(key,", "  title = {Another title},", ")"), stringWriter.toString().lines().limit(4).toList());
        assertEquals(List.of(), databaseWriter.getFindings());
    }

    /// There is nothing read to repair, so the writer alone decides what this entry is enclosed in.
    @Test
    void aNewEntryIsWrittenInTheBracketTheLibraryAsksFor() throws IOException {
        metaData.setFormatting(inParentheses(RuleMode.FIX));
        database.insertEntry(changedEntry());

        databaseWriter.writeDatabase(bibtexContext);

        assertEquals(List.of("@Article(key,", "  title = {A title},", ")"), stringWriter.toString().lines().limit(3).toList());
        assertEquals(List.of(), databaseWriter.getFindings());
    }

    /// A rule that only reports leaves what was read alone, but what is written anew has to be
    /// written in something, and only the bracket asked for is not reported next time.
    @Test
    void aRuleThatOnlyReportsStillDecidesTheBracketOfAnEntryWrittenAnew() throws IOException {
        metaData.setFormatting(inParentheses(RuleMode.CHECK));
        database.insertEntry(changedEntry());

        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("@Article(key,", stringWriter.toString().lines().findFirst().orElseThrow());
    }

    @Test
    void aRuleSwitchedOffLeavesAnEntryWrittenAnewInBraces() throws IOException {
        metaData.setFormatting(inParentheses(RuleMode.OFF));
        database.insertEntry(changedEntry());

        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("@Article{key,", stringWriter.toString().lines().findFirst().orElseThrow());
    }

    /// Naming the rule without a value goes by braces, as it did before the rule took one.
    @Test
    void aLibraryThatDoesNotAskForParenthesesIsWrittenInBraces() throws IOException {
        metaData.setFormatting(LintSettings.of(RuleSelector.of(EntryBracketsRule.ID), RuleMode.FIX));
        database.insertEntry(changedEntry());

        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("@Article{key,", stringWriter.toString().lines().findFirst().orElseThrow());
    }

    /// What a save wrote in parentheses is read back as the same entry, and has nothing left to report.
    @Test
    void anEntryWrittenInParenthesesReadsBackTheSameAndIsClean() throws IOException {
        metaData.setFormatting(inParentheses(RuleMode.FIX));
        BibEntry entry = changedEntry().withField(StandardField.TITLE, "A (small) {title}");
        entry.setChanged(true);
        database.insertEntry(entry);
        databaseWriter.writeDatabase(bibtexContext);

        ParserResult read = new BibtexParser(importFormatPreferences).parse(Reader.of(stringWriter.toString()));
        stringWriter.getBuffer().setLength(0);
        writeParsed(read);

        assertEquals(List.of(entry), read.getDatabase().getEntries());
        assertEquals(List.of(), databaseWriter.getFindings());
    }

    /// Marked changed, since a save only writes an entry anew that has changed, and a wither does not mark it.
    private static BibEntry changedEntry() {
        BibEntry entry = new BibEntry(StandardEntryType.Article).withCitationKey("key").withField(StandardField.TITLE, "A title");
        entry.setChanged(true);
        return entry;
    }

    private void writeParsed(ParserResult result) throws IOException {
        bibWriter = new BibWriter(stringWriter, "\n");
        initializeDatabaseWriter();
        databaseWriter.writePartOfDatabase(new BibDatabaseContext(result.getDatabase(), result.getMetaData()), result.getDatabase().getEntries());
    }

    @Test
    void saveActionsUseConfiguredMutationScheduler() throws IOException {
        AtomicInteger scheduledMutations = new AtomicInteger();
        databaseWriter.withMutationScheduler(mutation -> {
            scheduledMutations.incrementAndGet();
            mutation.run();
        });
        metaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(
                new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.TITLE, "SOME TITLE");
        database.insertEntry(entry);

        databaseWriter.writeDatabase(bibtexContext);

        assertEquals(1, scheduledMutations.get());
        assertEquals("some title", entry.getField(StandardField.TITLE).orElseThrow());
    }

    @Test
    void newlineAtEndOfAbstractFieldIsDeleted() throws IOException {
        String text = "lorem ipsum lorem ipsum" + OS.NEWLINE + "lorem ipsum lorem ipsum";

        BibEntry entry = new BibEntry(StandardEntryType.Article);
        entry.setField(StandardField.ABSTRACT, text + OS.NEWLINE);
        database.insertEntry(entry);

        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("@Article{," + OS.NEWLINE +
                        "  abstract = {" + text + "}," + OS.NEWLINE +
                        "}" + OS.NEWLINE,
                stringWriter.toString());
    }

    @Test
    void roundtripWithContentSelectorsAndUmlauts() throws IOException {
        String encodingHeader = "% Encoding: UTF-8" + OS.NEWLINE + OS.NEWLINE;
        String commentEntry = "@Comment{jabref-meta: selector_journal:Test {\\\\\"U}mlaut;}" + OS.NEWLINE;
        String fileContent = encodingHeader + commentEntry;
        Charset encoding = StandardCharsets.UTF_8;

        ParserResult firstParse = new BibtexParser(importFormatPreferences).parse(Reader.of(fileContent));

        BibDatabaseContext context = new BibDatabaseContext(firstParse.getDatabase(), firstParse.getMetaData());

        databaseWriter.writePartOfDatabase(context, firstParse.getDatabase().getEntries());

        assertEquals(commentEntry, stringWriter.toString());
    }

    @Test
    void saveAlsoSavesSecondModification() throws IOException {
        // @formatter:off
        String bibtexEntry = OS.NEWLINE + "@Article{test," + OS.NEWLINE +
                "  Author                   = {Foo Bar}," + OS.NEWLINE +
                "  Journal                  = {International Journal of Something}," + OS.NEWLINE +
                "  Note                     = {some note}," + OS.NEWLINE +
                "  Number                   = {1}," + OS.NEWLINE +
                "}";
        // @formatter:on

        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        ParserResult firstParse = new BibtexParser(importFormatPreferences).parse(Reader.of(bibtexEntry));
        Collection<BibEntry> entries = firstParse.getDatabase().getEntries();
        BibEntry entry = entries.iterator().next();

        // modify entry
        entry.setField(StandardField.AUTHOR, "BlaBla");

        BibDatabaseContext context = new BibDatabaseContext(firstParse.getDatabase(), firstParse.getMetaData());
        context.setMode(BibDatabaseMode.BIBTEX);

        databaseWriter.writePartOfDatabase(context, firstParse.getDatabase().getEntries());

        // modify entry a second time
        entry.setField(StandardField.AUTHOR, "Test");

        // write a second time
        stringWriter = new StringWriter();
        bibWriter = new BibWriter(stringWriter, OS.NEWLINE);
        databaseWriter = new BibDatabaseWriter(
                bibWriter,
                saveConfiguration,
                fieldPreferences,
                citationKeyPatternPreferences,
                entryTypesManager);
        databaseWriter.writePartOfDatabase(context, firstParse.getDatabase().getEntries());

        assertEquals("@Article{test," + OS.NEWLINE +
                "  author  = {Test}," + OS.NEWLINE +
                "  journal = {International Journal of Something}," + OS.NEWLINE +
                "  note    = {some note}," + OS.NEWLINE +
                "  number  = {1}," + OS.NEWLINE +
                "}" + OS.NEWLINE + OS.NEWLINE +
                "@Comment{jabref-meta: databaseType:bibtex;}" + OS.NEWLINE, stringWriter.toString());
    }

    @Test
    void saveReturnsToOriginalEntryWhenEntryIsFlaggedUnchanged() throws IOException {
        // @formatter:off
        String bibtexEntry = "@Article{test," + OS.NEWLINE +
                "  Author                   = {Foo Bar}," + OS.NEWLINE +
                "  Journal                  = {International Journal of Something}," + OS.NEWLINE +
                "  Number                   = {1}," + OS.NEWLINE +
                "  Note                     = {some note}," + OS.NEWLINE +
                "}" + OS.NEWLINE;
        // @formatter:on

        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        ParserResult firstParse = new BibtexParser(importFormatPreferences, new DummyFileUpdateMonitor()).parse(Reader.of(bibtexEntry));
        Collection<BibEntry> entries = firstParse.getDatabase().getEntries();
        BibEntry entry = entries.iterator().next();

        // modify entry
        entry.setField(StandardField.AUTHOR, "BlaBla");

        // flag unchanged
        entry.setChanged(false);

        // write entry
        BibDatabaseContext context = new BibDatabaseContext(firstParse.getDatabase(), firstParse.getMetaData());
        databaseWriter.writePartOfDatabase(context, firstParse.getDatabase().getEntries());

        assertEquals(bibtexEntry, stringWriter.toString());
    }

    @Test
    void saveReturnsToOriginalEntryWhenEntryIsFlaggedUnchangedEvenInThePresenceOfSavedModifications() throws IOException {
        // @formatter:off
        String bibtexEntry = "@Article{test," + OS.NEWLINE +
                "  Author                   = {Foo Bar}," + OS.NEWLINE +
                "  Journal                  = {International Journal of Something}," + OS.NEWLINE +
                "  Note                     = {some note}," + OS.NEWLINE +
                "  Number                   = {1}," + OS.NEWLINE +
                "}" + OS.NEWLINE;
        // @formatter:on

        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        ParserResult firstParse = new BibtexParser(importFormatPreferences, new DummyFileUpdateMonitor()).parse(Reader.of(bibtexEntry));
        Collection<BibEntry> entries = firstParse.getDatabase().getEntries();
        BibEntry entry = entries.iterator().next();

        // modify entry
        entry.setField(StandardField.AUTHOR, "BlaBla");

        BibDatabaseContext context = new BibDatabaseContext(firstParse.getDatabase(), firstParse.getMetaData());

        databaseWriter.writePartOfDatabase(context, firstParse.getDatabase().getEntries());

        // modify entry a second time
        entry.setField(StandardField.AUTHOR, "Test");

        entry.setChanged(false);

        // write a second time
        stringWriter = new StringWriter();
        bibWriter = new BibWriter(stringWriter, OS.NEWLINE);
        databaseWriter = new BibDatabaseWriter(
                bibWriter,
                saveConfiguration,
                fieldPreferences,
                citationKeyPatternPreferences,
                entryTypesManager);
        databaseWriter.writePartOfDatabase(context, firstParse.getDatabase().getEntries());

        // returns tu original entry, not to the last saved one
        assertEquals(bibtexEntry, stringWriter.toString());
    }

    @Test
    void writeDatabaseAppliesProtectTermsSaveActionWithBoundLoader(@TempDir Path tempDir) throws IOException {
        ProtectedTermsLoader liveLoader = new ProtectedTermsLoader(
                new ProtectedTermsPreferences(List.of(), List.of(), ProtectedTermsLoader.getInternalLists(), List.of()));
        ProtectedTermsList customList = liveLoader.addNewProtectedTermsList(
                "CustomSave", tempDir.resolve("save.terms").toString(), true);
        customList.addProtectedTerm("CustomSaveTerm");

        metaData.setSaveActions(MetaDataParser.fieldFormatterCleanupsParse(List.of("enabled", "title[protect_terms]")));
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("test")
                .withField(StandardField.TITLE, "In CustomSaveTerm");
        database.insertEntry(entry);

        databaseWriter.withProtectedTermsLoader(liveLoader);
        databaseWriter.writeDatabase(bibtexContext);

        assertEquals("In {CustomSaveTerm}", entry.getField(StandardField.TITLE).orElseThrow());
    }

    @Test
    void writeDatabaseResolvesProtectedTermsSupplierLazily(@TempDir Path tempDir) throws IOException {
        ProtectedTermsLoader liveLoader = new ProtectedTermsLoader(
                new ProtectedTermsPreferences(List.of(), List.of(), ProtectedTermsLoader.getInternalLists(), List.of()));
        ProtectedTermsList customList = liveLoader.addNewProtectedTermsList(
                "CustomLazy", tempDir.resolve("lazy.terms").toString(), true);
        customList.addProtectedTerm("CustomLazyTerm");

        AtomicInteger loaderInvocations = new AtomicInteger();
        databaseWriter.withProtectedTermsLoader(() -> {
            loaderInvocations.incrementAndGet();
            return liveLoader;
        });

        metaData.setSaveActions(MetaDataParser.fieldFormatterCleanupsParse(List.of("enabled", "title[lower_case]")));
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("lazy1")
                .withField(StandardField.TITLE, "In CustomLazyTerm");
        database.insertEntry(entry);

        databaseWriter.writeDatabase(bibtexContext);
        assertEquals(0, loaderInvocations.get());

        BibDatabase secondDatabase = new BibDatabase();
        MetaData secondMetaData = new MetaData();
        secondMetaData.setSaveActions(MetaDataParser.fieldFormatterCleanupsParse(List.of("enabled", "title[protect_terms]")));
        BibDatabaseContext secondContext = new BibDatabaseContext(secondDatabase, secondMetaData);
        BibEntry firstProtected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("lazy2")
                .withField(StandardField.TITLE, "First CustomLazyTerm");
        BibEntry secondProtected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("lazy3")
                .withField(StandardField.TITLE, "Second CustomLazyTerm");
        secondDatabase.insertEntry(firstProtected);
        secondDatabase.insertEntry(secondProtected);

        BibDatabaseWriter secondWriter = new BibDatabaseWriter(
                new BibWriter(new StringWriter(), OS.NEWLINE),
                saveConfiguration,
                fieldPreferences,
                citationKeyPatternPreferences,
                entryTypesManager)
                .withProtectedTermsLoader(() -> {
                    loaderInvocations.incrementAndGet();
                    return liveLoader;
                });
        secondWriter.writeDatabase(secondContext);

        assertEquals(1, loaderInvocations.get());
        assertEquals("First {CustomLazyTerm}", firstProtected.getField(StandardField.TITLE).orElseThrow());
        assertEquals("Second {CustomLazyTerm}", secondProtected.getField(StandardField.TITLE).orElseThrow());
    }
}
