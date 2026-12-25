package org.jabref.logic.preview;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jabref.latexconv.ConversionOptions;
import org.jabref.latexconv.LatexConv;
import org.jabref.logic.bibtex.FieldWriter;
import org.jabref.logic.bst.BstVM;
import org.jabref.logic.cleanup.ConvertToBibtexCleanup;
import org.jabref.logic.formatter.bibtexfields.RemoveNewlinesFormatter;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.openoffice.bst.BSTFormatUtils;
import org.jabref.logic.openoffice.bst.BstStyle;
import org.jabref.logic.util.StandardFileType;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.strings.LatexToUnicodeAdapter;

import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@NullMarked
public final class BstPreviewLayout implements PreviewLayout {

    private static final Logger LOGGER = LoggerFactory.getLogger(BstPreviewLayout.class);

    private static final Pattern COMMENT_PATTERN = Pattern.compile("%.*");
    private static final Pattern BIBITEM_PATTERN = Pattern.compile("\\\\bibitem[{][^}]*[}]");
    private static final Pattern BIBITEM_START_PATTERN = Pattern.compile("(\\\\bibitem)(?![a-zA-Z])");
    private static final Pattern LATEX_COMMAND_PATTERN = Pattern.compile("(?m)^\\\\.*$");
    private static final Pattern MULTIPLE_SPACES_PATTERN = Pattern.compile("  +");
    private static final Pattern TRAILING_COMMAND_PATTERN = Pattern.compile("(?<!\\\\)\\\\[a-zA-Z]+$");
    private static final Set<String> FORMATTING_ARGUMENT_COMMANDS = Set.of(
            "emph", "enquote", "mkbibemph", "mkbibquote", "textbf", "textit", "textrm", "textsc", "textsf", "textsl",
            "textsubscript", "textsuperscript", "texttt");

    private static final String TEX_DIMENSION = "[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:pt|pc|in|bp|cm|mm|dd|cc|sp|em|ex)";
    private static final Pattern HORIZONTAL_SKIP_PATTERN = Pattern.compile("(?<!\\\\)\\\\hskip\\s*" + TEX_DIMENSION
            + "(?:\\s+plus\\s+" + TEX_DIMENSION + ")?(?:\\s+minus\\s+" + TEX_DIMENSION + ")?\\s*\\\\relax(?![a-zA-Z])");

    /// Protect both exporter-style `{{$...$}}` and grouped `\(...\)` math before BST case conversion.
    private static final Pattern BRACED_MATH_COMMAND_PATTERN = Pattern.compile("\\{\\{\\$[^$]+\\$\\}\\}|\\{\\\\\\(.+?\\\\\\)\\}");
    private static final ConversionOptions PREVIEW_OPTIONS = ConversionOptions.defaults()
            .withUnknownCommandPolicy(ConversionOptions.UnknownCommandPolicy.UNWRAP_OR_NAME);

    private final Path path;
    private String source;
    private final String name;
    @Nullable private BstVM bstVM;
    @Nullable private String error;

    /// Private constructor used by [of(BstStyle)] for pre-built internal styles.
    private BstPreviewLayout(Path path, String source, @Nullable BstVM bstVM, @Nullable String error) {
        this.path = path;
        this.source = source;
        this.name = path.getFileName().toString();
        this.bstVM = bstVM;
        this.error = error;
    }

    public BstPreviewLayout(Path path) {
        this.path = path;
        try {
            this.source = String.join("\n", Files.readAllLines(path));
        } catch (IOException e) {
            LOGGER.error("Error reading file", e);
            this.source = "";
        }

        name = path.getFileName().toString();
        if (!Files.exists(path)) {
            LOGGER.error("File {} not found", path.toAbsolutePath());
            error = Localization.lang("Error opening file '%0'", path.toString());
            return;
        }
        try {
            bstVM = new BstVM(path);
        } catch (IOException e) {
            LOGGER.error("Could not read {}.", path.toAbsolutePath(), e);
            error = Localization.lang("Error opening file '%0'", path.toString());
        } catch (ParseCancellationException e) {
            LOGGER.warn("Could not parse BST style for preview: {}", path.toAbsolutePath(), e);
            error = Localization.lang("Error parsing file '%0'", path.toString());
        }
    }

    /// Creates a [BstPreviewLayout] for the given [BstStyle], supporting both internal
    /// (classpath) and external (filesystem) styles.
    public static BstPreviewLayout of(BstStyle style) {
        if (style.getFilePath() != null) {
            return new BstPreviewLayout(style.getFilePath());
        }
        // Internal style: read content from the classpath resource
        String resourcePath = style.getPath();
        String styleName = style.getName();
        try (InputStream is = BstPreviewLayout.class.getResourceAsStream(resourcePath)) {
            if (is == null) {
                String err = Localization.lang("Error opening file '%0'", styleName);
                return new BstPreviewLayout(Path.of(styleName), "", null, err);
            }
            String source = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            BstVM vm = new BstVM(source);
            return new BstPreviewLayout(Path.of(styleName), source, vm, null);
        } catch (IOException e) {
            LOGGER.error("Could not load internal BST style for preview: {}", resourcePath, e);
            return new BstPreviewLayout(Path.of(styleName), "", null,
                    Localization.lang("Error opening file '%0'", styleName));
        } catch (ParseCancellationException e) {
            LOGGER.warn("Could not parse internal BST style for preview: {}", resourcePath, e);
            return new BstPreviewLayout(Path.of(styleName), "", null,
                    Localization.lang("Error parsing file '%0'", styleName));
        }
    }

    @Override
    public String generatePreview(BibEntry originalEntry, BibDatabaseContext databaseContext) {
        if (error != null) {
            return error;
        }

        if (bstVM == null) {
            return "";
        }

        // Ensure that the entry is of BibTeX format (and do not modify the original entry)
        BibEntry entry = new BibEntry(originalEntry);
        new ConvertToBibtexCleanup().cleanup(entry);
        repairPreviewBraces(entry);
        convertBracedMathToUnicode(entry);
        String result = bstVM.renderWithoutPreamble(List.of(entry), databaseContext.getDatabase());
        // Only one entry is rendered, so anything before its \bibitem is preamble (e.g., \providecommand in amsalpha.bst)
        result = COMMENT_PATTERN.matcher(result).replaceAll("");
        Matcher bibitemStart = BIBITEM_START_PATTERN.matcher(result);
        if (!bibitemStart.find()) {
            // The style wrote no entry (e.g., it does not know the entry type), so there is nothing to show
            return "";
        }
        result = result.substring(bibitemStart.start(1));
        result = BSTFormatUtils.stripBibliographyStructure(result);
        // Citation keys are structural, not part of the rendered entry.
        result = BIBITEM_PATTERN.matcher(result).replaceAll("");
        // We want to replace \\newblock by a space instead of completely removing it
        result = result.replace("\\newblock", " ");
        // Remove all latex commands statements - assumption: command in a separate line
        result = LATEX_COMMAND_PATTERN.matcher(result).replaceAll("");
        // IEEEtran emits TeX glue between the proceedings title and publisher, not printable dimensions.
        result = HORIZONTAL_SKIP_PATTERN.matcher(result).replaceAll(" ");
        result = new RemoveNewlinesFormatter().format(result);
        // HTML keeps emphasis searchable instead of using mathematical Unicode letters.
        // [impl->adr~use-latex-conv-for-bst-previews~1]
        result = LatexConv.toHtml(result, PREVIEW_OPTIONS);
        result = result.replace("``", "\"");
        result = result.replace("''", "\"");

        result = MULTIPLE_SPACES_PATTERN.matcher(result.trim()).replaceAll(" ");
        return result;
    }

    private static void repairPreviewBraces(BibEntry entry) {
        for (Map.Entry<Field, String> field : Map.copyOf(entry.getFieldMap()).entrySet()) {
            String repaired = repairPreviewBraces(field.getValue());
            if (!repaired.equals(field.getValue())) {
                entry.setField(field.getKey(), repaired);
            }
        }
    }

    /// FieldWriter would escape orphan grouping braces before BST rendering. Discard those broken
    /// groups instead, without confusing them with deliberately escaped literal braces.
    private static String repairPreviewBraces(String value) {
        String sanitized = FieldWriter.sanitizeUnbalancedBraces(value);
        if (value.equals(sanitized)) {
            return value;
        }
        StringBuilder repaired = new StringBuilder();
        int sanitizedIndex = 0;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character != sanitized.charAt(sanitizedIndex)) {
                Matcher command = TRAILING_COMMAND_PATTERN.matcher(repaired);
                if (command.find()) {
                    if (character == '{' && FORMATTING_ARGUMENT_COMMANDS.contains(command.group().substring(1))) {
                        repaired.setLength(command.start());
                    } else if (!LatexToUnicodeAdapter.format(command.group()).contains("\\")) {
                        // An empty group terminates a known control word without adding visible whitespace.
                        repaired.append("{}");
                    } else {
                        repaired.append(' ');
                    }
                }
                sanitizedIndex += 2;
            } else {
                repaired.append(character);
                sanitizedIndex++;
            }
        }
        return repaired.toString();
    }

    /// Replaces protected dollar or round-delimited math in all fields by Unicode wrapped in braces.
    /// The entry is modified in place, so it has to be a copy.
    ///
    /// Rendering math only after the BST engine would be too late to recover the original case.
    ///
    /// The braces around the result are required: they keep `BstCaseChanger` from lowercasing the
    /// symbol (Σ would become σ). This is also the reason [BibEntry#getFieldLatexFree] cannot be used
    /// here -- it resolves the LaTeX, but does not add the protecting braces.
    ///
    /// Commands that cannot be resolved are kept as they are: [LatexToUnicodeAdapter#format] returns
    /// its (NFC-normalized) input if parsing fails, so replacing unconditionally would corrupt them.
    private static void convertBracedMathToUnicode(BibEntry entry) {
        for (Map.Entry<Field, String> field : Map.copyOf(entry.getFieldMap()).entrySet()) {
            Matcher matcher = BRACED_MATH_COMMAND_PATTERN.matcher(field.getValue());
            StringBuilder converted = new StringBuilder();
            boolean anyConversion = false;
            while (matcher.find()) {
                String unicode = LatexToUnicodeAdapter.format(matcher.group());
                if (unicode.contains("\\")) {
                    matcher.appendReplacement(converted, Matcher.quoteReplacement(matcher.group()));
                    continue;
                }
                matcher.appendReplacement(converted, Matcher.quoteReplacement("{" + unicode + "}"));
                anyConversion = true;
            }
            if (anyConversion) {
                matcher.appendTail(converted);
                entry.setField(field.getKey(), converted.toString());
            }
        }
    }

    @Override
    public String getDisplayName() {
        return name;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getShortTitle() {
        return name;
    }

    @Override
    public String getText() {
        return source;
    }

    @Override
    public String getPersistenceKey() {
        return name;
    }

    /// Checks if the given style file is a BST file by checking the extension
    public static boolean isBstStyleFile(String styleFile) {
        return StandardFileType.BST.getExtensions().stream().anyMatch(styleFile::endsWith);
    }

    public Path getFilePath() {
        return path;
    }
}
