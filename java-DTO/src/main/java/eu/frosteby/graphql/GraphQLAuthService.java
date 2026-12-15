package eu.frosteby.graphql;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.ContextNotActiveException;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@ApplicationScoped
public class GraphQLAuthService {

    private static final Set<String> MUTATION_ROLES = Set.of("admin", "editor");
    private static final Set<String> RESTRICTED_STATUSES = Set.of("draft", "private", "restricted");

    private static final Map<String, Set<String>> TYPE_ROLES = Map.of(
            "HigherPower", Set.of("admin", "editor", "reader")
    );

    @Inject
    OpaClient opaClient;

    @Inject
    OpaDecisionCache decisionCache;

    @Inject
    SecurityIdentity identity;

    @ConfigProperty(name = "app.graphql.auth.enabled", defaultValue = "true")
    boolean authEnabled;

    public OpaClient.OpaDecision authorize(
            String operation,
            String field,
            String targetType,
            Map<String, Object> arguments
    ) {
        return authorize(currentIdentity(), operation, field, targetType, arguments);
    }

    OpaClient.OpaDecision authorize(
            SecurityIdentity caller,
            String operation,
            String field,
            String targetType,
            Map<String, Object> arguments
    ) {
        if (!authEnabled) {
            return new OpaClient.OpaDecision(true, true, Set.of(), false);
        }
        if (isAnonymous(caller)) {
            throw new GraphQLAuthException("Unauthorized: authentication is required.");
        }

        if (opaClient != null && opaClient.isEnabled()) {
            String username = caller.getPrincipal().getName();
            List<String> roles = List.copyOf(caller.getRoles());
            OpaClient.OpaDecision decision = evaluateOpaCached(
                    username, roles, operation, field, targetType, arguments
            );
            if (!decision.allow()) {
                throw new GraphQLAuthException("Förbjuden: OPA policy '" + field + "'");
            }
            return decision;
        }

        boolean isMutation = "mutation".equalsIgnoreCase(operation);
        if (isMutation && !hasAnyRole(caller, MUTATION_ROLES)) {
            throw new GraphQLAuthException("Förbjuden: mutering kräver en av dessa roller: " + MUTATION_ROLES);
        }

        Set<String> requiredTypeRoles = TYPE_ROLES.get(targetType);
        if (requiredTypeRoles != null && !hasAnyRole(caller, requiredTypeRoles)) {
            throw new GraphQLAuthException("Förbjuden: access till '" + targetType + "' kräver roller av typen " + requiredTypeRoles);
        }
        return new OpaClient.OpaDecision(true, caller.hasRole("admin"), RESTRICTED_STATUSES, true);
    }

    public Map<String, Object> buildAuthParams(OpaClient.OpaDecision decision) {
        return buildAuthParams(currentIdentity(), decision);
    }

    Map<String, Object> buildAuthParams(SecurityIdentity caller, OpaClient.OpaDecision decision) {
        Map<String, Object> params = new HashMap<>();
        params.put("authEnabled", authEnabled);
        params.put("authUser", isAnonymous(caller) ? null : caller.getPrincipal().getName());
        params.put("authRoles", isAnonymous(caller) ? List.of() : List.copyOf(caller.getRoles()));
        params.put("allowAllStatuses", decision.allowAllStatuses());
        params.put("deniedStatuses", List.copyOf(decision.deniedStatuses()));
        params.put("requireOwnerMatch", decision.requireOwnerMatch());
        return params;
    }

    /**
     * Node-level access via OPA batch decision using external permission data.
     * No allowedRoles property is read from the node itself.
     */
    public Map<String, OpaClient.OpaDecision> authorizeNodes(List<String> nodeIds) {
        SecurityIdentity caller = currentIdentity();
        if (!authEnabled || isAnonymous(caller)) {
            return Map.of();
        }
        if (opaClient != null && opaClient.isEnabled()) {
            String username = caller.getPrincipal().getName();
            List<String> roles = List.copyOf(caller.getRoles());
            return opaClient.batchEvaluate(username, roles, nodeIds);
        }
        return Map.of();
    }

    public boolean isNodeAccessible(
            Map<String, Object> props,
            SecurityIdentity caller,
            OpaClient.OpaDecision decision,
            Map<String, OpaClient.OpaDecision> nodeDecisions
    ) {
        if (!authEnabled || props == null) {
            return true;
        }
        Object id = props.get("id");
        if (id instanceof String nodeId && nodeDecisions != null && !nodeDecisions.isEmpty()) {
            OpaClient.OpaDecision nodeDecision = nodeDecisions.get(nodeId);
            if (nodeDecision != null) {
                if (!nodeDecision.allow()) {
                    return false;
                }
                if (nodeDecision.requireOwnerMatch() && !isAnonymous(caller)) {
                    Object ownerId = props.get("ownerId");
                    if (ownerId instanceof String owner && !owner.equals(caller.getPrincipal().getName())) {
                        return false;
                    }
                }
                Object status = props.get("status");
                if (status instanceof String s && nodeDecision.deniedStatuses().contains(s.toLowerCase())) {
                    return false;
                }
                return true;
            }
        }
        if (decision.allowAllStatuses()) {
            return true;
        }
        Object status = props.get("status");
        if (status instanceof String s && decision.deniedStatuses().contains(s.toLowerCase())) {
            return false;
        }
        if (decision.requireOwnerMatch() && !isAnonymous(caller)) {
            Object ownerId = props.get("ownerId");
            if (ownerId instanceof String owner && !owner.equals(caller.getPrincipal().getName())) {
                return false;
            }
        }
        return true;
    }

    public SecurityIdentity currentIdentity() {
        return identity;
    }

    private OpaClient.OpaDecision evaluateOpaCached(
            String username,
            List<String> roles,
            String operation,
            String field,
            String targetType,
            Map<String, Object> arguments
    ) {
        boolean cacheable = decisionCache != null && (arguments == null || arguments.isEmpty());
        if (cacheable) {
            try {
                return decisionCache.getOrCompute(
                        username,
                        operation,
                        field,
                        targetType,
                        () -> opaClient.evaluate(username, roles, operation, field, targetType, arguments)
                );
            } catch (ContextNotActiveException ignored) {
            }
        }
        return opaClient.evaluate(username, roles, operation, field, targetType, arguments);
    }

    private boolean isAnonymous(SecurityIdentity caller) {
        return caller == null || caller.isAnonymous();
    }

    private boolean hasAnyRole(SecurityIdentity caller, Set<String> allowedRoles) {
        if (caller == null) {
            return false;
        }
        for (String role : allowedRoles) {
            if (caller.hasRole(role)) {
                return true;
            }
        }
        return false;
    }
}
