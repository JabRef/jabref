package org.jabref.logic.layout.format;

import org.jabref.logic.layout.LayoutFormatter;
import org.jabref.logic.util.strings.StringUtil;

public class Iso690FormatDate implements LayoutFormatter {

    @Override
    public String format(String s) {
        if (StringUtil.isBlank(s)) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        // Split only on the standalone Spanish separator "de" so words like "december" are not broken (see #18206)
        String[] date = s.trim().split("\\s+de\\s+");
        if (date.length == 1) { // Year only
            sb.append(date[0].trim());
        } else if (date.length == 2) { // First part is month, second part is year
            // Convert to year-month format
            sb.append(date[1].trim()).append('-').append(date[0].trim());
        } else if (date.length == 3) {
            // First part is day, second part is month, third part is year
            // Convert to year-month-day format
            sb.append(date[2].trim()).append('-').append(date[1].trim()).append('-').append(date[0].trim());
        } else {
            return s.trim();
        }
        return sb.toString(); // Return the formatted date string
    }
}
