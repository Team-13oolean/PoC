package io.app.interpretation;

import java.util.Set;

import io.app.shared.OutcomeType;

/**
 * Risposta dell'LLM alla classificazione.
 *
 * @param intents       intenzioni trovate nel messaggio
 * @param otherReason   motivo, se l'unica intenzione è ALTRO
 * @param unhandledPart parte non pertinente accanto a un ordine o a un'assistenza
 */
public record Classification(Set<OutcomeType> intents, String otherReason, String unhandledPart) {
}
