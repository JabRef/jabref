package org.jabref.logic.citationstyle;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.SequencedCollection;
import java.util.Set;
import java.util.stream.Collectors;

import org.jabref.logic.formatter.bibtexfields.RemoveNewlinesFormatter;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryType;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.Month;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.strings.LatexToUnicodeAdapter;

import de.undercouch.citeproc.ItemDataProvider;
import de.undercouch.citeproc.bibtex.BibTeXConverter;
import de.undercouch.citeproc.csl.CSLItemData;
import de.undercouch.citeproc.helper.json.StringJsonBuilderFactory;
import org.jbibtex.BibTeXEntry;
import org.jbibtex.DigitStringValue;
import org.jbibtex.Key;
import org.jspecify.annotations.Nullable;

/// Custom [ItemDataProvider] that allows to set the data so that we don't have to instantiate a new CSL object
/// every time.
public class JabRefItemDataProvider implements ItemDataProvider {

    private static final BibTeXConverter BIBTEX_CONVERTER = new BibTeXConverter();

    private final StringJsonBuilderFactory stringJsonBuilderFactory;

    private final List<BibEntry> data = new ArrayList<>();

    private BibDatabaseContext bibDatabaseContext = new BibDatabaseContext();
    private BibEntryTypesManager entryTypesManager = new BibEntryTypesManager();

    public JabRefItemDataProvider() {
        stringJsonBuilderFactory = new StringJsonBuilderFactory();
    }

    /// Converts the [BibEntry] into [CSLItemData].
    ///
    /// <table>
    /// <thead>
    /// <tr>
    /// <th style="text-align:left">BibTeX</th>
    /// <th style="text-align:left">BibLaTeX</th>
    /// <th style="text-align:left">EntryPreview/CSL</th>
    /// <th style="text-align:left">proposed logic, conditions and info</th>
    /// </tr>
    /// </thead>
    /// <tbody>
    /// <tr>
    /// <td style="text-align:left">volume</td>
    /// <td style="text-align:left">volume</td>
    /// <td style="text-align:left">volume</td>
    /// <td style="text-align:left"></td>
    /// </tr>
    /// <tr>
    /// <td style="text-align:left">number</td>
    /// <td style="text-align:left">issue</td>
    /// <td style="text-align:left">issue</td>
    /// <td style="text-align:left">For conversion to CSL or BibTeX: BibLaTeX `number` takes priority and supersedes BibLaTeX `issue`</td>
    /// </tr>
    /// <tr>
    /// <td style="text-align:left">number</td>
    /// <td style="text-align:left">number</td>
    /// <td style="text-align:left">issue</td>
    /// <td style="text-align:left">same as above</td>
    /// </tr>
    /// <tr>
    /// <td style="text-align:left">pages</td>
    /// <td style="text-align:left">eid</td>
    /// <td style="text-align:left">number</td>
    /// <td style="text-align:left">Some journals put the article-number (= eid) into the pages field. If BibLaTeX `eid` exists, provide csl `number` to the style. If `pages` exists, provide csl `page`.  If `eid` WITHIN the `pages` field exists, detect the eid and provide csl `number`. If both `eid` and `pages` exists, ideally provide both csl `number` and csl `page`. Ideally the citationstyle should be able to flexibly choose the rendering.</td>
    /// </tr>
    /// <tr>
    /// <td style="text-align:left">pages</td>
    /// <td style="text-align:left">pages</td>
    /// <td style="text-align:left">page</td>
    /// <td style="text-align:left">same as above</td>
    /// </tr>
    /// </tbody>
    /// </table>
    private CSLItemData bibEntryToCSLItemData(BibEntry originalBibEntry, BibDatabaseContext bibDatabaseContext, BibEntryTypesManager entryTypesManager) {
        // We need to make a deep copy, because we modify the entry according to the logic presented at
        // https://github.com/JabRef/jabref/issues/8372#issuecomment-1014941935
        BibEntry bibEntry = new BibEntry(originalBibEntry);
        String citeKey = bibEntry.getCitationKey().orElse("");
        BibTeXEntry bibTeXEntry = new BibTeXEntry(new Key(bibEntry.getType().getName()), new Key(citeKey));

        // Not every field is already generated into latex free fields
        RemoveNewlinesFormatter removeNewlinesFormatter = new RemoveNewlinesFormatter();

        Optional<BibEntryType> entryType = entryTypesManager.enrich(bibEntry.getType(), bibDatabaseContext.getMode());
        BibDatabase database = bibDatabaseContext.getDatabase();
        Set<Field> clearedFields = new HashSet<>();

        if (bibEntry.getType().equals(StandardEntryType.Article)) {
            // Patch bibEntry to contain the right BibTeX (not BibLaTeX) fields
            // Note that we do not need to convert from "pages" to "page", because CiteProc already handles it
            // See BibTeXConverter
            if (bibDatabaseContext.isBiblatexMode()) {
                // Map "number" to CSL "issue", unless no number exists
                Optional<String> numberField = bibEntry.getResolvedFieldOrAlias(StandardField.NUMBER, database);
                numberField.ifPresent(number -> {
                            bibEntry.setField(StandardField.ISSUE, number);
                            bibEntry.clearField(StandardField.NUMBER);
                            clearedFields.add(StandardField.NUMBER);
                        }
                );

                bibEntry.getResolvedFieldOrAlias(StandardField.EID, database).ifPresent(eid -> {
                    boolean hasNumber = !clearedFields.contains(StandardField.NUMBER)
                            && bibEntry.getResolvedFieldOrAlias(StandardField.NUMBER, database).isPresent();
                    if (!hasNumber) {
                        bibEntry.setField(StandardField.NUMBER, eid);
                        clearedFields.remove(StandardField.NUMBER);
                        bibEntry.clearField(StandardField.EID);
                        clearedFields.add(StandardField.EID);
                    }
                });
            } else {
                // BibTeX mode
                bibEntry.getResolvedFieldOrAlias(StandardField.NUMBER, database).ifPresent(number -> {
                    bibEntry.setField(StandardField.ISSUE, number);
                    bibEntry.clearField(StandardField.NUMBER);
                    clearedFields.add(StandardField.NUMBER);
                });
                bibEntry.getResolvedFieldOrAlias(StandardField.PAGES, database).ifPresent(pages -> {
                    if (pages.toLowerCase(Locale.ROOT).startsWith("article ")) {
                        pages = pages.substring("Article ".length());
                        bibEntry.setField(StandardField.NUMBER, pages);
                        clearedFields.remove(StandardField.NUMBER);
                    }
                });
                bibEntry.getResolvedFieldOrAlias(StandardField.EID, database).ifPresent(eid -> {
                    if (bibEntry.getResolvedFieldOrAlias(StandardField.PAGES, database).isEmpty()) {
                        bibEntry.setField(StandardField.PAGES, eid);
                        bibEntry.clearField(StandardField.EID);
                        clearedFields.add(StandardField.EID);
                    }
                });
            }
        }

        if (bibDatabaseContext.isBiblatexMode()) {
            // CSL 1.0 has no subtitle variables, so merge BibLaTeX subtitles into their titles.
            // Otherwise, they would silently disappear from the preview.
            appendSubtitle(bibEntry, database, clearedFields, StandardField.TITLE, StandardField.SUBTITLE);
            appendSubtitle(bibEntry, database, clearedFields, StandardField.BOOKTITLE, StandardField.BOOKSUBTITLE);
            // citeproc-java checks "journal" before "journaltitle" for the container title,
            // and "journal" resolves to the "journaltitle" value via its alias if unset.
            appendSubtitle(bibEntry, database, clearedFields, StandardField.JOURNAL, StandardField.JOURNALSUBTITLE);
        }

        SequencedCollection<Field> fields;
        if (entryType.isPresent()) {
            fields = entryType.map(BibEntryType::getAllFields).map(LinkedHashSet::new).get();
            fields.addAll(bibEntry.getFields());
        } else {
            fields = bibEntry.getFields();
        }
        for (Field key : fields) {
            if (clearedFields.contains(key)) {
                continue;
            }
            bibEntry.getResolvedFieldOrAlias(key, database)
                    .map(removeNewlinesFormatter::format)
                    .map(LatexToUnicodeAdapter::format)
                    .ifPresent(value -> {
                        if (StandardField.MONTH == key) {
                            // Change month from #mon# to mon because CSL does not support the former format
                            value = bibEntry.getMonth().map(Month::getShortName).orElse(value);
                        }
                        bibTeXEntry.addField(new Key(key.getName()), new DigitStringValue(value));
                    });
        }
        return BIBTEX_CONVERTER.toItemData(bibTeXEntry);
    }

    private void appendSubtitle(BibEntry bibEntry, BibDatabase database, Set<Field> clearedFields,
                                StandardField titleField, StandardField subtitleField) {
        bibEntry.getResolvedFieldOrAlias(subtitleField, database)
                .filter(subtitle -> !subtitle.isBlank())
                .ifPresent(subtitle -> {
                    String title = bibEntry.getResolvedFieldOrAlias(titleField, database).orElse("");
                    String mergedTitle;
                    if (title.isBlank()) {
                        mergedTitle = subtitle;
                    } else if (title.endsWith(":") || title.endsWith(".") || title.endsWith("?") || title.endsWith("!")) {
                        mergedTitle = title + " " + subtitle;
                    } else {
                        mergedTitle = title + ": " + subtitle;
                    }
                    bibEntry.setField(titleField, mergedTitle);
                    bibEntry.clearField(subtitleField);
                    clearedFields.add(subtitleField);
                });
    }

    /// Fills the data with all entries in given bibDatabaseContext
    public void setData(BibDatabaseContext bibDatabaseContext, BibEntryTypesManager entryTypesManager) {
        this.setData(bibDatabaseContext.getEntries(), bibDatabaseContext, entryTypesManager);
    }

    public void setData(List<BibEntry> data, BibDatabaseContext bibDatabaseContext, BibEntryTypesManager entryTypesManager) {
        this.data.clear();
        this.data.addAll(data);
        this.bibDatabaseContext = bibDatabaseContext;
        this.entryTypesManager = entryTypesManager;
    }

    /// @return null for an unknown ID, as citeproc's own item providers do
    @Override
    public @Nullable CSLItemData retrieveItem(String id) {
        return data.stream()
                   .filter(entry -> entry.getCitationKey().orElse("").equals(id))
                   .map(entry -> bibEntryToCSLItemData(entry, bibDatabaseContext, entryTypesManager))
                   .findFirst().orElse(null);
    }

    @Override
    public Collection<String> getIds() {
        return data.stream()
                   .map(entry -> entry.getCitationKey().orElse(""))
                   .toList();
    }

    public String toJson(BibEntry entry, BibDatabaseContext bibDatabaseContext, BibEntryTypesManager entryTypesManager) {
        CSLItemData itemData = bibEntryToCSLItemData(entry, bibDatabaseContext, entryTypesManager);
        return (String) itemData.toJson(stringJsonBuilderFactory.createJsonBuilder());
    }

    public String toJson() {
        List<BibEntry> entries = bibDatabaseContext.getEntries();
        this.setData(entries, bibDatabaseContext, entryTypesManager);
        return entries.stream()
                      .map(entry -> toJson(entry, bibDatabaseContext, entryTypesManager))
                      .collect(Collectors.joining(",", "[", "]"));
    }
}
