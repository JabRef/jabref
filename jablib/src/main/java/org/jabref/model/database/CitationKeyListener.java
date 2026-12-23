package org.jabref.model.database;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.ListIterator;

import org.jabref.model.database.event.EntriesRemovedEvent;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldProperty;
import org.jabref.model.entry.field.InternalField;

import com.google.common.eventbus.Subscribe;

/// Updates references of citation keys if the citation key of an entry is changed.
public class CitationKeyListener {

    private final BibDatabase database;

    public CitationKeyListener(BibDatabase database) {
        this.database = database;
    }

    @Subscribe
    public void listen(FieldChangedEvent event) {
        if (event.getField().equals(InternalField.KEY_FIELD)) {
            // Without an old key nothing can link to the entry yet, so there is nothing to update.
            if (!event.getOldValue().isEmpty()) {
                updateEntryLinks(event.getOldValue(), event.getNewValue());
            }
        }
    }

    @Subscribe
    public void listen(EntriesRemovedEvent event) {
        if (event.getEntriesEventSource() == EntriesEventSource.ENTRY_REPLACEMENT) {
            return;
        }
        event.getBibEntries()
             .forEach(entry -> entry.getCitationKey()
                                    .ifPresent(oldkey -> updateEntryLinks(oldkey, "")));
    }

    private void updateEntryLinks(String oldKey, String newKey) {
        List<BibEntry> affectedEntries = database.getEntriesForCitationKey(oldKey);
        for (BibEntry entry : affectedEntries) {
            entry.getFields(field -> field.getProperties().contains(FieldProperty.SINGLE_ENTRY_LINK))
                 .forEach(field -> {
                     String fieldContent = entry.getField(field).orElseThrow();
                     replaceSingleKeyInField(newKey, oldKey, entry, field, fieldContent);
                 });
            entry.getFields(field -> field.getProperties().contains(FieldProperty.MULTIPLE_ENTRY_LINK))
                 .forEach(field -> {
                     String fieldContent = entry.getField(field).orElseThrow();
                     replaceKeyInMultiplesKeyField(entry, field, fieldContent, oldKey, newKey);
                 });
        }
    }

    /// Updates every occurrence of the old key in a comma-separated link field.
    /// Citation lookup ignores whitespace around each key. Matching the trimmed token gives renames the same
    /// behavior while preserving the original spacing of the field.
    ///
    /// @param newKey the replacement key, or an empty string to remove matching tokens
    private void replaceKeyInMultiplesKeyField(BibEntry entry, Field field, String fieldContent, String oldKey, String newKey) {
        List<String> keys = new ArrayList<>(Arrays.asList(fieldContent.split(BibEntry.ENTRY_LINK_SEPARATOR, -1)));
        boolean found = false;
        for (ListIterator<String> iterator = keys.listIterator(); iterator.hasNext(); ) {
            String key = iterator.next();
            if (!key.trim().equals(oldKey)) {
                continue;
            }
            found = true;
            if (newKey.isEmpty()) {
                iterator.remove();
            } else {
                iterator.set(key.replace(oldKey, newKey));
            }
        }
        if (found) {
            entry.setField(field, String.join(BibEntry.ENTRY_LINK_SEPARATOR, keys));
        }
    }

    private void replaceSingleKeyInField(String newKey, String oldKey, BibEntry entry, Field field, String fieldContent) {
        if (fieldContent.equals(oldKey)) {
            entry.setField(field, newKey);
        }
    }
}
