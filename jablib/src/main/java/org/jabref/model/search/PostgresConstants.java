package org.jabref.model.search;

import java.util.List;

public enum PostgresConstants {
    BIB_FIELDS_SCHEME("bib_fields"),
    SPLIT_TABLE_SUFFIX("_split_values"),
    ENTRY_ID("entryid"),
    FIELD_NAME("field_name"),
    FIELD_SUPPORTS_LATEX("field_supports_latex"),
    FIELD_VALUE_LITERAL("field_value_literal"), // contains the value as-is
    FIELD_VALUE_TRANSFORMED("field_value_transformed"); // contains the value transformed for better querying

    public static final List<String> POSTGRES_FUNCTIONS = List.of(
            // HTML highlighting function
            """
                        CREATE OR REPLACE FUNCTION regexp_mark(string text, pattern text)
                            RETURNS text
                            LANGUAGE plpgsql
                        AS
                        $$
                        BEGIN
                            RETURN regexp_replace(string, format('(%s)', pattern), '<mark style="background: orange">\\1</mark>', 'gi');
                        END
                        $$;
                    """,

            // [impl->req~entry-editor.source-tab.postgres-match-positions~1]
            """
                        CREATE OR REPLACE FUNCTION regexp_positions(string text, pattern text, OUT start_pos integer, OUT end_pos integer)
                            RETURNS SETOF RECORD
                            LANGUAGE plpgsql
                            STRICT
                        AS
                        $$
                        DECLARE
                            marker text := chr(1) || chr(2);
                            piece text;
                            piece_length integer;
                            chars_before integer := 0;
                            is_match boolean := true;
                        BEGIN
                            -- Choose a marker absent from the source with no self-overlap across piece boundaries.
                            WHILE strpos(string, marker) > 0 LOOP
                                marker := marker || repeat(chr(2), char_length(marker) - 1);
                            END LOOP;

                            -- Mark the exact matches in a single regex pass, preserving the original text.
                            FOREACH piece IN ARRAY string_to_array(regexp_replace(string, pattern, marker || E'\\\\&' || marker, 'gi'), marker) LOOP
                                -- The first piece precedes the first match. Consecutive matches have an empty gap.
                                is_match := NOT is_match;
                                CONTINUE WHEN piece = '';
                                piece_length := char_length(piece);
                                IF is_match THEN
                                    start_pos := chars_before + 1;
                                    end_pos := chars_before + piece_length;
                                    RETURN NEXT;
                                END IF;
                                chars_before := chars_before + piece_length;
                            END LOOP;
                        END
                        $$;
                    """
    );

    private final String value;

    PostgresConstants(String value) {
        this.value = value;
    }

    public static String getMainTableSchemaReference(String mainTable) {
        return BIB_FIELDS_SCHEME + ".\"" + mainTable + "\"";
    }

    /// Generates the schema reference for the split table, which is used to store multi-value fields (e.g., authors, keywords)
    /// in a normalized form to facilitate efficient querying and indexing of the data.
    public static String getSplitTableSchemaReference(String mainTable) {
        return BIB_FIELDS_SCHEME + ".\"" + mainTable + SPLIT_TABLE_SUFFIX + "\"";
    }

    @Override
    public String toString() {
        return value;
    }
}
