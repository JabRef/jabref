package org.jabref.logic.integrity;

import java.io.IOException;
import java.io.StringWriter;
import java.util.List;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IntegrityCheckResultCsvWriterTest {

    @Test
    void writesHeaderAndFindings() throws IOException {
        BibEntry entry = new BibEntry().withCitationKey("Einstein1905");
        StringWriter output = new StringWriter();

        new IntegrityCheckResultCsvWriter(output, List.of(new IntegrityMessage("should be normalized", entry, StandardField.MONTH)))
                .writeFindings();

        assertEquals("Citation Key,Field,Message\r\nEinstein1905,Month,should be normalized\r\n", output.toString());
    }
}
