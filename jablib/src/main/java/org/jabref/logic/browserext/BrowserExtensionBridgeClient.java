package org.jabref.logic.browserext;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

import org.jabref.logic.importer.fetcher.BrowserExtensionProvider;
import org.jabref.logic.importer.fetcher.BrowserExtensionProviderDiscovery;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/// Talks to the loopback HTTP bridge the JabRef Browser Extension
/// (experimental) starts on demand (`browser-bridge/`, see
/// `docs/requirements/mathscinet.md`, `req~mathscinet.sync.transport~1`).
///
/// The bridge is discovered, not configured: it writes a small JSON file
/// naming its ephemeral port and a token file once it is running. If that
/// file is absent (extension not installed, or not started), every method
/// here fails silently by returning an empty [Optional] — the bridge is an
/// optional enhancement, never a hard dependency for identifier editing.
// [impl->req~mathscinet.sync.unavailable~1]
public class BrowserExtensionBridgeClient {
    private static final Logger LOGGER = LoggerFactory.getLogger(BrowserExtensionBridgeClient.class);

    // Same provider name and discovery files as the fulltext-fetch bridge (`browser-bridge/`) — this command is
    // served by the same process, not a second bridge. The files are read by the shared
    // [BrowserExtensionProviderDiscovery].
    // [impl->req~mathscinet.sync.transport~1]
    private static final String PROVIDER_NAME = "jabext-bridge";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpClient httpClient = HttpClient.newBuilder()
                                                    .connectTimeout(REQUEST_TIMEOUT)
                                                    .build();
    private final Path discoveryDirectory;

    /// Result of a successful `/v1/mathscinet/open` call.
    ///
    /// @param action either `"opened"` (a new tab was created) or `"focused"` (an existing, extension-owned tab was reused)
    /// @param tabId  the browser's id for the tab, for diagnostics only
    public record MathSciNetOpenResult(String action, int tabId) {
    }

    public BrowserExtensionBridgeClient() {
        this(BrowserExtensionProviderDiscovery.discoveryDirectory());
    }

    /// Visible for tests, to point at a temporary discovery directory instead of the real OS-specific one.
    BrowserExtensionBridgeClient(Path discoveryDirectory) {
        this.discoveryDirectory = discoveryDirectory;
    }

    /// Asks the browser extension to open (or focus and navigate) the one tab it
    /// keeps for this feature to the MathSciNet page for `mrNumber`. Returns
    /// empty if the bridge isn't running or the request fails for any reason.
    // [impl->req~mathscinet.sync.open-or-focus~1]
    public Optional<MathSciNetOpenResult> openMathSciNet(String mrNumber) {
        // The bridge publishes one discovery file per running instance (one per browser); a file left
        // behind by a stopped instance just fails to connect, so the next one is tried.
        Optional<MathSciNetOpenResult> result = BrowserExtensionProviderDiscovery
                .discoverIn(discoveryDirectory).stream()
                .filter(provider -> PROVIDER_NAME.equals(provider.name()))
                .map(provider -> openMathSciNet(provider, mrNumber))
                .flatMap(Optional::stream)
                .findFirst();
        if (result.isEmpty()) {
            LOGGER.debug("No running browser-extension bridge found; skipping MathSciNet browser sync");
        }
        return result;
    }

    private Optional<MathSciNetOpenResult> openMathSciNet(BrowserExtensionProvider bridge, String mrNumber) {
        Optional<String> token = BrowserExtensionProviderDiscovery.readToken(bridge);
        if (token.isEmpty()) {
            return Optional.empty();
        }

        String requestBody = MAPPER.createObjectNode().put("mrNumber", mrNumber).toString();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                                             .uri(new URI("http://127.0.0.1:%d/v1/mathscinet/open".formatted(bridge.port())))
                                             .header("Authorization", "Bearer " + token.get())
                                             .header("Content-Type", "application/json")
                                             .timeout(REQUEST_TIMEOUT)
                                             .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                                             .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                LOGGER.warn("MathSciNet browser sync request failed with HTTP {}: {}", response.statusCode(), response.body());
                return Optional.empty();
            }
            JsonNode json = MAPPER.readTree(response.body());
            JsonNode action = json.get("action");
            JsonNode tabId = json.get("tabId");
            if (action == null || tabId == null) {
                LOGGER.warn("MathSciNet browser sync response missing action/tabId: {}", response.body());
                return Optional.empty();
            }
            return Optional.of(new MathSciNetOpenResult(action.asString(), tabId.asInt()));
        } catch (IOException | JacksonException | URISyntaxException e) {
            LOGGER.debug("Could not reach browser-extension bridge on port {} for MathSciNet browser sync", bridge.port(), e);
            return Optional.empty();
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
