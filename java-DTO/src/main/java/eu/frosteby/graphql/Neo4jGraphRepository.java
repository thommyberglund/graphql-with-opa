package eu.frosteby.graphql;

import eu.frosteby.graphql.dto.Character;
import eu.frosteby.graphql.dto.HigherPower;
import eu.frosteby.graphql.dto.Location;
import eu.frosteby.graphql.dto.Organization;
import eu.frosteby.graphql.dto.PlotThread;
import eu.frosteby.graphql.dto.Scene;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Value;
import org.neo4j.driver.types.Node;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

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

    @Inject
    Driver driver;

    @Inject
    GraphQLAuthService authService;

    public List<Character> findCharacters(OpaClient.OpaDecision decision) {
        return findNodes("Character", decision, this::toCharacter);
    }

    public List<HigherPower> findHigherPowers(OpaClient.OpaDecision decision) {
        return findNodes("HigherPower", decision, this::toHigherPower);
    }

    public List<Location> findLocations(OpaClient.OpaDecision decision) {
        return findNodes("Location", decision, this::toLocation);
    }

    public List<Organization> findOrganizations(OpaClient.OpaDecision decision) {
        return findNodes("Organization", decision, this::toOrganization);
    }

    public List<PlotThread> findPlotThreads(OpaClient.OpaDecision decision) {
        return findNodes("PlotThread", decision, this::toPlotThread);
    }

    public List<Scene> findScenes(OpaClient.OpaDecision decision) {
        return findNodes("Scene", decision, this::toScene);
    }

    public <T> List<T> findRelated(
            String sourceLabel,
            String sourceId,
            String relPattern,
            String targetLabel,
            OpaClient.OpaDecision decision,
            Function<Node, T> mapper
    ) {
        if (sourceId == null) {
            return List.of();
        }
        String query = "MATCH (s:" + sourceLabel + " {id: $sourceId})" + relPattern + "(n:" + targetLabel + ")\n"
                + AUTH_WHERE_CLAUSE
                + "RETURN DISTINCT n";
        Map<String, Object> params = new HashMap<>(authService.buildAuthParams(decision));
        params.put("sourceId", sourceId);
        return executeAuthorizedQuery(query, params, decision, mapper);
    }

    private <T> List<T> findNodes(
            String label,
            OpaClient.OpaDecision decision,
            Function<Node, T> mapper
    ) {
        String query = "MATCH (n:" + label + ")\n"
                + AUTH_WHERE_CLAUSE
                + "RETURN n";
        Map<String, Object> params = authService.buildAuthParams(decision);
        return executeAuthorizedQuery(query, params, decision, mapper);
    }

    private <T> List<T> executeAuthorizedQuery(
            String query,
            Map<String, Object> params,
            OpaClient.OpaDecision decision,
            Function<Node, T> mapper
    ) {
        SecurityIdentity caller = authService.currentIdentity();
        try (var session = driver.session()) {
            List<Node> nodes = session.executeRead(tx -> tx.run(query, params)
                    .list(r -> r.get("n").asNode()));
            return nodes.stream()
                    .filter(node -> authService.isNodeAccessible(node.asMap(), caller, decision))
                    .map(mapper)
                    .toList();
        }
    }

    public Character toCharacter(Node node) {
        Character dto = new Character();
        dto.setId(str(node, "id"));
        dto.setName(str(node, "name"));
        dto.setOccupation(str(node, "occupation"));
        dto.setPov_eligible(bool(node, "pov_eligible"));
        dto.setRole(str(node, "role"));
        dto.setStatus(str(node, "status"));
        dto.setAllowedRoles(strList(node, "allowedRoles"));
        return dto;
    }

    public HigherPower toHigherPower(Node node) {
        HigherPower dto = new HigherPower();
        dto.setId(str(node, "id"));
        dto.setKind(str(node, "kind"));
        dto.setName(str(node, "name"));
        dto.setPrinciple(str(node, "principle"));
        dto.setStatus(str(node, "status"));
        dto.setAllowedRoles(strList(node, "allowedRoles"));
        return dto;
    }

    public Location toLocation(Node node) {
        Location dto = new Location();
        dto.setId(str(node, "id"));
        dto.setKind(str(node, "kind"));
        dto.setName(str(node, "name"));
        dto.setStatus(str(node, "status"));
        dto.setAllowedRoles(strList(node, "allowedRoles"));
        return dto;
    }

    public Organization toOrganization(Node node) {
        Organization dto = new Organization();
        dto.setActivity(str(node, "activity"));
        dto.setId(str(node, "id"));
        dto.setKind(str(node, "kind"));
        dto.setName(str(node, "name"));
        dto.setStatus(str(node, "status"));
        dto.setAllowedRoles(strList(node, "allowedRoles"));
        return dto;
    }

    public PlotThread toPlotThread(Node node) {
        PlotThread dto = new PlotThread();
        dto.setId(str(node, "id"));
        dto.setStatus(str(node, "status"));
        dto.setTitle(str(node, "title"));
        dto.setAllowedRoles(strList(node, "allowedRoles"));
        return dto;
    }

    public Scene toScene(Node node) {
        Scene dto = new Scene();
        dto.setChapter(integer(node, "chapter"));
        dto.setId(str(node, "id"));
        dto.setLocation(str(node, "location"));
        dto.setScene_id(str(node, "scene_id"));
        dto.setScene_number(integer(node, "scene_number"));
        dto.setStatus(str(node, "status"));
        dto.setTitle(str(node, "title"));
        dto.setAllowedRoles(strList(node, "allowedRoles"));
        return dto;
    }

    private String str(Node node, String key) {
        Value value = node.get(key);
        return value.isNull() ? null : value.asString();
    }

    private Boolean bool(Node node, String key) {
        Value value = node.get(key);
        return value.isNull() ? null : value.asBoolean();
    }

    private Integer integer(Node node, String key) {
        Value value = node.get(key);
        return value.isNull() ? null : value.asInt();
    }

    private List<String> strList(Node node, String key) {
        Value value = node.get(key);
        return value.isNull() ? null : value.asList(Value::asString);
    }
}
