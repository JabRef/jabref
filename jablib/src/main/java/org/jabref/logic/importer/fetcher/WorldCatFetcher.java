package org.jabref.logic.importer.fetcher;

import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.importer.ImporterPreferences;
import org.jabref.logic.importer.PagedSearchBasedParserFetcher;
import org.jabref.logic.importer.ParseException;
import org.jabref.logic.importer.Parser;
import org.jabref.logic.importer.fetcher.transformers.WorldCatQueryTransformer;
import org.jabref.logic.importer.util.JsonReader;
import org.jabref.logic.net.URLDownload;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.IEEETranEntryType;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.search.query.BaseQueryNode;

import kong.unirest.core.json.JSONArray;
import kong.unirest.core.json.JSONException;
import kong.unirest.core.json.JSONObject;
import org.apache.hc.core5.net.URIBuilder;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Searches [WorldCat](https://search.worldcat.org/) using the [WorldCat Search API v2](https://developer.api.oclc.org/wcv2).
///
/// OCLC hands out keys ("WSKey") to member libraries only, so JabRef cannot ship a key.
/// The API key in the preferences has the form `key:secret`.
/// It is exchanged for a short-lived access token using the
/// [OAuth client credentials grant](https://www.oclc.org/developer/api/keys/oauth/client-credentials-grant.en.html).
@NullMarked
public class WorldCatFetcher implements PagedSearchBasedParserFetcher, CustomizableKeyFetcher {
    public static final String FETCHER_NAME = "WorldCat";

    private static final Logger LOGGER = LoggerFactory.getLogger(WorldCatFetcher.class);

    private static final String API_URL = "https://americas.discovery.api.oclc.org/worldcat/search/v2/bibs";
    private static final String TOKEN_URL = "https://oauth.oclc.org/token";
    private static final String RECORD_URL = "https://search.worldcat.org/title/";

    private static final Pattern YEAR = Pattern.compile("\\d{4}");

    private static @Nullable Token cachedToken;

    private final ImporterPreferences importerPreferences;

    private record Token(String credentials, String value, Instant expiresAt) {
    }

    public WorldCatFetcher(ImporterPreferences importerPreferences) {
        this.importerPreferences = importerPreferences;
    }

    @Override
    public String getName() {
        return FETCHER_NAME;
    }

    @Override
    public boolean isValidKey(String apiKey) {
        try {
            requestToken(apiKey);
            return true;
        } catch (FetcherException | JSONException _) {
            return false;
        }
    }

    @Override
    public URL getURLForQuery(BaseQueryNode queryNode, int pageNumber) throws URISyntaxException, MalformedURLException {
        WorldCatQueryTransformer transformer = new WorldCatQueryTransformer();
        URIBuilder uriBuilder = createUriBuilder(transformer.transformSearchQuery(queryNode).orElse(""), pageNumber);
        transformer.getStartYear().ifPresent(startYear -> {
            int endYear = transformer.getEndYear().orElse(startYear);
            uriBuilder.addParameter("datePublished", startYear == endYear ? String.valueOf(startYear) : startYear + "-" + endYear);
        });
        return uriBuilder.build().toURL();
    }

    @Override
    public URL getURLForRawQuery(String rawQuery, int pageNumber) throws URISyntaxException, MalformedURLException {
        return createUriBuilder(rawQuery, pageNumber).build().toURL();
    }

    private URIBuilder createUriBuilder(String query, int pageNumber) throws URISyntaxException {
        return new URIBuilder(API_URL)
                .addParameter("q", query)
                .addParameter("limit", String.valueOf(getPageSize()))
                .addParameter("offset", String.valueOf(pageNumber * getPageSize()));
    }

    @Override
    public URLDownload getUrlDownload(URL url) {
        URLDownload urlDownload = new URLDownload(url);
        importerPreferences.getApiKey(FETCHER_NAME).ifPresent(credentials -> {
            try {
                urlDownload.addHeader("Authorization", "Bearer " + getAccessToken(credentials));
            } catch (FetcherException | JSONException _) {
                // Without the header, the search itself fails with "401 Unauthorized", which is shown to the user.
                // The exception is not logged, because it carries the response of the token endpoint.
                LOGGER.warn("Could not get a WorldCat access token. Check key and secret.");
            }
        });
        return urlDownload;
    }

    // [impl->req~fetchers.worldcat-wskey~1]
    private static synchronized String getAccessToken(String credentials) throws FetcherException {
        if ((cachedToken == null) || !cachedToken.credentials().equals(credentials) || Instant.now().isAfter(cachedToken.expiresAt())) {
            cachedToken = requestToken(credentials);
        }
        return cachedToken.value();
    }

    private static Token requestToken(String credentials) throws FetcherException {
        URLDownload download;
        try {
            download = new URLDownload(TOKEN_URL);
        } catch (MalformedURLException e) {
            throw new FetcherException("Malformed token URL", e);
        }
        download.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
        download.addHeader("Accept", "application/json");
        download.addHeader("Content-Type", "application/x-www-form-urlencoded");
        download.setPostData("grant_type=client_credentials&scope=wcapi%3Aview_bib");
        download.omitResponseBodyFromLog();
        JSONObject response = new JSONObject(download.asString());
        // One minute of safety margin
        Instant expiresAt = Instant.now().plusSeconds(response.optLong("expires_in", 600) - 60);
        return new Token(credentials, response.getString("access_token"), expiresAt);
    }

    @Override
    public Parser getParser() {
        return inputStream -> {
            JSONArray records = JsonReader.toJsonObject(inputStream).optJSONArray("bibRecords");
            List<BibEntry> entries = new ArrayList<>();
            if (records != null) {
                try {
                    for (int i = 0; i < records.length(); i++) {
                        entries.add(parseRecord(records.getJSONObject(i)));
                    }
                } catch (JSONException e) {
                    throw new ParseException("Unexpected structure of WorldCat record", e);
                }
            }
            return entries;
        };
    }

    private static BibEntry parseRecord(JSONObject bibRecord) {
        BibEntry entry = new BibEntry(getEntryType(text(bibRecord, "format", "generalFormat"), text(bibRecord, "format", "specificFormat")));

        JSONObject identifier = object(bibRecord, "identifier");
        first(identifier.optJSONArray("isbns")).ifPresent(isbn -> entry.setField(StandardField.ISBN, isbn));
        first(identifier.optJSONArray("issns")).ifPresent(issn -> entry.setField(StandardField.ISSN, issn));
        set(entry, StandardField.URL, text(identifier, "oclcNumber").isEmpty() ? "" : RECORD_URL + text(identifier, "oclcNumber"));

        JSONArray mainTitles = object(bibRecord, "title").optJSONArray("mainTitles");
        if ((mainTitles != null) && !mainTitles.isEmpty()) {
            // The title carries the statement of responsibility and ISBD punctuation: "Title : subtitle / by A and B."
            String title = mainTitles.getJSONObject(0).optString("text").split(" / ", 2)[0];
            set(entry, StandardField.TITLE, title.replace(" : ", ": ").replaceAll("\\.$", ""));
        }

        JSONArray creators = object(bibRecord, "contributor").optJSONArray("creators");
        List<String> authors = new ArrayList<>();
        if (creators != null) {
            for (int i = 0; i < creators.length(); i++) {
                JSONObject creator = creators.getJSONObject(i);
                String lastName = text(creator, "secondName", "text");
                String firstName = text(creator, "firstName", "text");
                String nonPersonName = text(creator, "nonPersonName", "text");
                if (!lastName.isEmpty()) {
                    authors.add(firstName.isEmpty() ? lastName : lastName + ", " + firstName);
                } else if (!firstName.isEmpty()) {
                    authors.add(firstName);
                } else if (!nonPersonName.isEmpty()) {
                    authors.add("{" + nonPersonName + "}");
                }
            }
        }
        set(entry, StandardField.AUTHOR, String.join(" and ", authors));

        JSONArray publishers = bibRecord.optJSONArray("publishers");
        if ((publishers != null) && !publishers.isEmpty()) {
            JSONObject publisher = publishers.getJSONObject(0);
            set(entry, StandardField.PUBLISHER, text(publisher, "publisherName", "text"));
            // "Philadelphia :, San Francisco :"
            set(entry, StandardField.ADDRESS, publisher.optString("publicationPlace").replace(" :", "").replaceAll("[,;]$", ""));
        }

        // "©2009."
        Matcher year = YEAR.matcher(text(bibRecord, "date", "publicationDate"));
        if (year.find()) {
            entry.setField(StandardField.YEAR, year.group());
        }

        set(entry, StandardField.LANGUAGE, text(bibRecord, "language", "itemLanguage"));
        set(entry, StandardField.EDITION, text(bibRecord, "edition", "statement"));
        return entry;
    }

    private static EntryType getEntryType(String generalFormat, String specificFormat) {
        return switch (generalFormat) {
            case "Book",
                 "AudioBook",
                 "Encyc" ->
                    StandardEntryType.Book;
            case "ArtChapter" ->
                    "Chptr".equals(specificFormat) ? StandardEntryType.InCollection : StandardEntryType.Article;
            case "Jrnl",
                 "News" ->
                    IEEETranEntryType.Periodical;
            default ->
                    StandardEntryType.Misc;
        };
    }

    private static JSONObject object(JSONObject parent, String key) {
        JSONObject child = parent.optJSONObject(key);
        return child == null ? new JSONObject() : child;
    }

    /// @return the string at the given path; empty if any part of the path is missing
    private static String text(JSONObject parent, String... path) {
        JSONObject current = parent;
        for (int i = 0; i < path.length - 1; i++) {
            current = object(current, path[i]);
        }
        return current.optString(path[path.length - 1]).trim();
    }

    private static Optional<String> first(@Nullable JSONArray array) {
        return ((array == null) || array.isEmpty()) ? Optional.empty() : Optional.of(array.getString(0));
    }

    private static void set(BibEntry entry, Field field, String value) {
        if (!value.isBlank()) {
            entry.setField(field, value.trim());
        }
    }
}
