package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DifyExpertInvokerTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, Object> PAYLOAD = Map.of(
            "runRef", "run-1", "taskRef", "task-1", "taskGoal", "Check equipment");

    @Test
    void sendsRoleSpecificCredentialsAndStructuredInputsAndReturnsMatchingReceipt() throws Exception {
        var response = new AtomicReference<>(result("EQUIPMENT", "task-1"));
        var received = new AtomicReference<JsonNode>();
        var auth = new AtomicReference<String>();
        var server = difyServer(response, received, auth);
        try {
            var invoker = invoker(server);
            assertEquals("receipt-1", invoker.execute("EQUIPMENT", PAYLOAD).get("resultRef"));
            assertEquals("Bearer equip-test", auth.get());
            assertEquals("run-1", received.get().at("/inputs/run_ref").asText());
            assertEquals("task-1", received.get().at("/inputs/task_ref").asText());
            assertEquals("Check equipment", received.get().at("/inputs/task_goal").asText());
            assertEquals("blocking", received.get().path("response_mode").asText());
            assertFalse(received.get().path("user").asText().isBlank());
            response.set(result("QUALITY", "task-1"));
            assertEquals("receipt-1", invoker.execute("QUALITY", PAYLOAD).get("resultRef"));
            assertEquals("Bearer quality-test", auth.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsFailedWorkflowAndMismatchedReceiptWithoutExposingResponse() throws Exception {
        var response = new AtomicReference<>(result("QUALITY", "incorrect-task"));
        var server = difyServer(response, new AtomicReference<>(), new AtomicReference<>());
        try {
            var invoker = invoker(server);
            assertThrows(IOException.class, () -> invoker.execute("QUALITY", PAYLOAD));
            response.set(Map.of("data", Map.of("status", "failed", "error", "upstream private response")));
            var error = assertThrows(IOException.class, () -> invoker.execute("QUALITY", PAYLOAD));
            assertFalse(error.getMessage().contains("upstream private response"));
        } finally {
            server.stop(0);
        }
    }

    private static Map<String, Object> result(String role, String taskRef) throws IOException {
        String result = JSON.writeValueAsString(Map.of(
                "runRef", "run-1", "taskRef", taskRef, "agentId", role, "resultRef", "receipt-1"));
        return Map.of("data", Map.of("status", "succeeded", "outputs", Map.of("result", result)));
    }

    private static HttpServer difyServer(AtomicReference<Map<String, Object>> response,
                                         AtomicReference<JsonNode> request, AtomicReference<String> auth)
            throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/workflows/run", exchange -> {
            try (exchange) {
                auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                request.set(JSON.readTree(exchange.getRequestBody()));
                byte[] body = JSON.writeValueAsBytes(response.get());
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        return server;
    }

    private static DifyExpertInvoker invoker(HttpServer server) {
        return new DifyExpertInvoker(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1"),
                "quality-test", "equip-test", Duration.ofSeconds(2));
    }
}
