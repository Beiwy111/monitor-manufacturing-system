package com.upc.computer.assistant.v2.runtime;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class A2aAgentClientTest {
    private static final Map<String, Object> PAYLOAD = Map.of(
            "runRef", "run-1", "taskRef", "task-1", "taskGoal", "Check equipment");

    @Test
    void pollsForCompletedArtifactAndRejectsWrongCredentials() throws Exception {
        try (var server = new A2aAgentServer(0, "a2a-test", (role, payload) -> {
            Thread.sleep(100);
            return Map.of("receiptRef", "receipt-1");
        })) {
            server.start();
            var goodClient = client(server.port(), "a2a-test", Duration.ofSeconds(3));
            assertEquals(Map.of("receiptRef", "receipt-1"), goodClient.execute("EQUIPMENT", PAYLOAD, () -> false));
            var badClient = client(server.port(), "bad-token", Duration.ofSeconds(3));
            var error = assertThrows(IOException.class, () -> badClient.execute("QUALITY", PAYLOAD, () -> false));
            assertTrue(error.getMessage().contains("401"));
        }
    }

    @Test
    void cancelsRemoteTaskOnSupplierCancellationAndDeadline() throws Exception {
        for (boolean userCancel : new boolean[] {true, false}) {
            CountDownLatch interrupted = new CountDownLatch(1);
            AtomicBoolean cancelled = new AtomicBoolean();
            try (var server = new A2aAgentServer(0, "a2a-test", (role, payload) -> {
                if (userCancel) cancelled.set(true);
                try {
                    Thread.sleep(10_000);
                } finally {
                    interrupted.countDown();
                }
                return Map.of("receiptRef", "unexpected");
            })) {
                server.start();
                var sender = client(server.port(), "a2a-test", Duration.ofMillis(userCancel ? 3000 : 700));
                if (userCancel) {
                    assertThrows(CancellationException.class, () -> sender.execute("EQUIPMENT", PAYLOAD, cancelled::get));
                } else {
                    assertThrows(java.net.http.HttpTimeoutException.class,
                            () -> sender.execute("EQUIPMENT", PAYLOAD, cancelled::get));
                }
                assertTrue(interrupted.await(2, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void failsMalformedResponseWithoutResubmittingOrDisclosingRemoteText() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger submissions = new AtomicInteger();
        server.createContext("/agents/equipment/message:send", exchange -> {
            submissions.incrementAndGet();
            byte[] response = """
                    {"task":{"id":"task-1","id":"task-2","secret":"unexpected remote text"}}
                    """.getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try {
            var sender = client(server.getAddress().getPort(), "a2a-test", Duration.ofSeconds(3));
            var error = assertThrows(IOException.class, () -> sender.execute("EQUIPMENT", PAYLOAD, () -> false));
            assertFalse(error.getMessage().contains("unexpected remote text"));
            assertEquals(1, submissions.get());
        } finally {
            server.stop(0);
        }
    }

    private A2aAgentClient client(int port, String token, Duration overall) {
        return new A2aAgentClient(URI.create("http://127.0.0.1:" + port), token,
                Duration.ofSeconds(2), overall, Duration.ofMillis(20));
    }
}
