package org.jabref.gui.util;

import org.jspecify.annotations.NullMarked;

@NullMarked
@FunctionalInterface
public interface TriConsumer<A, B, C> {
    void accept(A first, B second, C third);
}
