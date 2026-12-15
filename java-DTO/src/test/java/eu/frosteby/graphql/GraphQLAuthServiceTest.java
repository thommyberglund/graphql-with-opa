package eu.frosteby.graphql;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraphQLAuthServiceTest {

    private GraphQLAuthService authService;

    @BeforeEach
    void setUp() {
        authService = new GraphQLAuthService();
        authService.authEnabled = true;
        OpaClient opaClient = new OpaClient();
        opaClient.enabled = false;
        authService.opaClient = opaClient;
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
    void authorizeRejectsAnonymousCaller() {
        SecurityIdentity anonymous = QuarkusSecurityIdentity.builder().setAnonymous(true).build();

        assertThrows(GraphQLAuthException.class, () ->
                authService.authorize(anonymous, "query", "characters", "Character", Map.of()));
        assertThrows(GraphQLAuthException.class, () ->
                authService.authorize(null, "query", "characters", "Character", Map.of()));
    }

    @Test
    void authorizeLocalFallbackEnforcesMutationAndTypeRoles() {
        SecurityIdentity reader = identity("alice", "reader");
        SecurityIdentity guest = identity("eve", "guest");
        SecurityIdentity editor = identity("carol", "editor");
        SecurityIdentity admin = identity("bob", "admin");

        assertThrows(GraphQLAuthException.class, () ->
                authService.authorize(reader, "mutation", "createCharacter", "Character", Map.of()));

        assertThrows(GraphQLAuthException.class, () ->
                authService.authorize(guest, "query", "higherpowers", "HigherPower", Map.of()));

        OpaClient.OpaDecision editorDecision = authService.authorize(
                editor, "mutation", "updateCharacter", "Character", Map.of());
        assertTrue(editorDecision.allow());
        assertFalse(editorDecision.allowAllStatuses());

        OpaClient.OpaDecision adminDecision = authService.authorize(
                admin, "query", "higherpowers", "HigherPower", Map.of());
        assertTrue(adminDecision.allow());
        assertTrue(adminDecision.allowAllStatuses());
    }

    @Test
    void buildAuthParamsPopulatesExpectedParameters() {
        OpaClient.OpaDecision decision = new OpaClient.OpaDecision(
                true, false, Set.of("draft", "private"), true
        );
        Map<String, Object> params = authService.buildAuthParams(identity("alice", "reader"), decision);

        assertEquals(true, params.get("authEnabled"));
        assertEquals("alice", params.get("authUser"));
        assertEquals(List.of("reader"), params.get("authRoles"));
        assertEquals(false, params.get("allowAllStatuses"));
        assertEquals(Set.of("draft", "private"), Set.copyOf((List<String>) params.get("deniedStatuses")));
        assertEquals(true, params.get("requireOwnerMatch"));

        SecurityIdentity anonymous = QuarkusSecurityIdentity.builder().setAnonymous(true).build();
        Map<String, Object> anonParams = authService.buildAuthParams(anonymous, decision);
        assertNull(anonParams.get("authUser"));
        assertEquals(List.of(), anonParams.get("authRoles"));
    }

    @Test
    void isNodeAccessibleUsesOpaNodeDecisionsWhenAvailable() {
        Map<String, Object> charProps = Map.of("id", "char-1", "name", "Matt", "status", "active", "ownerId", "alice");
        Map<String, Object> secretProps = Map.of("id", "char-2", "name", "Secret", "status", "active", "ownerId", "bob");

        SecurityIdentity reader = identity("alice", "reader");
        OpaClient.OpaDecision fieldDecision = new OpaClient.OpaDecision(
                true, false, Set.of("draft", "private", "restricted"), false
        );

        Map<String, OpaClient.OpaDecision> nodeDecisions = Map.of(
                "char-1", new OpaClient.OpaDecision(true, false, Set.of("draft"), false),
                "char-2", new OpaClient.OpaDecision(false, false, Set.of(), false)
        );

        assertTrue(authService.isNodeAccessible(charProps, reader, fieldDecision, nodeDecisions));
        assertFalse(authService.isNodeAccessible(secretProps, reader, fieldDecision, nodeDecisions));
    }

    @Test
    void isNodeAccessibleFallsBackToStatusAndOwnerWhenNoNodeDecision() {
        Map<String, Object> draftChar = Map.of("id", "char-3", "name", "Draft", "status", "draft");
        Map<String, Object> publicChar = Map.of("id", "char-4", "name", "Public", "status", "active", "ownerId", "alice");
        Map<String, Object> bobChar = Map.of("id", "char-5", "name", "Secret", "status", "active", "ownerId", "bob");

        SecurityIdentity reader = identity("alice", "reader");
        OpaClient.OpaDecision readerDecision = new OpaClient.OpaDecision(
                true, false, Set.of("draft", "private", "restricted"), true
        );

        assertFalse(authService.isNodeAccessible(draftChar, reader, readerDecision, Map.of()));
        assertTrue(authService.isNodeAccessible(publicChar, reader, readerDecision, Map.of()));
        assertFalse(authService.isNodeAccessible(bobChar, reader, readerDecision, Map.of()));

        OpaClient.OpaDecision adminDecision = new OpaClient.OpaDecision(true, true, Set.of(), false);
        assertTrue(authService.isNodeAccessible(draftChar, reader, adminDecision, Map.of()));
    }

    @Test
    void isNodeAccessibleEnforcesOwnerMatchFromNodeDecision() {
        Map<String, Object> ownedByAlice = Map.of("id", "char-1", "status", "active", "ownerId", "alice");
        Map<String, Object> ownedByBob = Map.of("id", "char-2", "status", "active", "ownerId", "bob");

        SecurityIdentity alice = identity("alice", "reader");
        OpaClient.OpaDecision fieldDecision = new OpaClient.OpaDecision(true, false, Set.of(), false);
        Map<String, OpaClient.OpaDecision> nodeDecisions = Map.of(
                "char-1", new OpaClient.OpaDecision(true, false, Set.of(), true),
                "char-2", new OpaClient.OpaDecision(true, false, Set.of(), true)
        );

        assertTrue(authService.isNodeAccessible(ownedByAlice, alice, fieldDecision, nodeDecisions));
        assertFalse(authService.isNodeAccessible(ownedByBob, alice, fieldDecision, nodeDecisions));
    }
}
