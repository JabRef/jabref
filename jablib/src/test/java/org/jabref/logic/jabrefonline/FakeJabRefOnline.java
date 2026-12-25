package org.jabref.logic.jabrefonline;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jabref.logic.util.URLUtil;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;

/// Stands in for JabRef Online: one user, the documents in memory, and as much of the GraphQL interface as
/// [JabRefOnlineClient] uses. It answers by what a request contains instead of understanding GraphQL.
public class FakeJabRefOnline implements AutoCloseable {

    public static final String EMAIL = "alice@jabref.org";
    public static final String PASSWORD = "honey";

    private static final String SESSION = "session=alice";

    /// @param node `null` for a deleted document
    private record Stored(String id, @Nullable JsonObject node, int generation, long modified) {
    }

    private final Gson gson = new GsonBuilder().serializeNulls().create();
    private final Map<String, Stored> documents = new HashMap<>();
    private final HttpServer server;
    private long clock = 1_000;
    private boolean sessionEnded;
    private int changesRequests;

    public FakeJabRefOnline() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api", this::handle);
        server.start();
    }

    public URI getApi() {
        return URLUtil.createUri("http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + "/api");
    }

    /// @return how often the changes have been asked for
    public synchronized int getChangesRequests() {
        return changesRequests;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    /// The document JabRef Online returns for the input of `addUserDocument` or `updateUserDocument`
    public static JsonObject toDocument(JsonObject input) {
        for (String documentType : List.of("JournalArticle", "ProceedingsArticle", "Thesis", "Other")) {
            if (input.get(Character.toLowerCase(documentType.charAt(0)) + documentType.substring(1)) instanceof JsonObject properties) {
                JsonObject document = properties.deepCopy();
                document.addProperty("__typename", documentType);
                JsonArray authors = new JsonArray();
                for (JsonElement author : properties.getAsJsonArray("authors")) {
                    JsonObject person = author.getAsJsonObject().getAsJsonObject("person").deepCopy();
                    person.addProperty("__typename", "Person");
                    authors.add(person);
                }
                document.add("authors", authors);
                document.add("fields", input.has("fields") ? input.get("fields") : new JsonArray());
                return document;
            }
        }
        throw new IllegalArgumentException("No document in " + input);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            JsonObject request = gson.fromJson(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), JsonObject.class);
            byte[] answer = gson.toJson(answer(exchange, request.get("query").getAsString(), request.getAsJsonObject("variables"))).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            // As a load balancer in front of JabRef Online would: with each answer, and without the session
            exchange.getResponseHeaders().add("Set-Cookie", "affinity=honey; Path=/");
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
        }
    }

    private synchronized JsonObject answer(HttpExchange exchange, String query, JsonObject variables) {
        if (query.contains("login(")) {
            JsonObject login = new JsonObject();
            if (PASSWORD.equals(variables.getAsJsonObject("input").get("password").getAsString())) {
                exchange.getResponseHeaders().add("Set-Cookie", SESSION + "; Path=/; HttpOnly");
                sessionEnded = false;
                login.addProperty("__typename", "UserReturned");
            } else {
                login.addProperty("__typename", "InputValidationProblem");
                login.add("problems", gson.toJsonTree(List.of(Map.of("message", "Wrong email or password"))));
            }
            return data("login", login);
        }
        boolean loggedIn = !sessionEnded && String.valueOf(exchange.getRequestHeaders().getFirst("Cookie")).contains(SESSION);
        if (query.contains("logout {")) {
            sessionEnded = true;
            return data("logout", gson.toJsonTree(Map.of("result", true)));
        }
        if (query.contains("changes(")) {
            changesRequests++;
            return data("me", loggedIn ? changes(variables.get("after"), variables.get("first").getAsInt()) : JsonNull.INSTANCE);
        }
        if (!loggedIn) {
            return error("UNAUTHENTICATED");
        }

        JsonObject input = variables.getAsJsonObject("input");
        String id = input.get("id").getAsString();
        Stored stored = documents.get(id);
        if (query.contains("addUserDocument(")) {
            return (stored == null) ? data("addUserDocument", store(id, toDocument(input), 1)) : error("REVISION_CONFLICT");
        }
        String mutation = query.contains("updateUserDocument(") ? "updateUserDocument" : "deleteUserDocument";
        boolean delete = "deleteUserDocument".equals(mutation);
        if (stored == null) {
            return data(mutation, JsonNull.INSTANCE);
        }
        if (stored.node() == null) {
            // Deleting again changes nothing; a deleted document cannot be changed
            return data(mutation, delete ? revision(stored.generation()) : JsonNull.INSTANCE);
        }
        if (stored.generation() != input.get("generation").getAsInt()) {
            return error("REVISION_CONFLICT");
        }
        if (delete) {
            store(id, null, stored.generation() + 1);
            return data(mutation, revision(stored.generation() + 1));
        }
        JsonObject document = toDocument(input);
        if (!input.has("fields")) {
            document.add("fields", stored.node().get("fields"));
        }
        return data(mutation, store(id, document, stored.generation() + 1));
    }

    private JsonElement store(String id, @Nullable JsonObject node, int generation) {
        if (node != null) {
            node.addProperty("id", id);
            node.add("revision", revision(generation));
        }
        documents.put(id, new Stored(id, node, generation, clock++));
        return (node == null) ? JsonNull.INSTANCE : node;
    }

    private JsonObject changes(@Nullable JsonElement after, int first) {
        long afterModified = (after instanceof JsonObject cursor) ? Instant.parse(cursor.get("lastModified").getAsString()).toEpochMilli() : 0;
        String afterId = (after instanceof JsonObject cursor) ? cursor.get("id").getAsString() : "";
        List<Stored> changed = documents.values().stream()
                                        .filter(stored -> (stored.modified() > afterModified) || ((stored.modified() == afterModified) && (stored.id().compareTo(afterId) > 0)))
                                        .sorted(Comparator.comparingLong(Stored::modified).thenComparing(Stored::id))
                                        .toList();
        boolean hasNextPage = changed.size() > first;
        changed = changed.subList(0, Math.min(first, changed.size()));
        JsonArray edges = new JsonArray();
        for (Stored stored : changed) {
            JsonObject edge = new JsonObject();
            edge.addProperty("id", stored.id());
            edge.add("revision", revision(stored.generation()));
            edge.add("node", (stored.node() == null) ? JsonNull.INSTANCE : stored.node());
            edges.add(edge);
        }
        JsonObject pageInfo = new JsonObject();
        pageInfo.add("endCursor", changed.isEmpty()
                                  ? JsonNull.INSTANCE
                                  : gson.toJsonTree(Map.of(
                                          "id", changed.getLast().id(),
                                          "lastModified", Instant.ofEpochMilli(changed.getLast().modified()).toString())));
        pageInfo.addProperty("hasNextPage", hasNextPage);
        JsonObject changes = new JsonObject();
        changes.add("edges", edges);
        changes.add("pageInfo", pageInfo);
        JsonObject me = new JsonObject();
        me.addProperty("id", "alice");
        me.add("changes", changes);
        return me;
    }

    private static JsonObject revision(int generation) {
        JsonObject revision = new JsonObject();
        revision.addProperty("generation", generation);
        return revision;
    }

    private static JsonObject data(String field, JsonElement value) {
        JsonObject data = new JsonObject();
        data.add(field, value);
        JsonObject answer = new JsonObject();
        answer.add("data", data);
        return answer;
    }

    private JsonObject error(String code) {
        return gson.toJsonTree(Map.of("errors", List.of(Map.of("message", code, "extensions", Map.of("code", code))))).getAsJsonObject();
    }
}
