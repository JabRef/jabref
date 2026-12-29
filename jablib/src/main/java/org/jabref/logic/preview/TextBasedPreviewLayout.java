package org.jabref.logic.preview;

import java.io.IOException;
import java.io.Reader;

import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.layout.Layout;
import org.jabref.logic.layout.LayoutFormatterPreferences;
import org.jabref.logic.layout.LayoutHelper;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Implements the preview based JabRef's <a href="https://docs.jabref.org/import-export/export/customexports">Custom export filters</a>.
/// Caching supports only one instance
public final class TextBasedPreviewLayout implements PreviewLayout {
    public static final String NAME = "PREVIEW";
    public static final String DEFAULT = "<font face=\"sans-serif\">" +
            "<b>\\bibtextype</b><a name=\"\\citationkey\">\\begin{citationkey} (\\citationkey)</a>\\end{citationkey}__NEWLINE__" +
            "\\begin{author}<BR><BR>\\format[Authors(LastFirst, FullName,Sep= / ,LastSep= / ),HTMLChars]{\\author}\\end{author}__NEWLINE__" +
            "\\begin{editor & !author}<BR><BR>\\format[Authors(LastFirst,FullName,Sep= / ,LastSep= / ),HTMLChars]{\\editor} (\\format[IfPlural(Eds.,Ed.)]{\\editor})\\end{editor & !author}__NEWLINE__" +
            "\\begin{title}<BR><b>\\format[HTMLChars]{\\title}</b> \\end{title}__NEWLINE__" +
            "<BR>\\begin{date}\\date\\end{date}\\begin{edition}, \\edition. edition\\end{edition}__NEWLINE__" +
            "\\begin{editor & author}<BR><BR>\\format[Authors(LastFirst,FullName,Sep= / ,LastSep= / ),HTMLChars]{\\editor} (\\format[IfPlural(Eds.,Ed.)]{\\editor})\\end{editor & author}__NEWLINE__" +
            "\\begin{booktitle}<BR><i>\\format[HTMLChars]{\\booktitle}</i>\\end{booktitle}__NEWLINE__" +
            "\\begin{chapter} \\format[HTMLChars]{\\chapter}<BR>\\end{chapter}" +
            "\\begin{editor & !author}<BR>\\end{editor & !author}\\begin{!editor}<BR>\\end{!editor}\\begin{journal}<BR><i>\\format[HTMLChars]{\\journal}</i> \\end{journal} \\begin{volume}, Vol. \\volume\\end{volume}\\begin{series}<BR>\\format[HTMLChars]{\\series}\\end{series}\\begin{number}, No. \\format[HTMLChars]{\\number}\\end{number}__NEWLINE__" +
            "\\begin{school} \\format[HTMLChars]{\\school}, \\end{school}__NEWLINE__" +
            "\\begin{institution} <em>\\format[HTMLChars]{\\institution}, </em>\\end{institution}__NEWLINE__" +
            "\\begin{publisher}<BR>\\format[HTMLChars]{\\publisher}\\end{publisher}\\begin{location}: \\format[HTMLChars]{\\location} \\end{location}__NEWLINE__" +
            "\\begin{pages}<BR> p. \\format[FormatPagesForHTML]{\\pages}\\end{pages}__NEWLINE__" +
            "\\begin{doi}<BR>doi <a href=\"https://doi.org/\\format[DOIStrip]{\\doi}\">\\format[DOIStrip]{\\doi}</a>\\end{doi}__NEWLINE__" +
            "\\begin{url}<BR>URL <a href=\"\\url\">\\url</a>\\end{url}__NEWLINE__" +
            "\\begin{abstract}<BR><BR><b>Abstract: </b>\\format[LatexToUnicode,HTMLChars]{\\abstract} \\end{abstract}__NEWLINE__" +
            "\\begin{owncitation}<BR><BR><b>Own citation: </b>\\format[HTMLChars]{\\owncitation} \\end{owncitation}__NEWLINE__" +
            "\\begin{comment}<BR><BR><b>Comment: </b>\\format[Markdown,HTMLChars(keepCurlyBraces)]{\\comment}\\end{comment}__NEWLINE__" +
            "</font>__NEWLINE__";

    /// Stands in for a line break where the text is stored in a single-line preference value.
    private static final String NEWLINE_MARKER = "__NEWLINE__";

    private static final Logger LOGGER = LoggerFactory.getLogger(TextBasedPreviewLayout.class);
    private @Nullable Layout layout;
    private String name;
    private String text;
    private final String id;
    private final LayoutFormatterPreferences layoutFormatterPreferences;
    private final JournalAbbreviationRepository abbreviationRepository;

    private TextBasedPreviewLayout(CustomizedPreviewStyle style,
                                   LayoutFormatterPreferences layoutFormatterPreferences,
                                   JournalAbbreviationRepository abbreviationRepository) {
        this.id = style.id();
        setName(style.name());
        this.layoutFormatterPreferences = layoutFormatterPreferences;
        this.abbreviationRepository = abbreviationRepository;
        setText(style.text());
    }

    private TextBasedPreviewLayout(Layout layout) {
        this.layout = layout;
        this.layoutFormatterPreferences = LayoutFormatterPreferences.getDefault();
        this.abbreviationRepository = new JournalAbbreviationRepository();
        this.text = decodeNewlines(layout.getText());
        this.id = CustomizedPreviewStyle.newId();
        this.name = NAME;
    }

    /// Creates an editable layout from a stored customized style.
    public static TextBasedPreviewLayout fromStyle(@NonNull CustomizedPreviewStyle style,
                                                   @NonNull LayoutFormatterPreferences preferences,
                                                   @NonNull JournalAbbreviationRepository repository) {
        return new TextBasedPreviewLayout(style, preferences, repository);
    }

    /// Wraps an already parsed layout for display only, e.g. the reference format of an OpenOffice style.
    /// It gets a fresh id and is not meant to be stored.
    public static TextBasedPreviewLayout fromLayout(@NonNull Layout layout) {
        return new TextBasedPreviewLayout(layout);
    }

    public CustomizedPreviewStyle toStyle() {
        return new CustomizedPreviewStyle(id, name, text);
    }

    public static String encodeNewlines(String text) {
        return text.replace("\n", NEWLINE_MARKER);
    }

    public static String decodeNewlines(String text) {
        return text.replace(NEWLINE_MARKER, "\n");
    }

    /// Accepts the text with real line breaks or with encoded ones (e.g. [#DEFAULT]); it is held with real ones.
    public void setText(@NonNull String text) {
        this.text = decodeNewlines(text);
        Reader reader = Reader.of(this.text);
        try {
            layout = new LayoutHelper(reader, layoutFormatterPreferences, abbreviationRepository).getLayoutFromText();
        } catch (IOException e) {
            LOGGER.error("Could not generate layout", e);
        }
    }

    @Override
    public String generatePreview(BibEntry entry, BibDatabaseContext databaseContext) {
        if (layout != null) {
            return layout.doLayout(entry, databaseContext.getDatabase());
        } else {
            return "";
        }
    }

    @Override
    public String getText() {
        return text;
    }

    @Override
    public String getName() {
        return name;
    }

    /// A blank name falls back to [#defaultName()], so all name getters agree and never return a blank name.
    public void setName(@NonNull String name) {
        this.name = name.isBlank() ? defaultName() : name;
    }

    /// Name of the built-in style. Like other localized defaults, it is stored in the language active when it was
    /// first saved.
    public static String defaultName() {
        return Localization.lang("Default");
    }

    public String getId() {
        return this.id;
    }

    @Override
    public String getShortTitle() {
        return name;
    }

    @Override
    public String getDisplayName() {
        return name;
    }

    @Override
    public String getPersistenceKey() {
        return id;
    }
}
