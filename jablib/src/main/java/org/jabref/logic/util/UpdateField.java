package org.jabref.logic.util;

import java.util.Collection;
import java.util.Optional;

import org.jabref.logic.preferences.OwnerPreferences;
import org.jabref.logic.preferences.TimestampPreferences;
import org.jabref.model.FieldChange;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;

public class UpdateField {

    private UpdateField() {
    }

    /// Updating a field will result in the entry being reformatted on save
    public static Optional<FieldChange> updateField(BibEntry be, Field field, String newValue) {
        return updateField(be, field, newValue, false);
    }

    /// Updating a non-displayable field does not result in the entry being reformatted on save
    public static Optional<FieldChange> updateNonDisplayableField(BibEntry be, Field field, String newValue) {
        boolean changed = be.hasChanged();
        Optional<FieldChange> fieldChange = updateField(be, field, newValue, false);
        be.setChanged(changed);
        return fieldChange;
    }

    /// Undoable change of field value
    ///
    /// @param newValue                  the value to set, an empty value removes the field
    /// @param nullFieldIfValueIsTheSame If true the field value is removed when the current value is equals to newValue
    public static Optional<FieldChange> updateField(BibEntry be, Field field, String newValue,
                                                    Boolean nullFieldIfValueIsTheSame) {
        boolean isTheSame = be.getField(field).filter(newValue::equals).isPresent();
        return nullFieldIfValueIsTheSame && isTheSame ? be.clearField(field) : be.setField(field, newValue);
    }

    private static void setAutomaticFields(BibEntry entry, boolean setOwner, String owner, boolean setTimeStamp, String timeStamp) {
        // Set owner field if this option is enabled:
        if (setOwner) {
            // Set owner field to default value
            entry.setField(StandardField.OWNER, owner);
        }

        if (setTimeStamp) {
            entry.setField(StandardField.CREATIONDATE, timeStamp);
        }
    }

    /// Sets empty or non-existing owner fields of bibtex entries inside a List to a specified default value. Timestamp
    /// field is also set. Preferences are checked to see if these options are enabled.
    public static void setAutomaticFields(Collection<BibEntry> entries, OwnerPreferences ownerPreferences, TimestampPreferences timestampPreferences) {
        boolean globalSetOwner = ownerPreferences.shouldUseOwner();
        boolean setTimeStamp = timestampPreferences.shouldAddCreationDate();

        // Do not need to do anything if all options are disabled
        if (!(globalSetOwner || setTimeStamp)) {
            return;
        }

        String defaultOwner = ownerPreferences.getDefaultOwner();
        boolean overwriteOwner = ownerPreferences.shouldOverwriteOwner();
        String timestamp = timestampPreferences.now();

        for (BibEntry curEntry : entries) {
            boolean setOwner = globalSetOwner && (overwriteOwner || (!curEntry.hasField(StandardField.OWNER)));
            setAutomaticFields(curEntry, setOwner, defaultOwner, setTimeStamp, timestamp);
        }
    }
}
