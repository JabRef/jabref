package org.jabref.logic.ai.preferences;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import javafx.beans.property.Property;

import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.llm.LlmProviderType;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/// Guards [AiPreferences#copyFrom(AiPreferences)] against silently dropping values: the AI
/// preferences tab commits every edit to a dialog-scoped working copy and relies on `copyFrom`
/// to flush each one back to the live preferences on save. A newly added property that is missing
/// from `copyFrom` would look editable in the dialog but never persist — this test enumerates the
/// properties reflectively, so adding a field without extending `copyFrom` fails here.
class AiPreferencesCopyFromTest {

    @Test
    void copyFromCopiesEveryProperty() throws IllegalAccessException {
        AiPreferences source = AiPreferences.getDefault();
        AiPreferences target = AiPreferences.getDefault();

        List<Field> propertyFields = propertyFields();
        assertFalse(propertyFields.isEmpty(), "reflection found no properties; the test no longer tests anything");

        for (Field field : propertyFields) {
            Property<Object> property = propertyOf(source, field);
            Object changed = differentValue(field.getName(), property.getValue());
            if (changed.equals(property.getValue())) {
                // A single-constant enum: no different value exists, so a copy is unobservable.
                continue;
            }
            property.setValue(changed);
        }

        target.copyFrom(source);

        for (Field field : propertyFields) {
            assertEquals(propertyOf(source, field).getValue(), propertyOf(target, field).getValue(),
                    "AiPreferences.copyFrom does not copy '%s'; extend copyFrom when adding a preference".formatted(field.getName()));
        }
    }

    @Test
    void copyFromCopiesProvidersAgentsAndApiKeys() {
        AiPreferences source = AiPreferences.getDefault();
        LlmProvider provider = new LlmProvider("OpenAI", LlmProviderType.OPEN_AI, LlmProviderType.OPEN_AI.getApiUrl());
        AiAgent agent = new AiAgent("Researcher", provider.id(), "gpt-4o", "prompt", 0.5, 8192, 5, 0.5);
        source.setProviders(List.of(provider));
        source.setAgents(List.of(agent));
        source.setDefaultAgentId(agent.id());
        source.setApiKeys(Map.of(provider.id(), "secret-key"));

        AiPreferences target = AiPreferences.getDefault();
        target.copyFrom(source);

        assertEquals(List.of(provider), target.getProviders());
        assertEquals(List.of(agent), target.getAgents());
        assertEquals(agent.id(), target.getDefaultAgentId());
        assertEquals(Map.of(provider.id(), "secret-key"), target.getApiKeys());
    }

    @Test
    void lazyApiKeysLoaderIsDeferredUntilRequestedAndPreservedAcrossCopyOf() {
        AtomicInteger keyLoads = new AtomicInteger();
        AiPreferences source = AiPreferences.getDefault();
        LlmProvider provider = new LlmProvider("OpenAI", LlmProviderType.OPEN_AI, LlmProviderType.OPEN_AI.getApiUrl());
        source.setProviders(List.of(provider));
        source.resetApiKeysLoader(() -> {
            keyLoads.incrementAndGet();
            return Map.of(provider.id(), "deferred-secret");
        });

        assertEquals(0, keyLoads.get());

        AiPreferences workingCopy = AiPreferences.copyOf(source);
        assertEquals(0, keyLoads.get());

        assertEquals("deferred-secret", workingCopy.getApiKeyForProvider(provider.id()));
        assertEquals(1, keyLoads.get());
        assertEquals("deferred-secret", source.getApiKeyForProvider(provider.id()));
        assertEquals(1, keyLoads.get());
    }

    /// All JavaFX property fields of [AiPreferences].
    private static List<Field> propertyFields() {
        List<Field> result = new ArrayList<>();
        for (Field field : AiPreferences.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())
                    || !Property.class.isAssignableFrom(field.getType())) {
                continue;
            }
            result.add(field);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Property<Object> propertyOf(AiPreferences preferences, Field field) throws IllegalAccessException {
        field.setAccessible(true);
        return (Property<Object>) field.get(preferences);
    }

    /// A value of the property's type that differs from `current`, so that a copy is observable.
    private static Object differentValue(String fieldName, Object current) {
        return switch (current) {
            case Boolean value ->
                    !value;
            case String value ->
                    value + "-changed";
            case Integer value ->
                    value + 1;
            case Double value ->
                    value + 0.25;
            case Enum<?> value -> {
                Object[] constants = value.getDeclaringClass().getEnumConstants();
                yield constants[(value.ordinal() + 1) % constants.length];
            }
            case null ->
                    throw new AssertionError("property '%s' holds null by default; teach differentValue() its type".formatted(fieldName));
            default ->
                    throw new AssertionError("property '%s' holds a %s; teach differentValue() this type".formatted(fieldName, current.getClass()));
        };
    }
}
