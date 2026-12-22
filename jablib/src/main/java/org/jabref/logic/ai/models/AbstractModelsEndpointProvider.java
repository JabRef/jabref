package org.jabref.logic.ai.models;

import java.net.MalformedURLException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.jabref.logic.importer.FetcherClientException;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.net.URLDownload;
import org.jabref.model.ai.llm.AiProvider;

import kong.unirest.core.JsonNode;
import kong.unirest.core.json.JSONArray;
import kong.unirest.core.json.JSONException;
import kong.unirest.core.json.JSONObject;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Base implementation for [AiModelProvider]s that fetch available models from a `/v1/models` JSON endpoint.
@NullMarked
abstract class AbstractModelsEndpointProvider implements AiModelProvider {

    private static final Logger LOGGER = LoggerFactory.getLogger(AbstractModelsEndpointProvider.class);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final int MAX_PAGES = 10;

    @Override
    public List<String> fetchModels(AiProvider aiProvider, String apiBaseUrl, @Nullable String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            LOGGER.debug("API key is not provided for {}, skipping model fetch", aiProvider.name());
            return List.of();
        }

        List<String> models = new ArrayList<>();
        String modelsEndpoint = buildModelsEndpoint(apiBaseUrl);
        String nextUrl = modelsEndpoint;

        try {
            for (int page = 0; page < MAX_PAGES; page++) {
                URLDownload urlDownload = new URLDownload(nextUrl);
                urlDownload.setConnectTimeout(CONNECT_TIMEOUT);
                urlDownload.addHeader("accept", "application/json");
                addAuthHeaders(urlDownload, apiKey);

                String response = urlDownload.asString();
                JSONObject jsonResponse = new JsonNode(response).getObject();
                parseModelsFromResponse(jsonResponse, models);

                if (jsonResponse.optBoolean("has_more", false)) {
                    String lastId = jsonResponse.optString("last_id", "");
                    if (lastId.isBlank()) {
                        break;
                    }
                    String separator = modelsEndpoint.contains("?") ? "&" : "?";
                    nextUrl = modelsEndpoint + separator + "after_id=" + URLEncoder.encode(lastId, StandardCharsets.UTF_8);
                } else {
                    break;
                }
            }

            LOGGER.debug("Successfully fetched {} models from {}", models.size(), aiProvider.name());
        } catch (FetcherClientException e) {
            // Invalid API key or wrong base URL: URLDownload already logged the response (incl. status), so no stack trace above debug
            LOGGER.warn("Could not fetch models from {}: client error (see HTTP response logged before)", aiProvider.name());
            LOGGER.debug("Client error while fetching models from {}", aiProvider.name(), e);
        } catch (FetcherException | MalformedURLException | JSONException e) {
            LOGGER.error("Failed to fetch models from {}", aiProvider.name(), e);
        }

        return List.copyOf(models);
    }

    protected abstract void addAuthHeaders(URLDownload urlDownload, String apiKey);

    private String buildModelsEndpoint(String apiBaseUrl) {
        String baseUrl = apiBaseUrl.trim();
        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        if (baseUrl.endsWith("/v1")) {
            return baseUrl + "/models";
        } else {
            return baseUrl + "/v1/models";
        }
    }

    private void parseModelsFromResponse(JSONObject jsonResponse, List<String> models) {
        if (jsonResponse.has("data")) {
            JSONArray modelsArray = jsonResponse.getJSONArray("data");

            for (int i = 0; i < modelsArray.length(); i++) {
                JSONObject modelObject = modelsArray.getJSONObject(i);
                if (modelObject.has("id")) {
                    models.add(modelObject.getString("id"));
                }
            }
        }
    }
}
