package org.jabref.logic.msbib;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

public class PageNumbers {
    private static final Pattern PAGE_PATTERN = Pattern.compile("\\s*(\\d+)\\s*-{1,2}\\s*(\\d+)\\s*");
    private final String pages;

    public PageNumbers(String pages) {
        this.pages = pages;
    }

    public Element getDOMrepresentation(Document document) {
        Element result = document.createElement("extent");
        result.setAttribute("unit", "page");
        Matcher matcher = PAGE_PATTERN.matcher(pages);
        if (matcher.matches()) {
            Element start = document.createElement("start");
            Element end = document.createElement("end");
            start.appendChild(document.createTextNode(String.valueOf(Integer.parseInt(matcher.group(1)))));
            end.appendChild(document.createTextNode(String.valueOf(Integer.parseInt(matcher.group(2)))));
            result.appendChild(start);
            result.appendChild(end);
        } else {
            result.appendChild(document.createTextNode(pages));
        }
        return result;
    }

    public String toString(String separator) {
        Matcher matcher = PAGE_PATTERN.matcher(pages);
        if (matcher.matches()) {
            return Integer.parseInt(matcher.group(1)) + separator + Integer.parseInt(matcher.group(2));
        }
        return pages;
    }

    @Override
    public String toString() {
        return toString("-");
    }
}
