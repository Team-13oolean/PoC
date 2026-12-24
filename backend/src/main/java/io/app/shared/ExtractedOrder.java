package io.app.shared;

import java.util.List;

/** Ordine letto dall'LLM: ogni campo può essere {@code null}. */
public record ExtractedOrder(List<ExtractedLine> lines, String shippingAddress) {
}
