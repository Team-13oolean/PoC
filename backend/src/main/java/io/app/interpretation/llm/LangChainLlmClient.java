package io.app.interpretation.llm;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import dev.langchain4j.exception.AuthenticationException;
import dev.langchain4j.exception.InternalServerException;
import dev.langchain4j.exception.InvalidRequestException;
import dev.langchain4j.exception.ModelNotFoundException;
import dev.langchain4j.exception.RateLimitException;
import dev.langchain4j.exception.TimeoutException;
import dev.langchain4j.http.client.jdk.JdkHttpClient;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.output.FinishReason;
import io.app.interpretation.AiProperties;
import io.app.interpretation.Classification;
import io.app.interpretation.LlmClient;
import io.app.interpretation.LlmException;
import io.app.shared.ExtractedOrder;
import io.app.shared.ExtractedTicket;

import org.springframework.stereotype.Component;

/** Modello reale, raggiunto tramite LangChain4j su un endpoint compatibile con OpenAI. */
@Component
class LangChainLlmClient implements LlmClient {

    private final ChatModel model;
    private final Duration timeout;
    private final LlmTask<Classification> classification;
    private final LlmTask<ExtractedOrder> order;
    private final LlmTask<ExtractedTicket> ticket;

    LangChainLlmClient(AiProperties properties) {
        this.model = OpenAiChatModel.builder()
                // Alcuni server locali non gestiscono il passaggio a HTTP/2 proposto dal client Java
                .httpClientBuilder(JdkHttpClient.builder().httpClientBuilder(
                        HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)))
                .baseUrl(properties.baseUrl())
                .apiKey(properties.apiKey())
                .modelName(properties.modelName())
                .temperature(properties.temperature())
                .timeout(properties.timeout())
                .strictJsonSchema(true)
                // I nuovi tentativi li gestisce InterpretationService: qui si sommerebbero
                .maxRetries(0)
                .build();
        this.timeout = properties.timeout();
        String codes = properties.itemCodeFormat();
        this.classification = new LlmTask<>("classificazione", Classification.class, codes);
        this.order = new LlmTask<>("ordine", ExtractedOrder.class, codes);
        this.ticket = new LlmTask<>("assistenza", ExtractedTicket.class, codes);
    }

    @Override
    public Classification classify(String text) {
        return run(classification, text);
    }

    @Override
    public ExtractedOrder extractOrder(String text) {
        return run(order, text);
    }

    @Override
    public ExtractedTicket extractTicket(String text) {
        return run(ticket, text);
    }

    private <T> T run(LlmTask<T> task, String text) {
        ChatResponse response = send(task.request(text));
        if (response.finishReason() == FinishReason.LENGTH) {
            throw new LlmException("risposta troncata: raggiunta la lunghezza massima");
        }
        String content = response.aiMessage().text();
        if (content == null || content.isBlank()) {
            throw new LlmException("risposta vuota");
        }
        return task.parse(content);
    }

    /**
     * Limita la durata dell'intera chiamata. Il timeout del client HTTP si ferma all'inizio della
     * risposta: se il server si blocca a metà, da solo non scatta mai.
     */
    ChatResponse send(ChatRequest request) {
        FutureTask<ChatResponse> call = new FutureTask<>(() -> model.chat(request));
        Thread.ofVirtual().name("llm").start(call);
        try {
            return call.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            throw new LlmException("tempo scaduto", e);
        } catch (ExecutionException e) {
            throw new LlmException(reason(e.getCause()), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("chiamata interrotta", e);
        } finally {
            call.cancel(true);
        }
    }

    /** Non riporta il messaggio del server, che può ripetere il testo del cliente. */
    private static String reason(Throwable e) {
        return switch (e) {
            case TimeoutException timeout -> "tempo scaduto";
            case AuthenticationException denied -> "accesso al modello negato";
            case ModelNotFoundException missing -> "modello o indirizzo non trovato";
            case RateLimitException busy -> "troppe richieste al modello";
            case InvalidRequestException invalid -> "richiesta rifiutata dal server del modello";
            case InternalServerException failed -> "errore del server del modello";
            default -> "modello non raggiungibile o risposta non valida ("
                    + networkCause(e).getClass().getSimpleName() + ")";
        };
    }

    /** LangChain4j racchiude gli errori di rete in una o più RuntimeException generiche. */
    private static Throwable networkCause(Throwable e) {
        return e instanceof RuntimeException && e.getCause() != null
                ? networkCause(e.getCause()) : e;
    }
}
