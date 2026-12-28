package io.app.interpretation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;

import io.app.shared.ExtractedOrder;
import io.app.shared.ExtractedTicket;

/**
 * LLM finto: restituisce nell'ordine le risposte preparate e ricorda le chiamate ricevute. Una
 * risposta che è un'eccezione viene lanciata; l'ultima si ripete. Una chiamata non prevista fa
 * fallire il test.
 */
final class FakeLlmClient implements LlmClient {

    /** Una chiamata ricevuta, con il testo inviato al modello. */
    record Call(String operation, String text) {
    }

    private final Queue<Object> classifications = new LinkedList<>();
    private final Queue<Object> orders = new LinkedList<>();
    private final Queue<Object> tickets = new LinkedList<>();
    private final List<Call> calls = new ArrayList<>();

    FakeLlmClient classifies(Object... responses) {
        classifications.addAll(Arrays.asList(responses));
        return this;
    }

    FakeLlmClient readsOrder(Object... responses) {
        orders.addAll(Arrays.asList(responses));
        return this;
    }

    FakeLlmClient readsTicket(Object... responses) {
        tickets.addAll(Arrays.asList(responses));
        return this;
    }

    List<Call> calls() {
        return calls;
    }

    List<String> operations() {
        return calls.stream().map(Call::operation).toList();
    }

    @Override
    public Classification classify(String text) {
        return (Classification) next("classify", text, classifications);
    }

    @Override
    public ExtractedOrder extractOrder(String text) {
        return (ExtractedOrder) next("extractOrder", text, orders);
    }

    @Override
    public ExtractedTicket extractTicket(String text) {
        return (ExtractedTicket) next("extractTicket", text, tickets);
    }

    private Object next(String operation, String text, Queue<Object> responses) {
        calls.add(new Call(operation, text));
        if (responses.isEmpty()) {
            throw new AssertionError("Chiamata non prevista: " + operation);
        }
        Object response = responses.size() > 1 ? responses.poll() : responses.peek();
        if (response instanceof RuntimeException failure) {
            throw failure;
        }
        return response;
    }
}
