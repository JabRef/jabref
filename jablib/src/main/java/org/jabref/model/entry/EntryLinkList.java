package org.jabref.model.entry;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.jabref.model.database.BibDatabase;

import org.jspecify.annotations.Nullable;

public class EntryLinkList {

    public static final String SEPARATOR = ",";

    private EntryLinkList() {
    }

    public static List<ParsedEntryLink> parse(@Nullable String fieldValue, BibDatabase database) {
        List<ParsedEntryLink> result = new ArrayList<>();
        if ((fieldValue != null) && !fieldValue.isEmpty()) {
            String[] entries = fieldValue.split(SEPARATOR);
            for (String entry : entries) {
                result.add(new ParsedEntryLink(entry, database));
            }
        }
        return result;
    }

    public static String serialize(List<ParsedEntryLink> list) {
        return list.stream().map(ParsedEntryLink::getKey).collect(Collectors.joining(SEPARATOR));
    }
}
