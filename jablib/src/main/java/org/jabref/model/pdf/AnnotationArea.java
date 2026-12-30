package org.jabref.model.pdf;

/// Position within the rendered page area in PDF points, counted from its top-left corner.
public record AnnotationArea(float x, float y, float width, float height) {
}
