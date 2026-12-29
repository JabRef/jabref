package org.jabref.logic.util;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javafx.beans.binding.ObjectBinding;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ObservablesHelperTest {

    private final List<String> closed = new ArrayList<>();
    private final StringProperty name = new SimpleStringProperty("first");
    private final ObjectBinding<Optional<Resource>> binding = ObservablesHelper.createClosableObjectBinding(() -> {
        if (name.get().isEmpty()) {
            throw new IOException("No name");
        }
        return new Resource(name.get(), closed);
    }, name);

    @Test
    void closableBindingClosesPreviousValueOnRecalculation() {
        binding.get();
        name.set("second");

        assertEquals(Optional.of("second"), binding.get().map(Resource::name));
        assertEquals(List.of("first"), closed);
    }

    @Test
    void closableBindingIsEmptyIfComputationFails() {
        name.set("");

        assertEquals(Optional.empty(), binding.get());
    }

    @Test
    void closableBindingClosesValueOnlyOnceIfNextComputationFails() {
        binding.get();
        name.set("");
        binding.get();
        binding.dispose();

        assertEquals(List.of("first"), closed);
    }

    @Test
    void disposeClosesCurrentValue() {
        binding.get();
        binding.dispose();

        assertEquals(List.of("first"), closed);
    }

    private record Resource(String name, List<String> closed) implements AutoCloseable {
        @Override
        public void close() {
            closed.add(name);
        }
    }
}
