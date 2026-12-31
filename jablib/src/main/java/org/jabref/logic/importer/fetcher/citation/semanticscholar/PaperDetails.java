package org.jabref.logic.importer.fetcher.citation.semanticscholar;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import com.google.gson.annotations.SerializedName;
import org.jspecify.annotations.Nullable;

public class PaperDetails {
    private static final String ARXIV_DOI_PREFIX = "10.48550/arXiv.";

    // Gson sets the fields directly, and the API may omit a value or send it as null
    private @Nullable String paperId;
    private @Nullable String title;
    private @Nullable String year;

    @SerializedName("abstract")
    private @Nullable String abstr;
    private @Nullable String url;
    private int citationCount;
    private int referenceCount;
    private @Nullable List<AuthorResponse> authors;
    private @Nullable List<String> publicationTypes;
    private @Nullable Map<String, String> externalIds;

    public Optional<String> getPaperId() {
        return Optional.ofNullable(paperId);
    }

    public void setPaperId(String paperId) {
        this.paperId = paperId;
    }

    public Optional<String> getTitle() {
        return Optional.ofNullable(title);
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Optional<String> getYear() {
        return Optional.ofNullable(year);
    }

    public void setYear(String year) {
        this.year = year;
    }

    public Optional<String> getAbstract() {
        return Optional.ofNullable(abstr);
    }

    public void setAbstract(String abstr) {
        this.abstr = abstr;
    }

    public Optional<String> getURL() {
        return Optional.ofNullable(url);
    }

    public void setURL(String url) {
        this.url = url;
    }

    public int getCitationCount() {
        return citationCount;
    }

    public void setCitationCount(int citationCount) {
        this.citationCount = citationCount;
    }

    public int getReferenceCount() {
        return referenceCount;
    }

    public void setReferenceCount(int referenceCount) {
        this.referenceCount = referenceCount;
    }

    public List<AuthorResponse> getAuthors() {
        return Objects.requireNonNullElse(authors, List.of());
    }

    public String getPublicationType() {
        if (publicationTypes == null || publicationTypes.isEmpty()) {
            return "Misc";
        }
        if (publicationTypes.contains("Conference")) {
            return "InProceedings";
        } else if (publicationTypes.contains("JournalArticle")) {
            return "Article";
        } else {
            return switch (publicationTypes.getFirst()) {
                case "Review" ->
                        "Misc";
                case "CaseReport" ->
                        "Report";
                case "ClinicalTrial" ->
                        "Report";
                case "Dataset" ->
                        "Dataset";
                case "Editorial" ->
                        "Misc";
                case "LettersAndComments" ->
                        "Misc";
                case "MetaAnalysis" ->
                        "Article";
                case "News" ->
                        "Misc";
                case "Study" ->
                        "Article";
                case "Book" ->
                        "Book";
                case "BookSection" ->
                        "InBook";
                default ->
                        "Misc";
            };
        }
    }

    public Optional<String> getDOI() {
        // Some ArXiv articles don't return the DOI, even though it's easy to obtain from the ArXiv ID
        return getExternalId("DOI")
                .or(() -> getExternalId("ArXiv").map(arXivId -> ARXIV_DOI_PREFIX + arXivId));
    }

    private Optional<String> getExternalId(String type) {
        return Optional.ofNullable(externalIds).map(ids -> ids.get(type));
    }

    public BibEntry toBibEntry() {
        BibEntry bibEntry = new BibEntry();
        getTitle().ifPresent(title -> bibEntry.setField(StandardField.TITLE, title));
        getYear().ifPresent(year -> bibEntry.setField(StandardField.YEAR, year));

        String authors = getAuthors().stream()
                                     .map(AuthorResponse::getName)
                                     .flatMap(Optional::stream)
                                     .collect(Collectors.joining(" and "));
        bibEntry.setField(StandardField.AUTHOR, authors);

        bibEntry.setType(StandardEntryType.valueOf(getPublicationType()));

        getDOI().ifPresent(doi -> bibEntry.setField(StandardField.DOI, doi));
        getURL().ifPresent(url -> bibEntry.setField(StandardField.URL, url));
        getAbstract().ifPresent(abstr -> bibEntry.setField(StandardField.ABSTRACT, abstr));

        return bibEntry;
    }

    @Override
    public String toString() {
        return "PaperDetails{" +
                "paperId='" + paperId + '\'' +
                ", title='" + title + '\'' +
                ", year='" + year + '\'' +
                ", citationCount=" + citationCount +
                ", referenceCount=" + referenceCount +
                '}';
    }
}
