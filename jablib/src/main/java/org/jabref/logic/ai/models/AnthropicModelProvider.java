package org.jabref.logic.ai.models;

import java.net.MalformedURLException;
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

/// Model provider for Anthropic's API.
/// Fetches available models from the /v1/models endpoint.
@NullMarked
public class AnthropicModelProvider implements AiModelProvider {

    private static final Logger LOGGER = LoggerFactory.getLogger(AnthropicModelProvider.class);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final String ANTHROPIC_VERSION = "2023-06-01";

    @Override
    public List<String> fetchModels(AiProvider aiProvider, String apiBaseUrl, @Nullable String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            LOGGER.debug("API key is not provided for {}, skipping model fetch", aiProvider.name());
            return List.of();
        }

        List<String> models = List.of();
        String modelsEndpoint = buildModelsEndpoint(apiBaseUrl);

        try {
            URLDownload urlDownload = new URLDownload(modelsEndpoint);
            urlDownload.setConnectTimeout(CONNECT_TIMEOUT);
            urlDownload.addHeader("x-api-key", apiKey);
            urlDownload.addHeader("anthropic-version", ANTHROPIC_VERSION);
            urlDownload.addHeader("accept", "application/json");

            String response = urlDownload.asString();
            models = parseModelsFromResponse(new JsonNode(response));

            LOGGER.debug("Successfully fetched {} models from {}", models.size(), aiProvider.name());
        } catch (FetcherClientException e) {
            // Invalid API key or wrong base URL: URLDownload already logged the response (incl. status), so no stack trace above debug
            LOGGER.warn("Could not fetch models from {}: client error (see HTTP response logged before)", aiProvider.name());
            LOGGER.debug("Client error while fetching models from {}", aiProvider.name(), e);
        } catch (FetcherException | MalformedURLException | JSONException e) {
            LOGGER.error("Failed to fetch models from {}", aiProvider.name(), e);
        }

        return models;
    }

    @Override
    public boolean supports(AiProvider aiProvider) {
        return aiProvider == AiProvider.ANTHROPIC;
    }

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

    private List<String> parseModelsFromResponse(JsonNode jsonNode) {
        List<String> models = new ArrayList<>();

        try {
            JSONObject jsonResponse = jsonNode.getObject();

            if (jsonResponse.has("data")) {
                JSONArray modelsArray = jsonResponse.getJSONArray("data");

                for (int i = 0; i < modelsArray.length(); i++) {
                    JSONObject modelObject = modelsArray.getJSONObject(i);
                    if (modelObject.has("id")) {
                        models.add(modelObject.getString("id"));
                    }
                }
            }
        } catch (JSONException e) {
            LOGGER.warn("Failed to parse models response.", e);
        }

        return models;
    }
}
