package eu.frosteby.graphql;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

@ApplicationScoped
public class OpaClient {

    @ConfigProperty(name = "app.opa.enabled", defaultValue = "true")
    boolean enabled;

    @ConfigProperty(name = "app.opa.url", defaultValue = "http://localhost:8181/v1/data/graphql/authz/decision")
    String opaUrl;

    @ConfigProperty(name = "app.opa.batch-url", defaultValue = "http://localhost:8181/v1/data/graphql/authz/batch_decision")
    String opaBatchUrl;

    @ConfigProperty(name = "app.opa.timeout-ms", defaultValue = "2000")
    long timeoutMs;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    public boolean isEnabled() {
        return enabled;
    }

    public OpaDecision evaluate(
            String user,
            List<String> roles,
            String operation,
            String field,
            String targetType,
            Map<String, Object> arguments
    ) {
        JsonObject input = baseInput(user, roles, operation, field, targetType)
                .put("arguments", toJsonObject(arguments));
        return post(opaUrl, input, this::parseDecision);
    }

    public Map<String, OpaDecision> batchEvaluate(
            String user,
            List<String> roles,
            List<String> nodeIds
    ) {
        if (nodeIds == null || nodeIds.isEmpty()) {
            return Map.of();
        }
        JsonObject input = baseInput(user, roles, "query", "batch", "Node")
                .put("nodeIds", new JsonArray(nodeIds));
        return post(opaBatchUrl, input, this::parseBatchDecision);
    }

    private JsonObject baseInput(String user, List<String> roles, String operation, String field, String targetType) {
        return new JsonObject()
                .put("user", user)
                .put("roles", new JsonArray(roles))
                .put("operation", operation)
                .put("field", field)
                .put("targetType", targetType);
    }

    private <T> T post(String url, JsonObject input, Function<String, T> parser) {
        String payload = new JsonObject().put("input", input).encode();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new GraphQLException("OPA authorization failed with HTTP " + response.statusCode());
            }
            return parser.apply(response.body());
        } catch (IOException e) {
            throw new GraphQLException("OPA authorization service unavailable: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GraphQLException("OPA authorization request interrupted");
        }
    }

    private JsonObject toJsonObject(Map<?, ?> map) {
        JsonObject obj = new JsonObject();
        if (map != null) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                obj.put(String.valueOf(entry.getKey()), toJsonValue(entry.getValue()));
            }
        }
        return obj;
    }

    private Object toJsonValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return toJsonObject(map);
        }
        if (value instanceof Iterable<?> iterable) {
            JsonArray array = new JsonArray();
            for (Object item : iterable) {
                array.add(toJsonValue(item));
            }
            return array;
        }
        return value;
    }

    private OpaDecision parseDecision(String body) {
        JsonObject json = new JsonObject(body);
        Object rawResult = json.getValue("result");
        if (rawResult instanceof Boolean allowed) {
            return new OpaDecision(allowed, false, Set.of("draft", "private", "restricted"), false);
        }
        if (rawResult instanceof JsonObject obj) {
            return parseDecisionObject(obj);
        }
        return new OpaDecision(false, false, Set.of(), false);
    }

    private Map<String, OpaDecision> parseBatchDecision(String body) {
        JsonObject json = new JsonObject(body);
        Object rawResult = json.getValue("result");
        Map<String, OpaDecision> decisions = new HashMap<>();
        if (rawResult instanceof JsonObject obj) {
            for (String nodeId : obj.fieldNames()) {
                Object val = obj.getValue(nodeId);
                if (val instanceof JsonObject nodeObj) {
                    decisions.put(nodeId, parseDecisionObject(nodeObj));
                }
            }
        }
        return decisions;
    }

    private OpaDecision parseDecisionObject(JsonObject obj) {
        boolean allow = obj.getBoolean("allow", false);
        boolean allowAllStatuses = obj.getBoolean("allowAllStatuses", false);
        boolean requireOwnerMatch = obj.getBoolean("requireOwnerMatch", false);
        Set<String> deniedStatuses = new HashSet<>();
        JsonArray arr = obj.getJsonArray("deniedStatuses");
        if (arr != null) {
            for (Object item : arr) {
                if (item != null) {
                    deniedStatuses.add(item.toString().toLowerCase());
                }
            }
        }
        return new OpaDecision(allow, allowAllStatuses, Set.copyOf(deniedStatuses), requireOwnerMatch);
    }

    public record OpaDecision(
            boolean allow,
            boolean allowAllStatuses,
            Set<String> deniedStatuses,
            boolean requireOwnerMatch
    ) {
    }
}
