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
    void isNodeAccessibleEnforcesRolesStatusesAndOwnerMatch() {
        Map<String, Object> matt = Map.of("name", "Matt", "status", "active", "allowedRoles", List.of("admin"));
        Map<String, Object> camilla = Map.of("name", "Camilla", "status", "active", "allowedRoles", List.of("admin", "editor"));
        Map<String, Object> draftChar = Map.of("name", "Draft", "status", "draft");
        Map<String, Object> publicChar = Map.of("name", "Public", "status", "active", "ownerId", "alice");
        Map<String, Object> bobChar = Map.of("name", "Secret", "status", "active", "ownerId", "bob");

        SecurityIdentity reader = identity("alice", "reader");
        SecurityIdentity editor = identity("carol", "editor");
        SecurityIdentity admin = identity("bob", "admin");

        OpaClient.OpaDecision readerDecision = new OpaClient.OpaDecision(
                true, false, Set.of("draft", "private", "restricted"), true
        );
        assertFalse(authService.isNodeAccessible(matt, reader, readerDecision));
        assertFalse(authService.isNodeAccessible(camilla, reader, readerDecision));
        assertFalse(authService.isNodeAccessible(draftChar, reader, readerDecision));
        assertTrue(authService.isNodeAccessible(publicChar, reader, readerDecision));
        assertFalse(authService.isNodeAccessible(bobChar, reader, readerDecision));

        OpaClient.OpaDecision editorDecision = new OpaClient.OpaDecision(
                true, false, Set.of("private", "restricted"), false
        );
        assertFalse(authService.isNodeAccessible(matt, editor, editorDecision));
        assertTrue(authService.isNodeAccessible(camilla, editor, editorDecision));
        assertTrue(authService.isNodeAccessible(draftChar, editor, editorDecision));
        assertTrue(authService.isNodeAccessible(bobChar, editor, editorDecision));

        OpaClient.OpaDecision adminDecision = new OpaClient.OpaDecision(true, true, Set.of(), false);
        assertTrue(authService.isNodeAccessible(matt, admin, adminDecision));
        assertTrue(authService.isNodeAccessible(draftChar, admin, adminDecision));
    }
}
