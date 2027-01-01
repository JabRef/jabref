package org.jabref.logic.ai.preferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jabref.logic.preferences.JabRefCliPreferences;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.llm.LlmProviderType;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
class AiPreferencesMigrationTest {

    private static JabRefCliPreferences inMemoryPreferences(
            Map<String, String> store,
            List<LlmProvider> savedProviders,
            List<AiAgent> savedAgents
    ) {
        JabRefCliPreferences prefs = mock(JabRefCliPreferences.class);
        when(prefs.hasKey(anyString())).thenAnswer(inv -> store.containsKey(inv.getArgument(0)));
        when(prefs.get(anyString(), anyString())).thenAnswer(inv -> store.getOrDefault(inv.getArgument(0), inv.getArgument(1)));
        when(prefs.getBoolean(anyString(), anyBoolean())).thenAnswer(inv -> {
            String raw = store.get(inv.getArgument(0));
            return raw != null ? Boolean.parseBoolean(raw) : inv.getArgument(1);
        });
        when(prefs.getInt(anyString(), anyInt())).thenAnswer(inv -> {
            String raw = store.get(inv.getArgument(0));
            return raw != null ? Integer.parseInt(raw) : inv.getArgument(1);
        });
        when(prefs.getDouble(anyString(), anyDouble())).thenAnswer(inv -> {
            String raw = store.get(inv.getArgument(0));
            return raw != null ? Double.parseDouble(raw) : inv.getArgument(1);
        });
        doAnswer(inv -> {
            store.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(prefs).put(anyString(), anyString());
        doAnswer(inv -> {
            store.put(inv.getArgument(0), Boolean.toString(inv.getArgument(1)));
            return null;
        }).when(prefs).putBoolean(anyString(), anyBoolean());
        doAnswer(inv -> {
            store.put(inv.getArgument(0), Integer.toString(inv.getArgument(1)));
            return null;
        }).when(prefs).putInt(anyString(), anyInt());
        doAnswer(inv -> {
            store.put(inv.getArgument(0), Double.toString(inv.getArgument(1)));
            return null;
        }).when(prefs).putDouble(anyString(), anyDouble());
        doAnswer(inv -> {
            savedProviders.clear();
            savedProviders.addAll(inv.getArgument(0));
            return null;
        }).when(prefs).storeAiProviders(anyList());
        doAnswer(inv -> {
            savedAgents.clear();
            savedAgents.addAll(inv.getArgument(0));
            return null;
        }).when(prefs).storeAiAgents(anyList());
        return prefs;
    }

    @Test
    void newUserStartsWithZeroProvidersAndZeroAgents() {
        Map<String, String> store = new HashMap<>();
        List<LlmProvider> savedProviders = new ArrayList<>();
        List<AiAgent> savedAgents = new ArrayList<>();
        JabRefCliPreferences prefs = inMemoryPreferences(store, savedProviders, savedAgents);
        Map<String, String> migratedKeys = new HashMap<>();
        List<LlmProviderType> migratedLegacyTypes = new ArrayList<>();

        AiPreferencesMigration.migrate(
                prefs,
                _ -> "",
                (keys, types) -> {
                    migratedKeys.putAll(keys);
                    migratedLegacyTypes.addAll(types);
                }
        );

        assertTrue(Boolean.parseBoolean(store.get(AiPreferencesMigration.AI_PROFILES_MIGRATED)));
        assertTrue(savedProviders.isEmpty());
        assertTrue(savedAgents.isEmpty());
        assertTrue(migratedKeys.isEmpty());
        assertTrue(migratedLegacyTypes.isEmpty());
        assertFalse(store.containsKey(AiPreferencesMigration.AI_DEFAULT_AGENT_ID));
    }

    @Test
    void migratesConfiguredLegacyProviderAndKeyAndIsIdempotent() {
        Map<String, String> store = new HashMap<>();
        store.put(AiPreferencesMigration.LEGACY_AI_ENABLED, "true");
        store.put(AiPreferencesMigration.LEGACY_AI_PROVIDER, "ANTHROPIC");
        store.put(AiPreferencesMigration.LEGACY_ANTHROPIC_CHAT_MODEL, "claude-sonnet-4-6");
        store.put(AiPreferencesMigration.LEGACY_AI_CUSTOMIZE_SETTINGS, "true");
        store.put(AiPreferencesMigration.LEGACY_AI_TEMPERATURE, "0.4");
        store.put(AiPreferencesMigration.LEGACY_AI_CONTEXT_WINDOW_SIZE, "16384");
        store.put(AiPreferencesMigration.LEGACY_AI_RAG_MAX_RESULTS_COUNT, "7");
        store.put(AiPreferencesMigration.LEGACY_AI_RAG_MIN_SCORE, "0.6");

        List<LlmProvider> savedProviders = new ArrayList<>();
        List<AiAgent> savedAgents = new ArrayList<>();
        JabRefCliPreferences prefs = inMemoryPreferences(store, savedProviders, savedAgents);
        Map<String, String> migratedKeys = new HashMap<>();
        List<LlmProviderType> migratedLegacyTypes = new ArrayList<>();

        AiPreferencesMigration.migrate(
                prefs,
                type -> type == LlmProviderType.ANTHROPIC ? "sk-ant-123" : "",
                (keys, types) -> {
                    migratedKeys.putAll(keys);
                    migratedLegacyTypes.addAll(types);
                }
        );

        assertEquals(1, savedProviders.size());
        LlmProvider provider = savedProviders.getFirst();
        assertEquals(LlmProviderType.ANTHROPIC, provider.type());
        assertEquals("sk-ant-123", migratedKeys.get(provider.id()));
        assertEquals(List.of(LlmProviderType.ANTHROPIC), migratedLegacyTypes);

        assertEquals(1, savedAgents.size());
        AiAgent agent = savedAgents.getFirst();
        assertEquals(provider.id(), agent.providerId());
        assertEquals("claude-sonnet-4-6", agent.chatModel());
        assertEquals(0.4, agent.temperature());
        assertEquals(16384, agent.contextWindowSize());
        assertEquals(7, agent.ragMaxResultsCount());
        assertEquals(0.6, agent.ragMinScore());
        assertEquals(agent.id(), store.get(AiPreferencesMigration.AI_DEFAULT_AGENT_ID));

        // Second run is a no-op
        Map<String, String> secondKeys = new HashMap<>();
        AiPreferencesMigration.migrate(prefs, _ -> "should-not-run", (keys, _) -> secondKeys.putAll(keys));
        assertTrue(secondKeys.isEmpty());
    }

    @Test
    void migratesLegacyResponseEngineAndEmbeddingModelNames() {
        Map<String, String> store = new HashMap<>();
        store.put(AiPreferencesMigration.LEGACY_AI_ANSWER_ENGINE_KIND, "FULL_DOCUMENT");
        store.put(AiPreferencesMigration.LEGACY_AI_EMBEDDING_MODEL, "SENTENCE_TRANSFORMERS_ALL_MINILM_L12_V2");

        JabRefCliPreferences prefs = inMemoryPreferences(store, new ArrayList<>(), new ArrayList<>());
        AiPreferencesMigration.migrate(prefs, _ -> "", (_, _) -> {
        });

        assertEquals("FULL_DOCUMENT", store.get(AiPreferencesMigration.AI_RESPONSE_ENGINE_KIND));
        assertEquals("sentence-transformers/all-MiniLM-L12-v2", store.get(AiPreferencesMigration.LEGACY_AI_EMBEDDING_MODEL));
    }

    @Test
    void resetsDormantExpertSettingsWhenLegacyCustomizeExpertSettingsWasDisabled() {
        Map<String, String> store = new HashMap<>();
        store.put(AiPreferencesMigration.LEGACY_AI_CUSTOMIZE_SETTINGS, "false");
        store.put(AiPreferencesMigration.LEGACY_AI_EMBEDDING_MODEL, "SENTENCE_TRANSFORMERS_ALL_MINILM_L12_V2");
        store.put(AiPreferencesMigration.LEGACY_AI_DOCUMENT_SPLITTER_CHUNK_SIZE, "900");
        store.put(AiPreferencesMigration.LEGACY_AI_DOCUMENT_SPLITTER_OVERLAP_SIZE, "250");

        JabRefCliPreferences prefs = inMemoryPreferences(store, new ArrayList<>(), new ArrayList<>());
        AiPreferencesMigration.migrate(prefs, _ -> "", (_, _) -> {
        });

        assertEquals(AiDefaultExpertSettings.EMBEDDING_MODEL, store.get(AiPreferencesMigration.LEGACY_AI_EMBEDDING_MODEL));
        assertEquals(
                Integer.toString(AiDefaultExpertSettings.DOCUMENT_SPLITTER_CHUNK_SIZE),
                store.get(AiPreferencesMigration.LEGACY_AI_DOCUMENT_SPLITTER_CHUNK_SIZE)
        );
        assertEquals(
                Integer.toString(AiDefaultExpertSettings.DOCUMENT_SPLITTER_OVERLAP_SIZE),
                store.get(AiPreferencesMigration.LEGACY_AI_DOCUMENT_SPLITTER_OVERLAP_SIZE)
        );
    }
}
