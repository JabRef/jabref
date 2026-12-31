package org.jabref.logic.preferences;

import org.jabref.logic.ai.preferences.AiDefaultExpertSettings;
import org.jabref.logic.ai.preferences.AiPreferencesMigration;
import org.jabref.model.ai.pipeline.ResponseEngineKind;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("Preferences")
class PreferenceMigrationTest {
    private static final String AI_ANSWER_ENGINE_KIND = "aiAnswerEngineKind";
    private static final String AI_RESPONSE_ENGINE_KIND = "aiResponseEngineKind";
    private static final String AI_CUSTOMIZE_SETTINGS = "aiCustomizeSettings";
    private static final String AI_EMBEDDING_MODEL = "aiEmbeddingModel";
    private static final String LEGACY_GROBID_URL = "http://grobid.jabref.org:8070";
    private static final String HTTPS_GROBID_URL = "https://grobid.jabref.org";
    private static final String UNUSED_DEFAULT_VALUE = "";

    private boolean hasLegacyResponseEngineKindValue;
    private boolean hasResponseEngineKindValue;
    private boolean hasCustomizeSettingsValue;
    private boolean hasEmbeddingModelValue;
    private boolean hasProfilesMigratedValue;
    private boolean hasGrobidUrlValue;
    private String legacyResponseEngineKindValue;
    private String responseEngineKindValue;
    private String customizeSettingsValue;
    private String embeddingModelValue;
    private String profilesMigratedValue;
    private String grobidUrlValue;

    @BeforeEach
    void setUp() {
        JabRefCliPreferences preferences = new JabRefCliPreferences();

        hasLegacyResponseEngineKindValue = preferences.hasKey(AI_ANSWER_ENGINE_KIND);
        hasResponseEngineKindValue = preferences.hasKey(AI_RESPONSE_ENGINE_KIND);
        hasCustomizeSettingsValue = preferences.hasKey(AI_CUSTOMIZE_SETTINGS);
        hasEmbeddingModelValue = preferences.hasKey(AI_EMBEDDING_MODEL);
        hasProfilesMigratedValue = preferences.hasKey(AiPreferencesMigration.AI_PROFILES_MIGRATED);
        hasGrobidUrlValue = preferences.hasKey(JabRefCliPreferences.GROBID_URL);
        legacyResponseEngineKindValue = preferences.get(AI_ANSWER_ENGINE_KIND, UNUSED_DEFAULT_VALUE);
        responseEngineKindValue = preferences.get(AI_RESPONSE_ENGINE_KIND, UNUSED_DEFAULT_VALUE);
        customizeSettingsValue = preferences.get(AI_CUSTOMIZE_SETTINGS, UNUSED_DEFAULT_VALUE);
        embeddingModelValue = preferences.get(AI_EMBEDDING_MODEL, UNUSED_DEFAULT_VALUE);
        profilesMigratedValue = preferences.get(AiPreferencesMigration.AI_PROFILES_MIGRATED, UNUSED_DEFAULT_VALUE);
        grobidUrlValue = preferences.get(JabRefCliPreferences.GROBID_URL, UNUSED_DEFAULT_VALUE);

        preferences.remove(AI_ANSWER_ENGINE_KIND);
        preferences.remove(AI_RESPONSE_ENGINE_KIND);
        preferences.remove(AI_CUSTOMIZE_SETTINGS);
        preferences.remove(AI_EMBEDDING_MODEL);
        preferences.putBoolean(AiPreferencesMigration.AI_PROFILES_MIGRATED, true);
        preferences.remove(JabRefCliPreferences.GROBID_URL);
    }

    @AfterEach
    void tearDown() {
        JabRefCliPreferences preferences = new JabRefCliPreferences();

        restorePreference(preferences, AI_ANSWER_ENGINE_KIND, hasLegacyResponseEngineKindValue, legacyResponseEngineKindValue);
        restorePreference(preferences, AI_RESPONSE_ENGINE_KIND, hasResponseEngineKindValue, responseEngineKindValue);
        restorePreference(preferences, AI_CUSTOMIZE_SETTINGS, hasCustomizeSettingsValue, customizeSettingsValue);
        restorePreference(preferences, AI_EMBEDDING_MODEL, hasEmbeddingModelValue, embeddingModelValue);
        restorePreference(preferences, AiPreferencesMigration.AI_PROFILES_MIGRATED, hasProfilesMigratedValue, profilesMigratedValue);
        restorePreference(preferences, JabRefCliPreferences.GROBID_URL, hasGrobidUrlValue, grobidUrlValue);
    }

    @Test
    void getAiPreferencesMigratesLegacyResponseEngineKind() {
        JabRefCliPreferences preferences = new JabRefCliPreferences();
        preferences.put(AI_ANSWER_ENGINE_KIND, ResponseEngineKind.FULL_DOCUMENT.name());

        ResponseEngineKind responseEngineKind = preferences.getAiPreferences().getResponseEngineKind();

        assertEquals(ResponseEngineKind.FULL_DOCUMENT, responseEngineKind);
        assertEquals(ResponseEngineKind.FULL_DOCUMENT.name(), preferences.get(AI_RESPONSE_ENGINE_KIND, UNUSED_DEFAULT_VALUE));
    }

    @Test
    void getAiPreferencesKeepsNewResponseEngineKindWhenLegacyValueExists() {
        JabRefCliPreferences preferences = new JabRefCliPreferences();
        preferences.put(AI_ANSWER_ENGINE_KIND, ResponseEngineKind.FULL_DOCUMENT.name());
        preferences.put(AI_RESPONSE_ENGINE_KIND, ResponseEngineKind.EMBEDDINGS_SEARCH.name());

        ResponseEngineKind responseEngineKind = preferences.getAiPreferences().getResponseEngineKind();

        assertEquals(ResponseEngineKind.EMBEDDINGS_SEARCH, responseEngineKind);
        assertEquals(ResponseEngineKind.EMBEDDINGS_SEARCH.name(), preferences.get(AI_RESPONSE_ENGINE_KIND, UNUSED_DEFAULT_VALUE));
    }

    @Test
    void getAiPreferencesMigratesLegacyEmbeddingModelL12() {
        JabRefCliPreferences preferences = new JabRefCliPreferences();
        preferences.put(AI_EMBEDDING_MODEL, "SENTENCE_TRANSFORMERS_ALL_MINILM_L12_V2");

        String embeddingModel = preferences.getAiPreferences().getEmbeddingModel();

        assertEquals("sentence-transformers/all-MiniLM-L12-v2", embeddingModel);
        assertEquals("sentence-transformers/all-MiniLM-L12-v2", preferences.get(AI_EMBEDDING_MODEL, UNUSED_DEFAULT_VALUE));
    }

    @Test
    void getAiPreferencesMigratesOtherLegacyEmbeddingModelToDefault() {
        JabRefCliPreferences preferences = new JabRefCliPreferences();
        preferences.put(AI_EMBEDDING_MODEL, "BAAI_BGE_LARGE_EN_V1_5");

        String embeddingModel = preferences.getAiPreferences().getEmbeddingModel();

        assertEquals(AiDefaultExpertSettings.EMBEDDING_MODEL, embeddingModel);
        assertEquals(AiDefaultExpertSettings.EMBEDDING_MODEL, preferences.get(AI_EMBEDDING_MODEL, UNUSED_DEFAULT_VALUE));
    }

    @Test
    void migrateGrobidUrlMigratesLegacyUrl() {
        JabRefCliPreferences preferences = new JabRefCliPreferences();
        preferences.put(JabRefCliPreferences.GROBID_URL, LEGACY_GROBID_URL);

        GrobidUrlMigration.migrate(preferences);

        assertEquals(HTTPS_GROBID_URL, preferences.get(JabRefCliPreferences.GROBID_URL, UNUSED_DEFAULT_VALUE));
        assertEquals(HTTPS_GROBID_URL, preferences.getGrobidPreferences().getGrobidURL());
    }

    @Test
    void migrateGrobidUrlKeepsCustomUrl() {
        String customGrobidUrl = "https://grobid.example.org";
        JabRefCliPreferences preferences = new JabRefCliPreferences();
        preferences.put(JabRefCliPreferences.GROBID_URL, customGrobidUrl);

        GrobidUrlMigration.migrate(preferences);

        assertEquals(customGrobidUrl, preferences.get(JabRefCliPreferences.GROBID_URL, UNUSED_DEFAULT_VALUE));
        assertEquals(customGrobidUrl, preferences.getGrobidPreferences().getGrobidURL());
    }

    private void restorePreference(JabRefCliPreferences preferences, String key, boolean hasValue, String value) {
        if (!hasValue) {
            preferences.remove(key);
            return;
        }

        preferences.put(key, value);
    }
}
