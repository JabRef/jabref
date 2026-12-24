package org.jabref.model.entry.field;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;

import org.jabref.model.entry.types.BiblatexSoftwareEntryType;
import org.jabref.model.entry.types.StandardEntryType;

import org.jspecify.annotations.Nullable;

public enum BiblatexSoftwareField implements Field {

    HALID("hal_id"),
    HALVERSION("hal_version"),
    INTRODUCEDIN("introducedin"),
    LICENSE("license"),
    RELATEDTYPE("relatedtype"),
    RELATEDSTRING("relatedstring"),
    REPOSITORY("repository"),
    SWHID("swhid");

    private final String name;
    private final EnumSet<FieldProperty> properties;

    BiblatexSoftwareField(String name) {
        this.name = name;
        this.properties = EnumSet.noneOf(FieldProperty.class);
    }

    BiblatexSoftwareField(String name, FieldProperty first, FieldProperty... rest) {
        this.name = name;
        this.properties = EnumSet.of(first, rest);
    }

    public static <T> Optional<BiblatexSoftwareField> fromName(@Nullable T type, String name) {
        if (!(type instanceof BiblatexSoftwareEntryType || StandardEntryType.Software == type)) {
            return Optional.empty();
        }
        return Arrays.stream(BiblatexSoftwareField.values())
                     .filter(field -> field.getName().equalsIgnoreCase(name))
                     .findAny();
    }

    @Override
    public EnumSet<FieldProperty> getProperties() {
        return properties;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public boolean isStandardField() {
        return false;
    }
}
