package io.app.interpretation.llm;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Server compatibile con OpenAI, finto e in locale: dà nell'ordine le risposte preparate e ricorda
 * le richieste ricevute.
 */
public final class FakeModelServer implements AutoCloseable {

    /** Una richiesta ricevuta. */
    public record Request(String path, String authorization, JsonNode body) {
    }

    private interface Reply {
        void send(HttpExchange exchange) throws IOException, InterruptedException;
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final CountDownLatch closed = new CountDownLatch(1);
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final HttpServer server;

    public FakeModelServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(threads);
        server.createContext("/", this::handle);
        server.start();
    }

    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort() + "/v1";
    }

    public List<Request> requests() {
        return requests;
    }

    /** Il modello risponde con questo testo. */
    public FakeModelServer answers(String content) {
        return answers(content, "stop");
    }

    public FakeModelServer answers(String content, String finishReason) {
        var body = MAPPER.createObjectNode().put("id", "1").put("model", "finto");
        var choice = body.putArray("choices").addObject().put("index", 0)
                .put("finish_reason", finishReason);
        choice.putObject("message").put("role", "assistant").put("content", content);
        return replies(200, body.toString());
    }

    public FakeModelServer replies(int status, String body) {
        replies.add(exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        });
        return this;
    }

    /** Il server accetta la richiesta e non risponde. */
    public FakeModelServer hangs() {
        replies.add(exchange -> closed.await());
        return this;
    }

    /** Il server comincia a rispondere e poi si blocca. */
    public FakeModelServer hangsHalfway() {
        replies.add(exchange -> {
            exchange.sendResponseHeaders(200, 1000);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
            closed.await();
        });
        return this;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            requests.add(new Request(exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    MAPPER.readTree(exchange.getRequestBody())));
            Reply reply = replies.poll();
            if (reply == null) {
                exchange.sendResponseHeaders(501, -1); // chiamata non prevista dal test
                return;
            }
            reply.send(exchange);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        closed.countDown();
        server.stop(0);
        threads.shutdownNow();
    }
}
