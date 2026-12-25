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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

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

    /// The number of changes asked for with one request
    static final int PAGE_SIZE = 100;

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
            query Changes($first: Int, $after: UserChangesCursorInput) {
              me {
                id
                changes(first: $first, after: $after) {
                  edges {
                    id
                    revision { generation }
                    node { ...DocumentParts }
                  }
                  pageInfo {
                    endCursor { id lastModified }
                    hasNextPage
                  }
                }
              }
            }
            """ + DOCUMENT;
    private static final String ADD = "mutation Add($input: AddUserDocumentInput!) { addUserDocument(input: $input) { ...DocumentParts } }\n" + DOCUMENT;
    private static final String UPDATE = "mutation Update($input: UpdateUserDocumentInput!) { updateUserDocument(input: $input) { ...DocumentParts } }\n" + DOCUMENT;
    private static final String DELETE = "mutation Delete($input: DeleteUserDocumentInput!) { deleteUserDocument(input: $input) { generation } }";
    private static final String LOGOUT = "mutation Logout { logout { result } }";

    /// @param endCursor `null` if the page is empty
    private record Page(String userId, @Nullable JsonObject endCursor, @Nullable Instant lastModified, boolean hasNextPage) {
    }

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

    /// Continues the session of an earlier login.
    ///
    /// @param sessionCookie what [#getSessionCookie()] returned then - for the same `api`: the cookie is the login
    public JabRefOnlineClient(URI api, String sessionCookie) {
        this.api = api;
        this.sessionCookie = sessionCookie;
    }

    /// @return what stands for the login, to continue the session later; empty before the login
    public Optional<String> getSessionCookie() {
        return Optional.ofNullable(sessionCookie);
    }

    /// @throws IOException if JabRef Online cannot be reached or does not accept the credentials - then with the
    ///                     reason JabRef Online gives as message
    public void login(String email, String password) throws IOException {
        JsonObject input = new JsonObject();
        input.addProperty("email", email);
        input.addProperty("password", password);
        request(LOGIN, variable("input", input), answer -> {
            JsonObject login = data(answer).getAsJsonObject("login");
            if (!"UserReturned".equals(login.get("__typename").getAsString())) {
                // In the words of JabRef Online: the message is shown to the user
                List<String> problems = new ArrayList<>();
                if (login.get("problems") instanceof JsonArray reported) {
                    reported.forEach(problem -> problems.add(problem.getAsJsonObject().get("message").getAsString()));
                }
                throw new IOException(problems.isEmpty() ? "JabRef Online refused the login" : String.join(" ", problems));
            }
            return login;
        });
    }

    /// Ends the session, also if JabRef Online cannot be told so.
    public void logout() throws IOException {
        try {
            request(LOGOUT, new JsonObject(), this::data);
        } finally {
            sessionCookie = null;
        }
    }

    /// @param after the checkpoint of the changes that are already known; `null` for all documents
    /// @throws NotLoggedInException if nobody is logged in - as for every other request but the login
    /// @throws IOException          if JabRef Online cannot be reached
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
        List<OnlineDocument> documents = new ArrayList<>();
        Instant checkpoint = after;
        // Not do-while: the formatter and Checkstyle disagree on where its brace belongs
        while (true) {
            JsonObject variables = variable("after", cursor);
            variables.addProperty("first", PAGE_SIZE);
            Page page = request(CHANGES, variables, answer -> {
                if (!(data(answer).get("me") instanceof JsonObject me)) {
                    throw new NotLoggedInException();
                }
                JsonObject changes = me.getAsJsonObject("changes");
                for (JsonElement element : changes.getAsJsonArray("edges")) {
                    JsonObject edge = element.getAsJsonObject();
                    documents.add(new OnlineDocument(
                            edge.get("id").getAsString(),
                            edge.getAsJsonObject("revision").get("generation").getAsInt(),
                            (edge.get("node") instanceof JsonObject node) ? DocumentMapper.toEntry(node) : null));
                }
                JsonObject pageInfo = changes.getAsJsonObject("pageInfo");
                String userId = me.get("id").getAsString();
                boolean hasNextPage = pageInfo.get("hasNextPage").getAsBoolean();
                return (pageInfo.get("endCursor") instanceof JsonObject endCursor)
                       ? new Page(userId, endCursor, Instant.parse(endCursor.get("lastModified").getAsString()), hasNextPage)
                       : new Page(userId, null, null, hasNextPage);
            });
            if ((page.endCursor() != null) && page.endCursor().equals(cursor)) {
                throw new IOException("JabRef Online offers the same changes again and again");
            }
            // A document changed while the pages are read is offered again on a later page, with its new revision
            if (page.endCursor() != null) {
                cursor = page.endCursor();
                checkpoint = page.lastModified();
            }
            if (!page.hasNextPage() || (page.endCursor() == null)) {
                return new OnlineChanges(page.userId(), checkpoint, documents);
            }
        }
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
        return request(mutation, variable("input", input), answer -> {
            if (hasError(answer, "REVISION_CONFLICT")) {
                return Optional.empty();
            }
            // A mutation has exactly one field
            return Optional.of(data(answer).entrySet().iterator().next().getValue());
        });
    }

    private static boolean hasError(JsonObject answer, String code) {
        if (answer.get("errors") instanceof JsonArray errors) {
            for (JsonElement error : errors) {
                if ((error.getAsJsonObject().get("extensions") instanceof JsonObject extensions)
                        && (extensions.get("code") instanceof JsonPrimitive errorCode)
                        && code.equals(errorCode.getAsString())) {
                    return true;
                }
            }
        }
        return false;
    }

    private JsonObject data(JsonObject answer) throws IOException {
        if (hasError(answer, "UNAUTHENTICATED")) {
            throw new NotLoggedInException();
        }
        if (answer.has("errors") || !(answer.get("data") instanceof JsonObject data)) {
            throw new IOException("JabRef Online answered with an error: " + answer.get("errors"));
        }
        return data;
    }

    private static JsonObject variable(String name, @Nullable JsonElement value) {
        JsonObject variables = new JsonObject();
        variables.add(name, value);
        return variables;
    }

    private <T> T request(String query, JsonObject variables, AnswerReader<T> reader) throws IOException {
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
        List<String> newCookies = response.headers().allValues("Set-Cookie");
        if (!newCookies.isEmpty()) {
            // By name: a cookie set by something in front of JabRef Online must not replace the session
            Map<String, String> cookies = new LinkedHashMap<>();
            Stream.concat(
                          Optional.ofNullable(sessionCookie).stream().flatMap(known -> Arrays.stream(known.split("; "))),
                          newCookies.stream().map(cookie -> cookie.split(";", 2)[0]))
                  .forEach(cookie -> cookies.put(cookie.split("=", 2)[0], cookie));
            sessionCookie = String.join("; ", cookies.values());
        }
        try {
            // Also for other status codes than 200: a refused request tells the reason in its body
            return reader.read(gson.fromJson(response.body(), JsonObject.class));
        } catch (JsonParseException | ClassCastException | IllegalStateException | NullPointerException | DateTimeParseException e) {
            throw new IOException(api + " answered with status " + response.statusCode() + " and something that is no answer of JabRef Online", e);
        }
    }
}
