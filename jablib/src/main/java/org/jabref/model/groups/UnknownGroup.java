package org.jabref.model.groups;

import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.Nullable;

/// A group of a type that this version of JabRef does not know, for example written by a newer version.
///
/// It keeps its place in the group tree and its serialized form, so that saving the library does not lose it.
public class UnknownGroup extends AbstractGroup {

    private final String serializedGroup;

    /// @param name            the name for display only, as it can only be guessed from the serialized form
    /// @param serializedGroup the group as read from the library, including the type prefix
    public UnknownGroup(String name, String serializedGroup) {
        super(name, GroupHierarchyType.INDEPENDENT);
        this.serializedGroup = serializedGroup;
    }

    public String getSerializedGroup() {
        return serializedGroup;
    }

    /// The matching rule is unknown, so no entry is reported as a member.
    @Override
    public boolean contains(BibEntry entry) {
        return false;
    }

    @Override
    public boolean isDynamic() {
        return false;
    }

    @Override
    public AbstractGroup deepCopy() {
        return new UnknownGroup(getName(), serializedGroup);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        return o instanceof UnknownGroup other && serializedGroup.equals(other.serializedGroup);
    }

    @Override
    public int hashCode() {
        return serializedGroup.hashCode();
    }
}
