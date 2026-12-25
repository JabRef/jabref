package org.jabref.logic.jabrefonline;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.jabref.model.entry.BibEntry;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Reads and changes the documents of a user of JabRef Online with its GraphQL interface.
///
/// A change names the generation of the document it is based on. JabRef Online refuses it if the document has
/// another revision by now, so that a change made elsewhere is never overwritten unseen.
@NullMarked
public class JabRefOnlineClient {

    private static final String DOCUMENT = """
            fragment DocumentParts on Document {
              __typename
              id
              revision { generation }
              citationKeys
              title
              subtitle
              titleAddon
              abstract
              note
              doi
              publicationState
              keywords
              authors {
                __typename
                ... on Person { family given suffix nonDroppingParticle droppingParticle }
                ... on Organization { name }
              }
              fields { field value }
              ... on JournalArticle {
                pageStart
                pageEnd
                electronicId
                published
                in { journal { name } volume number }
              }
              ... on ProceedingsArticle { pageStart pageEnd electronicId }
            }
            """;
    private static final String LOGIN = """
            mutation Login($input: LoginInput!) {
              login(input: $input) {
                __typename
                ... on InputValidationProblem {
                  problems { message }
                }
              }
            }
            """;
    private static final String CHANGES = """
            query Changes($after: UserChangesCursorInput) {
              me {
                id
                changes(after: $after) {
                  edges {
                    id
                    revision { generation }
                    node { ...DocumentParts }
                  }
                  pageInfo {
                    endCursor { lastModified }
                  }
                }
              }
            }
            """ + DOCUMENT;
    private static final String ADD = "mutation Add($input: AddUserDocumentInput!) { addUserDocument(input: $input) { ...DocumentParts } }\n" + DOCUMENT;
    private static final String UPDATE = "mutation Update($input: UpdateUserDocumentInput!) { updateUserDocument(input: $input) { ...DocumentParts } }\n" + DOCUMENT;
    private static final String DELETE = "mutation Delete($input: DeleteUserDocumentInput!) { deleteUserDocument(input: $input) { generation } }";

    @FunctionalInterface
    private interface AnswerReader<T> {
        T read(JsonObject answer) throws IOException;
    }

    private final URI api;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    /// The login is a session cookie. It is not kept by a [java.net.CookieManager], which withholds the cookie from
    /// a server reached without TLS - a local one, which got the password the same way.
    private @Nullable String sessionCookie;
    /// With nulls: JabRef Online keeps the stored value of a property that is left out
    private final Gson gson = new GsonBuilder().serializeNulls().create();

    /// @param api the address of the GraphQL interface, for instance `https://www.jabref.org/api`
    public JabRefOnlineClient(URI api) {
        this.api = api;
    }

    /// @throws IOException if JabRef Online cannot be reached or does not accept the credentials
    public void login(String email, String password) throws IOException {
        JsonObject input = new JsonObject();
        input.addProperty("email", email);
        input.addProperty("password", password);
        request(LOGIN, "input", input, answer -> {
            JsonObject login = data(answer).getAsJsonObject("login");
            if (!"UserReturned".equals(login.get("__typename").getAsString())) {
                throw new IOException("JabRef Online refused the login: " + login.get("problems"));
            }
            return login;
        });
    }

    /// @param after the checkpoint of the changes that are already known; `null` for all documents
    /// @throws IOException if JabRef Online cannot be reached or nobody is logged in
    public OnlineChanges getChanges(@Nullable Instant after) throws IOException {
        JsonObject cursor = null;
        if (after != null) {
            // JabRef Online orders the changes by modification date (in milliseconds, different for each change),
            // then id, and offers what is behind the cursor: with the next millisecond and the smallest id, that is
            // everything changed after the checkpoint.
            cursor = new JsonObject();
            cursor.addProperty("lastModified", after.plusMillis(1).toString());
            cursor.addProperty("id", "");
        }
        // ponytail: all changes in one answer - `first` and following the cursor, once libraries get too big for that
        return request(CHANGES, "after", cursor, answer -> {
            if (!(data(answer).get("me") instanceof JsonObject me)) {
                throw new IOException("Not logged in to JabRef Online");
            }
            JsonObject changes = me.getAsJsonObject("changes");
            List<OnlineDocument> documents = new ArrayList<>();
            for (JsonElement element : changes.getAsJsonArray("edges")) {
                JsonObject edge = element.getAsJsonObject();
                documents.add(new OnlineDocument(
                        edge.get("id").getAsString(),
                        edge.getAsJsonObject("revision").get("generation").getAsInt(),
                        (edge.get("node") instanceof JsonObject node) ? DocumentMapper.toEntry(node) : null));
            }
            Instant checkpoint = (changes.getAsJsonObject("pageInfo").get("endCursor") instanceof JsonObject endCursor)
                                 ? Instant.parse(endCursor.get("lastModified").getAsString())
                                 : after;
            return new OnlineChanges(me.get("id").getAsString(), checkpoint, documents);
        });
    }

    /// @param id generated by the caller (a CUID), so that adding again after a lost answer does not duplicate the document
    /// @return the first revision of the document - or empty, if the user already has a document with that id
    public Optional<OnlineDocument> add(String id, BibEntry entry) throws IOException {
        JsonObject input = DocumentMapper.toInput(entry);
        input.addProperty("id", id);
        return mutate(ADD, input).map(JabRefOnlineClient::toDocument);
    }

    /// @param generation the revision the change is based on
    /// @return the new revision of the document - or empty, if the document has another revision by now or is gone
    public Optional<OnlineDocument> update(String id, int generation, BibEntry entry) throws IOException {
        JsonObject input = DocumentMapper.toInput(entry);
        input.addProperty("id", id);
        input.addProperty("generation", generation);
        return mutate(UPDATE, input).filter(JsonElement::isJsonObject).map(JabRefOnlineClient::toDocument);
    }

    /// @param generation the revision the deletion is based on
    /// @return the revision marking the deletion - or empty, if the document has another revision by now
    public Optional<OnlineDocument> delete(String id, int generation) throws IOException {
        JsonObject input = new JsonObject();
        input.addProperty("id", id);
        input.addProperty("generation", generation);
        return mutate(DELETE, input).map(revision -> new OnlineDocument(
                id,
                // No revision: the user has no such document, so there is nothing to delete
                (revision instanceof JsonObject deleted) ? deleted.get("generation").getAsInt() : generation,
                null));
    }

    private static OnlineDocument toDocument(JsonElement node) {
        JsonObject document = node.getAsJsonObject();
        return new OnlineDocument(
                document.get("id").getAsString(),
                document.getAsJsonObject("revision").get("generation").getAsInt(),
                DocumentMapper.toEntry(document));
    }

    /// @return the answer to the mutation - or empty, if JabRef Online refused it because of the document's revision
    private Optional<JsonElement> mutate(String mutation, JsonObject input) throws IOException {
        return request(mutation, "input", input, answer -> {
            if (answer.get("errors") instanceof JsonArray errors) {
                for (JsonElement error : errors) {
                    if ((error.getAsJsonObject().get("extensions") instanceof JsonObject extensions)
                            && (extensions.get("code") instanceof JsonPrimitive code)
                            && "REVISION_CONFLICT".equals(code.getAsString())) {
                        return Optional.empty();
                    }
                }
            }
            // A mutation has exactly one field
            return Optional.of(data(answer).entrySet().iterator().next().getValue());
        });
    }

    private JsonObject data(JsonObject answer) throws IOException {
        if (answer.has("errors") || !(answer.get("data") instanceof JsonObject data)) {
            throw new IOException("JabRef Online answered with an error: " + answer.get("errors"));
        }
        return data;
    }

    private <T> T request(String query, String variable, @Nullable JsonElement value, AnswerReader<T> reader) throws IOException {
        JsonObject variables = new JsonObject();
        variables.add(variable, value);
        JsonObject body = new JsonObject();
        body.addProperty("query", query);
        body.add("variables", variables);
        HttpRequest.Builder request = HttpRequest.newBuilder(api)
                                                 .header("Content-Type", "application/json")
                                                 .header("Accept", "application/json")
                                                 .timeout(Duration.ofMinutes(1))
                                                 .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(body)));
        if (sessionCookie != null) {
            request.header("Cookie", sessionCookie);
        }
        HttpResponse<String> response;
        try {
            response = httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
        List<String> cookies = response.headers().allValues("Set-Cookie");
        if (!cookies.isEmpty()) {
            sessionCookie = cookies.stream().map(cookie -> cookie.split(";", 2)[0]).collect(Collectors.joining("; "));
        }
        try {
            // Also for other status codes than 200: a refused request tells the reason in its body
            return reader.read(gson.fromJson(response.body(), JsonObject.class));
        } catch (JsonParseException | ClassCastException | IllegalStateException | NullPointerException | DateTimeParseException e) {
            throw new IOException(api + " answered with status " + response.statusCode() + " and something that is no answer of JabRef Online", e);
        }
    }
}
