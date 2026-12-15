package eu.frosteby.graphql;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpaClientTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private OpaClient startMockOpa(int statusCode, String responseBody, AtomicReference<String> capturedBody) throws IOException {
        return startMockOpa(statusCode, responseBody, capturedBody, "/v1/data/graphql/authz/decision");
    }

    private OpaClient startMockOpa(int statusCode, String responseBody, AtomicReference<String> capturedBody, String path) throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext(path, exchange -> {
            if (capturedBody != null) {
                capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            }
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(statusCode, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        OpaClient client = new OpaClient();
        client.enabled = true;
        client.opaUrl = "http://localhost:" + server.getAddress().getPort() + "/v1/data/graphql/authz/decision";
        client.opaBatchUrl = "http://localhost:" + server.getAddress().getPort() + "/v1/data/graphql/authz/batch_decision";
        client.timeoutMs = 2000;
        return client;
    }

    @Test
    void evaluateParsesStructuredDecisionAndSerializesNestedArguments() throws IOException {
        AtomicReference<String> captured = new AtomicReference<>();
        String responseJson = """
                {
                  "result": {
                    "allow": true,
                    "allowAllStatuses": false,
                    "deniedStatuses": ["Draft", "PRIVATE"],
                    "requireOwnerMatch": true
                  }
                }
                """;

        OpaClient client = startMockOpa(200, responseJson, captured);

        Map<String, Object> args = Map.of(
                "filter", Map.of("name", "Matt", "tags", List.of("a", "b"))
        );
        OpaClient.OpaDecision decision = client.evaluate(
                "alice", List.of("reader"), "query", "characters", "Character", args
        );

        assertTrue(decision.allow());
        assertFalse(decision.allowAllStatuses());
        assertEquals(Set.of("draft", "private"), decision.deniedStatuses());
        assertTrue(decision.requireOwnerMatch());
        assertTrue(captured.get().contains("\"user\":\"alice\""));
        assertTrue(captured.get().contains("\"name\":\"Matt\""));
    }

    @Test
    void evaluateParsesBooleanResult() throws IOException {
        OpaClient client = startMockOpa(200, "{\"result\": true}", null);

        OpaClient.OpaDecision decision = client.evaluate(
                "bob", List.of("admin"), "query", "characters", "Character", Map.of()
        );

        assertTrue(decision.allow());
        assertFalse(decision.allowAllStatuses());
    }

    @Test
    void evaluateFailsClosedOnNon2xxResponse() throws IOException {
        OpaClient client = startMockOpa(500, "internal error", null);

        assertThrows(GraphQLAuthException.class, () -> client.evaluate(
                "alice", List.of("reader"), "query", "characters", "Character", Map.of()
        ));
    }

    @Test
    void batchEvaluateParsesPerNodeDecisions() throws IOException {
        AtomicReference<String> captured = new AtomicReference<>();
        String responseJson = """
                {
                  "result": {
                    "char-1": {"allow": true, "allowAllStatuses": false, "deniedStatuses": ["draft"], "requireOwnerMatch": false},
                    "char-2": {"allow": false, "allowAllStatuses": false, "deniedStatuses": [], "requireOwnerMatch": false}
                  }
                }
                """;

        OpaClient client = startMockOpa(200, responseJson, captured, "/v1/data/graphql/authz/batch_decision");

        Map<String, OpaClient.OpaDecision> decisions = client.batchEvaluate(
                "alice", List.of("reader"), List.of("char-1", "char-2")
        );

        assertEquals(2, decisions.size());
        assertTrue(decisions.get("char-1").allow());
        assertFalse(decisions.get("char-2").allow());
        assertTrue(captured.get().contains("\"nodeIds\":[\"char-1\",\"char-2\"]"));
    }

    @Test
    void batchEvaluateReturnsEmptyForEmptyInput() {
        OpaClient client = new OpaClient();
        client.enabled = true;
        Map<String, OpaClient.OpaDecision> decisions = client.batchEvaluate("alice", List.of("reader"), List.of());
        assertTrue(decisions.isEmpty());
    }
}
