package org.jabref.model.openoffice.ootext;

/// Text with HTML-like markup interpreted by [org.jabref.logic.openoffice.uno.OOTextWriter].
///
/// Some of the tags can be added using OOFormat methods. Others come from the layout engine, either by interpreting LaTeX markup or from settings in the jstyle file.
public class OOText {

    private final String data;

    private OOText(String data) {
        this.data = data;
    }

    public static OOText fromString(String string) {
        return new OOText(string);
    }

    public static String toString(OOText ootext) {
        return ootext.data;
    }

    @Override
    public String toString() {
        return data;
    }

    @Override
    public boolean equals(Object object) {
        if (object == this) {
            return true;
        }

        if (!(object instanceof OOText other)) {
            return false;
        }

        return data.equals(other.data);
    }

    @Override
    public int hashCode() {
        return data.hashCode();
    }
}
