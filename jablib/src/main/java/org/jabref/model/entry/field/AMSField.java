package org.jabref.model.entry.field;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

public enum AMSField implements Field {

    FJOURNAL("fjournal");

    private final String name;
    private final EnumSet<FieldProperty> properties;

    AMSField(String name) {
        this.name = name;
        this.properties = EnumSet.noneOf(FieldProperty.class);
    }

    AMSField(String name, FieldProperty first, FieldProperty... rest) {
        this.name = name;
        this.properties = EnumSet.of(first, rest);
    }

    /// `type` is unused: AMS fields apply to every entry type. The parameter keeps the signature aligned with the other field enums.
    public static <T> Optional<AMSField> fromName(@Nullable T type, String name) {
        return Arrays.stream(AMSField.values())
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
