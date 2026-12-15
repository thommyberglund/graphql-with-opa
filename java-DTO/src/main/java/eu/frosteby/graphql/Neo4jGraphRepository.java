package eu.frosteby.graphql;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Value;
import org.neo4j.driver.types.Node;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@ApplicationScoped
public class Neo4jGraphRepository {

    private static final String AUTH_WHERE_CLAUSE = """
            WHERE NOT $authEnabled
               OR (
                    ($allowAllStatuses OR n.status IS NULL OR NOT toLower(n.status) IN $deniedStatuses)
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
            List<Map<String, Object>> propsList = session.executeRead(tx -> tx.run(query, params)
                    .list(r -> r.get("n").asNode().asMap()));
            Map<String, OpaClient.OpaDecision> nodeDecisions = authorizeNodeIds(propsList);
            return propsList.stream()
                    .filter(props -> authService.isNodeAccessible(props, caller, decision, nodeDecisions))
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
        Map<String, List<Map<String, Object>>> rawGrouped = new HashMap<>();
        List<Map<String, Object>> allTargets = new ArrayList<>();
        try (var session = driver.session()) {
            session.executeRead(tx -> tx.run(query, params).list()).forEach(record -> {
                String sid = record.get("sourceId").asString();
                List<Map<String, Object>> targets = record.get("targets").asList(Value::asNode).stream()
                        .map(Node::asMap)
                        .toList();
                rawGrouped.put(sid, targets);
                allTargets.addAll(targets);
            });
        }

        Map<String, OpaClient.OpaDecision> nodeDecisions = authorizeNodeIds(allTargets);

        Map<String, List<T>> result = new HashMap<>();
        for (Map.Entry<String, List<Map<String, Object>>> entry : rawGrouped.entrySet()) {
            result.put(entry.getKey(), entry.getValue().stream()
                    .filter(props -> authService.isNodeAccessible(props, caller, decision, nodeDecisions))
                    .map(props -> mapProps(props, targetType))
                    .toList());
        }

        return sourceIds.stream()
                .map(id -> id == null ? List.<T>of() : result.getOrDefault(id, List.of()))
                .toList();
    }

    private Map<String, OpaClient.OpaDecision> authorizeNodeIds(List<Map<String, Object>> propsList) {
        List<String> nodeIds = propsList.stream()
                .map(p -> p.get("id"))
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .toList();
        return authService.authorizeNodes(nodeIds);
    }

    <T> T mapProps(Map<String, Object> props, Class<T> targetType) {
        return objectMapper.convertValue(props, targetType);
    }
}
