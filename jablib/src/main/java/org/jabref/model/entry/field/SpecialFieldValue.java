package org.jabref.model.entry.field;

import java.util.Optional;

import org.jabref.model.entry.Keyword;

import org.jspecify.annotations.Nullable;

public enum SpecialFieldValue {

    PRINTED("printed"),

    CLEAR_PRIORITY,
    PRIORITY_HIGH("prio1"),
    PRIORITY_MEDIUM("prio2"),
    PRIORITY_LOW("prio3"),

    QUALITY_ASSURED("qualityAssured"),

    CLEAR_RANK,
    RANK_1("rank1"),
    RANK_2("rank2"),
    RANK_3("rank3"),
    RANK_4("rank4"),
    RANK_5("rank5"),

    CLEAR_READ_STATUS,
    READ("read"),
    SKIMMED("skimmed"),
    RELEVANT("relevant");

    private final @Nullable Keyword keyword;

    SpecialFieldValue() {
        this.keyword = null;
    }

    /// @param keyword the keyword stored in BibTeX's keywords field
    SpecialFieldValue(String keyword) {
        this.keyword = new Keyword(keyword);
    }

    public static SpecialFieldValue getRating(int ranking) {
        return switch (ranking) {
            case 0 ->
                    CLEAR_RANK;
            case 1 ->
                    RANK_1;
            case 2 ->
                    RANK_2;
            case 3 ->
                    RANK_3;
            case 4 ->
                    RANK_4;
            case 5 ->
                    RANK_5;
            default ->
                    throw new UnsupportedOperationException(ranking + "is not a valid ranking");
        };
    }

    public Optional<Keyword> getKeyword() {
        return Optional.ofNullable(keyword);
    }

    public Optional<String> getFieldValue() {
        return getKeyword().map(Keyword::toString);
    }

    public int toRating() {
        return switch (this) {
            case CLEAR_RANK ->
                    0;
            case RANK_1 ->
                    1;
            case RANK_2 ->
                    2;
            case RANK_3 ->
                    3;
            case RANK_4 ->
                    4;
            case RANK_5 ->
                    5;
            default ->
                    throw new UnsupportedOperationException(this + "is not a valid ranking");
        };
    }
}
