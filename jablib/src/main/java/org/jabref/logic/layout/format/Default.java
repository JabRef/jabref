package org.jabref.logic.layout.format;

import org.jabref.logic.layout.ParamLayoutFormatter;

/// Layout formatter that puts in a default value (given as argument) if the field is empty.
public class Default implements ParamLayoutFormatter {

    private String defValue = "";

    @Override
    public void setArgument(String arg) {
        this.defValue = arg;
    }

    @Override
    public String format(String fieldText) {
        return fieldText.isEmpty() ? defValue : fieldText;
    }
}
