package org.jabref.logic.layout.format;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jabref.logic.importer.util.FileFieldParser;
import org.jabref.logic.layout.ParamLayoutFormatter;
import org.jabref.logic.os.OS;
import org.jabref.logic.util.StandardFileType;
import org.jabref.model.entry.LinkedFile;

/// Export formatter that handles the file link list of JabRef 2.3 and later, by
/// selecting the first file link, if any, specified by the field.
public class FileLink implements ParamLayoutFormatter {

    private static final Pattern RIS_LINE_BREAK = Pattern.compile("\\R");

    private final List<Path> fileDirectories;
    private Optional<String> fileType = Optional.empty();

    public FileLink(List<Path> fileDirectories) {
        this.fileDirectories = fileDirectories;
    }

    @Override
    public String format(String field) {
        return formatLinks(field, fileType).findFirst().orElse("");
    }

    // [impl->req~ris.pdf-link-export~1]
    public String formatRisPdfLinks(String field) {
        return formatLinks(field, Optional.of(StandardFileType.PDF.getName()))
                .filter(link -> !RIS_LINE_BREAK.matcher(link).find())
                .map(link -> "L1  - " + link.replace(";", "\\;"))
                .collect(Collectors.joining(OS.NEWLINE));
    }

    private Stream<String> formatLinks(String field, Optional<String> selectedType) {
        return FileFieldParser.parse(field).stream()
                              .filter(link -> selectedType.map(type -> link.getFileType().equalsIgnoreCase(type)).orElse(true))
                              .map(this::resolveLink);
    }

    private String resolveLink(LinkedFile link) {
        return link.findIn(fileDirectories)
                   .map(path -> path.normalize().toString())
                   .orElse(link.getLink());
    }

    /// This method is called if the layout file specifies an argument for this
    /// formatter. We use it as an indicator of which file type we should look for.
    ///
    /// @param arg The file type.
    @Override
    public void setArgument(String arg) {
        fileType = Optional.of(arg);
    }
}
