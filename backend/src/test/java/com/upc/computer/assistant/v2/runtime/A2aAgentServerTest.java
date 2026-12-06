package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class A2aAgentServerTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String TOKEN = "a2a-test";
    private static final String BODY = """
            {
              "message":{"messageId":"message-1","role":"ROLE_USER","parts":[
                {"data":{"runRef":"run-1","taskRef":"business-task-1","taskGoal":"Review inspection"}}
              ]},
              "configuration":{"returnImmediately":true}
            }
            """;
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void publishesVersionedRoleCardAndCompletesBlockingRequestWithStructuredArtifact() throws Exception {
        try (var server = new A2aAgentServer(0, TOKEN, (role, payload) -> {
            assertEquals("QUALITY", role);
            assertEquals(Map.of("runRef", "run-1", "taskRef", "business-task-1",
                    "taskGoal", "Review inspection"), payload);
            return Map.of("receiptRef", "receipt-1");
        })) {
            server.start();
            JsonNode card = request(server, "QUALITY", "/.well-known/agent-card.json", null, null, null).body();
            assertEquals("1.0", card.at("/supportedInterfaces/0/protocolVersion").asText());
            assertEquals("HTTP+JSON", card.at("/supportedInterfaces/0/protocolBinding").asText());
            assertEquals("Bearer", card.at("/securitySchemes/bearer/httpAuthSecurityScheme/scheme").asText());
            assertFalse(card.at("/capabilities/streaming").asBoolean());
            var sent = request(server, "QUALITY", "/message:send",
                    BODY.replace("true", "false"), TOKEN, "1.0");
            assertEquals(200, sent.status());
            JsonNode task = sent.body().path("task");
            assertEquals("TASK_STATE_COMPLETED", task.at("/status/state").asText());
            assertFalse(task.path("id").asText().isBlank());
            assertNotEquals("business-task-1", task.path("id").asText());
            assertFalse(task.path("contextId").asText().isBlank());
            assertEquals("receipt-1", task.at("/artifacts/0/parts/0/data/receiptRef").asText());
            assertFalse(task.at("/artifacts/0/artifactId").asText().isBlank());
        }
    }

    @Test
    void authenticatesOperationsAndRejectsWrongVersionDuplicateJsonAndExtraBusinessInputs() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (var server = new A2aAgentServer(0, TOKEN, (role, payload) -> {
            calls.incrementAndGet();
            return Map.of("receiptRef", "unexpected");
        })) {
            server.start();
            assertEquals(401, request(server, "QUALITY", "/message:send", BODY, null, "1.0").status());
            assertEquals(401, request(server, "QUALITY", "/tasks", null, "incorrect", "1.0").status());
            var version = request(server, "QUALITY", "/message:send", BODY, TOKEN, "0.3");
            assertEquals(400, version.status());
            assertEquals("VERSION_NOT_SUPPORTED", version.body().at("/error/details/0/reason").asText());
            for (String payload : new String[] {
                    BODY.replace("\"run-1\"", "\"run-1\",\"runRef\":\"run-2\""),
                    BODY.replace("\"run-1\"", "\"run-1\",\"equipmentId\":\"arbitrary\""),
                    BODY.replace("\"data\":", "\"text\":\"arbitrary\",\"data\":")
            }) {
                assertEquals(400, request(server, "QUALITY", "/message:send", payload, TOKEN, "1.0").status());
            }
            assertEquals(0, calls.get());
        }
    }

    @Test
    void deduplicatesIdenticalMessagesAndKeepsCanceledTaskTerminalAndRoleScoped() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch returned = new CountDownLatch(1);
        try (var server = new A2aAgentServer(0, TOKEN, (role, payload) -> {
            calls.incrementAndGet();
            started.countDown();
            try {
                release.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException canceled) {
                interrupted.countDown();
                release.await(3, TimeUnit.SECONDS);
            } finally {
                returned.countDown();
            }
            return Map.of("receiptRef", "late receipt");
        })) {
            server.start();
            var initial = request(server, "EQUIPMENT", "/message:send", BODY, TOKEN, "1.0");
            assertEquals(200, initial.status());
            assertTrue(started.await(2, TimeUnit.SECONDS));
            String id = initial.body().at("/task/id").asText();
            assertEquals(id, request(server, "EQUIPMENT", "/message:send", BODY, TOKEN, "1.0")
                    .body().at("/task/id").asText());
            assertEquals(400, request(server, "EQUIPMENT", "/message:send",
                    BODY.replace("Review inspection", "Different goal"), TOKEN, "1.0").status());
            assertEquals(404, request(server, "QUALITY", "/tasks/" + id, null, TOKEN, "1.0").status());
            assertEquals(404, request(server, "QUALITY", "/tasks/" + id + ":cancel", "{}", TOKEN, "1.0").status());
            assertTrue(request(server, "QUALITY", "/tasks", null, TOKEN, "1.0").body().path("tasks").isEmpty());
            assertEquals("TASK_STATE_CANCELED", request(server, "EQUIPMENT", "/tasks/" + id + ":cancel",
                    "{}", TOKEN, "1.0").body().at("/status/state").asText());
            assertTrue(interrupted.await(2, TimeUnit.SECONDS));
            release.countDown();
            assertTrue(returned.await(2, TimeUnit.SECONDS));
            var read = request(server, "EQUIPMENT", "/tasks/" + id, null, TOKEN, "1.0");
            assertEquals("TASK_STATE_CANCELED", read.body().at("/status/state").asText());
            assertFalse(read.body().has("artifacts"));
            assertEquals(1, calls.get());
        } finally {
            release.countDown();
        }
    }

    @Test
    void filtersAndPagesListTasksWithExplicitArtifactInclusion() throws Exception {
        try (var server = new A2aAgentServer(0, TOKEN, (role, payload) -> Map.of("receiptRef", "receipt-1"))) {
            server.start();
            String blocking = BODY.replace("true", "false");
            String older = request(server, "QUALITY", "/message:send", blocking, TOKEN, "1.0")
                    .body().at("/task/id").asText();
            String newer = request(server, "QUALITY", "/message:send",
                    blocking.replace("message-1", "message-2"), TOKEN, "1.0").body().at("/task/id").asText();
            String query = "/tasks?status=TASK_STATE_COMPLETED&pageSize=1";
            var page = request(server, "QUALITY", query, null, TOKEN, "1.0").body();
            assertEquals(newer, page.at("/tasks/0/id").asText());
            assertFalse(page.at("/tasks/0").has("artifacts"));
            assertEquals(2, page.path("totalSize").asInt());
            assertFalse(page.path("nextPageToken").asText().isEmpty());
            var next = request(server, "QUALITY", query + "&includeArtifacts=true&pageToken="
                    + page.path("nextPageToken").asText(), null, TOKEN, "1.0").body();
            assertEquals(older, next.at("/tasks/0/id").asText());
            assertEquals("receipt-1", next.at("/tasks/0/artifacts/0/parts/0/data/receiptRef").asText());
            assertEquals("", next.path("nextPageToken").asText());
        }
    }

    private Reply request(A2aAgentServer server, String role, String path, String body, String token, String version)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/agents/"
                + role.toLowerCase(java.util.Locale.ROOT) + path)).timeout(Duration.ofSeconds(4));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (version != null) builder.header("A2A-Version", version);
        if (body == null) builder.GET();
        else builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        var response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        return new Reply(response.statusCode(), JSON.readTree(response.body()));
    }

    private record Reply(int status, JsonNode body) { }
}
