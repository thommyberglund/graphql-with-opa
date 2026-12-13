package eu.frosteby.graphql;

import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.neo4j.graphql.Cypher;
import org.neo4j.graphql.SchemaBuilder;
import org.neo4j.graphql.SchemaConfig;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraphQLRouterTest {

    private GraphQLRouter router;

    @BeforeEach
    void setUp() {
        router = new GraphQLRouter();
        router.authEnabled = true;
    }

    private SecurityIdentity identity(String username, String... roles) {
        QuarkusSecurityIdentity.Builder builder = QuarkusSecurityIdentity.builder()
                .setPrincipal(() -> username);
        for (String role : roles) {
            builder.addRole(role);
        }
        return builder.build();
    }

    @Test
    void bindAuthParamsReplacesAllPlaceholders() {
        String raw = """
                MATCH (n:Character)
                WHERE NOT __authEnabled__
                   OR (
                        (n.allowedRoles IS NULL OR any(r IN n.allowedRoles WHERE r IN __authRoles__))
                        AND (__allowAllStatuses__ OR n.status IS NULL OR NOT toLower(n.status) IN __deniedStatuses__)
                        AND (NOT __requireOwnerMatch__ OR n.ownerId IS NULL OR n.ownerId = __authUser__)
                   )
                RETURN n
                """;

        String bound = router.bindAuthParams(raw);

        assertTrue(bound.contains("$authEnabled"));
        assertTrue(bound.contains("$authRoles"));
        assertTrue(bound.contains("$allowAllStatuses"));
        assertTrue(bound.contains("$deniedStatuses"));
        assertTrue(bound.contains("$requireOwnerMatch"));
        assertTrue(bound.contains("$authUser"));
        assertFalse(bound.contains("__auth"));
    }

    @Test
    void filterAuthorizedRecordsEnforcesAllowedRolesAndStatuses() {
        Map<String, Object> matt = Map.of("name", "Matt", "status", "active", "allowedRoles", List.of("admin"));
        Map<String, Object> camilla = Map.of("name", "Camilla", "status", "active", "allowedRoles", List.of("admin", "editor"));
        Map<String, Object> draftChar = Map.of("name", "Draft", "status", "draft");
        Map<String, Object> publicChar = Map.of("name", "Public", "status", "active");
        List<Object> records = List.of(matt, camilla, draftChar, publicChar);

        OpaClient.OpaDecision readerDecision = new OpaClient.OpaDecision(
                true, false, Set.of("draft", "private", "restricted"), false
        );
        List<Object> readerVisible = router.filterAuthorizedRecords(records, identity("alice", "reader"), readerDecision);
        assertEquals(1, readerVisible.size());
        assertEquals("Public", ((Map<?, ?>) readerVisible.getFirst()).get("name"));

        OpaClient.OpaDecision editorDecision = new OpaClient.OpaDecision(
                true, false, Set.of("private", "restricted"), false
        );
        List<Object> editorVisible = router.filterAuthorizedRecords(records, identity("carol", "editor"), editorDecision);
        assertEquals(3, editorVisible.size());
        assertTrue(editorVisible.stream().noneMatch(r -> "Matt".equals(((Map<?, ?>) r).get("name"))));

        OpaClient.OpaDecision adminDecision = new OpaClient.OpaDecision(true, true, Set.of(), false);
        List<Object> adminVisible = router.filterAuthorizedRecords(records, identity("bob", "admin"), adminDecision);
        assertEquals(4, adminVisible.size());
    }

    @Test
    void filterAuthorizedRecordsEnforcesOwnerMatchAndNestedLists() {
        Map<String, Object> scene = Map.of(
                "title", "Opening",
                "status", "active",
                "ownerId", "alice",
                "characters", List.of(
                        Map.of("name", "Matt", "status", "active", "allowedRoles", List.of("admin")),
                        Map.of("name", "Public", "status", "active", "ownerId", "alice")
                )
        );
        Map<String, Object> otherOwnerScene = Map.of(
                "title", "Secret",
                "status", "active",
                "ownerId", "bob"
        );

        OpaClient.OpaDecision decision = new OpaClient.OpaDecision(true, false, Set.of("draft"), true);
        List<Object> visible = router.filterAuthorizedRecords(
                List.of(scene, otherOwnerScene),
                identity("alice", "reader"),
                decision
        );

        assertEquals(1, visible.size());
        Map<?, ?> returnedScene = (Map<?, ?>) visible.getFirst();
        List<?> nestedChars = (List<?>) returnedScene.get("characters");
        assertEquals(1, nestedChars.size());
        assertEquals("Public", ((Map<?, ?>) nestedChars.getFirst()).get("name"));
    }

    @Test
    void nestedQueryPushesAuthWhereIntoNestedCypherAndChecksNestedTypes() throws IOException {
        String sdl;
        try (InputStream is = Objects.requireNonNull(getClass().getResourceAsStream("/graphql/schema.graphqls"))) {
            sdl = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }

        List<String> evaluatedTargets = new ArrayList<>();
        router.opaClient = new OpaClient() {
            @Override
            public boolean isEnabled() {
                return true;
            }

            @Override
            public OpaDecision evaluate(
                    String user,
                    List<String> roles,
                    String operation,
                    String field,
                    String targetType,
                    Map<String, Object> arguments
            ) {
                evaluatedTargets.add(field + ":" + targetType);
                boolean allow = !"HigherPower".equals(targetType) || roles.contains("admin");
                return new OpaDecision(allow, roles.contains("admin"), Set.of("draft"), false);
            }
        };

        AtomicReference<String> generatedCypher = new AtomicReference<>();
        GraphQLSchema schema = SchemaBuilder.buildSchema(sdl, new SchemaConfig(), (env, delegate) -> {
            SecurityIdentity caller = env.getGraphQlContext().get(SecurityIdentity.class);
            router.doKontrollAvRoller(env, caller, false);
            Cypher cypher = delegate.get(env);
            generatedCypher.set(router.bindAuthParams(cypher.getQuery()));
            return List.of();
        });
        GraphQL graphQL = GraphQL.newGraphQL(schema).build();

        // Reader denied when traversing into HigherPower
        ExecutionResult readerResult = graphQL.execute(builder -> builder
                .query("{ locations { name higherpowers { name } } }")
                .graphQLContext(Map.of(SecurityIdentity.class, identity("alice", "reader")))
        );
        assertFalse(readerResult.getErrors().isEmpty());
        assertTrue(readerResult.getErrors().getFirst().getMessage().contains("higherpowers"));
        assertEquals(List.of("locations:Location", "higherpowers:HigherPower"), evaluatedTargets);

        // Admin allowed and Cypher contains auth WHERE for both root Location and nested HigherPower
        evaluatedTargets.clear();
        ExecutionResult adminResult = graphQL.execute(builder -> builder
                .query("{ locations { name higherpowers { name } } }")
                .graphQLContext(Map.of(SecurityIdentity.class, identity("bob", "admin")))
        );
        assertTrue(adminResult.getErrors().isEmpty(), () -> "Unexpected errors: " + adminResult.getErrors());
        assertEquals(List.of("locations:Location", "higherpowers:HigherPower"), evaluatedTargets);
        assertNotNull(generatedCypher.get());
        String cypher = generatedCypher.get();
        assertTrue(cypher.contains("MATCH (n:Location)"), cypher);
        assertTrue(cypher.contains("<-[:EXPANDS_INTO]-(n:HigherPower)"), cypher);
        assertFalse(cypher.contains("__auth"), cypher);
        int authWhereCount = cypher.split("\\$authEnabled", -1).length - 1;
        assertEquals(2, authWhereCount, "Expected auth WHERE push-down on both root and nested relation:\n" + cypher);
    }
}
