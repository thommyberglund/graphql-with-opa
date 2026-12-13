package eu.frosteby.graphql;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Value;
import org.neo4j.driver.types.Node;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@ApplicationScoped
public class Neo4jGraphRepository {

    private static final String AUTH_WHERE_CLAUSE = """
            WHERE NOT $authEnabled
               OR (
                    (n.allowedRoles IS NULL OR any(r IN n.allowedRoles WHERE r IN $authRoles))
                    AND ($allowAllStatuses OR n.status IS NULL OR NOT toLower(n.status) IN $deniedStatuses)
                    AND (NOT $requireOwnerMatch OR n.ownerId IS NULL OR n.ownerId = $authUser)
               )
            """;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Inject
    Driver driver;

    @Inject
    GraphQLAuthService authService;

    public <T> List<T> findNodes(
            String label,
            OpaClient.OpaDecision decision,
            Class<T> targetType
    ) {
        String query = "MATCH (n:" + label + ")\n"
                + AUTH_WHERE_CLAUSE
                + "RETURN n";
        Map<String, Object> params = authService.buildAuthParams(decision);
        SecurityIdentity caller = authService.currentIdentity();
        try (var session = driver.session()) {
            List<Node> nodes = session.executeRead(tx -> tx.run(query, params)
                    .list(r -> r.get("n").asNode()));
            return nodes.stream()
                    .map(Node::asMap)
                    .filter(props -> authService.isNodeAccessible(props, caller, decision))
                    .map(props -> mapProps(props, targetType))
                    .toList();
        }
    }

    public <T> List<List<T>> findRelatedBatch(
            String sourceLabel,
            List<String> sourceIds,
            String relPattern,
            String targetLabel,
            OpaClient.OpaDecision decision,
            Class<T> targetType
    ) {
        if (sourceIds == null || sourceIds.isEmpty()) {
            return List.of();
        }
        List<String> nonNullIds = sourceIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (nonNullIds.isEmpty()) {
            return sourceIds.stream().map(ignored -> List.<T>of()).toList();
        }

        String query = "UNWIND $sourceIds AS sourceId\n"
                + "MATCH (s:" + sourceLabel + " {id: sourceId})" + relPattern + "(n:" + targetLabel + ")\n"
                + AUTH_WHERE_CLAUSE
                + "RETURN sourceId, collect(DISTINCT n) AS targets";
        Map<String, Object> params = new HashMap<>(authService.buildAuthParams(decision));
        params.put("sourceIds", nonNullIds);

        SecurityIdentity caller = authService.currentIdentity();
        Map<String, List<T>> grouped = new HashMap<>();
        try (var session = driver.session()) {
            session.executeRead(tx -> tx.run(query, params).list()).forEach(record -> {
                String sid = record.get("sourceId").asString();
                List<T> items = record.get("targets").asList(Value::asNode).stream()
                        .map(Node::asMap)
                        .filter(props -> authService.isNodeAccessible(props, caller, decision))
                        .map(props -> mapProps(props, targetType))
                        .toList();
                grouped.put(sid, items);
            });
        }

        return sourceIds.stream()
                .map(id -> id == null ? List.<T>of() : grouped.getOrDefault(id, List.of()))
                .toList();
    }

    <T> T mapProps(Map<String, Object> props, Class<T> targetType) {
        return objectMapper.convertValue(props, targetType);
    }
}
