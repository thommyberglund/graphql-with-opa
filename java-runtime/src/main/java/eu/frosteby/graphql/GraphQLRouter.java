package eu.frosteby.graphql;

import graphql.GraphQL;
import graphql.GraphQLException;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.DataFetchingFieldSelectionSet;
import graphql.schema.FieldCoordinates;
import graphql.schema.GraphQLCodeRegistry;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLType;
import graphql.schema.GraphQLUnmodifiedType;
import graphql.schema.GraphQLTypeUtil;
import graphql.schema.PropertyDataFetcher;
import graphql.schema.SelectedField;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.QuarkusHttpUser;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import io.vertx.ext.web.handler.graphql.GraphQLHandler;
import io.vertx.ext.web.handler.graphql.GraphiQLHandler;
import io.vertx.ext.web.handler.graphql.GraphiQLHandlerOptions;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.neo4j.driver.Driver;
import org.neo4j.graphql.Cypher;
import org.neo4j.graphql.DataFetchingInterceptor;
import org.neo4j.graphql.SchemaBuilder;
import org.neo4j.graphql.SchemaConfig;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@ApplicationScoped
public class GraphQLRouter {

    private static final Set<String> MUTATION_ROLES = Set.of("admin", "editor");
    private static final Set<String> RESTRICTED_STATUSES = Set.of("draft", "private", "restricted");

    private static final Map<String, Set<String>> TYPE_ROLES = Map.of(
            "HigherPower", Set.of("admin", "editor", "reader")
    );

    @Inject
    Driver driver;

    @Inject
    OpaClient opaClient;

    @ConfigProperty(name = "app.graphql.auth.enabled", defaultValue = "true")
    boolean authEnabled;

    public void init(@Observes Router router) throws IOException {
        String sdl = loadSdl("/graphql/schema.graphqls");

        DataFetchingInterceptor interceptor = (env, delegate) -> {
            SecurityIdentity caller = env.getGraphQlContext().get(SecurityIdentity.class);
            boolean isMutation = env.getParentType() instanceof GraphQLNamedType named
                    && "Mutation".equals(named.getName());

            OpaClient.OpaDecision decision = doKontrollAvRoller(env, caller, isMutation);

            Cypher cypher = delegate.get(env);
            String fieldKey = env.getField().getAlias() != null
                    ? env.getField().getAlias()
                    : env.getField().getName();

            Map<String, Object> params = new HashMap<>(cypher.getParams());
            params.put("authEnabled", authEnabled);
            params.put("authUser", isAnonymous(caller) ? null : caller.getPrincipal().getName());
            params.put("authRoles", isAnonymous(caller) ? List.of() : List.copyOf(caller.getRoles()));
            params.put("allowAllStatuses", decision.allowAllStatuses());
            params.put("deniedStatuses", List.copyOf(decision.deniedStatuses()));
            params.put("requireOwnerMatch", decision.requireOwnerMatch());

            String query = bindAuthParams(cypher.getQuery());

            try (var session = driver.session()) {
                if (isMutation) {
                    return session.executeWrite(tx -> tx.run(query, params)
                            .list(r -> r.get(fieldKey).asObject()));
                }

                List<Object> records = session.executeRead(tx -> tx.run(query, params)
                        .list(r -> r.get(fieldKey).asObject()));

                List<Object> authorized = filterAuthorizedRecords(records, caller, decision);
                boolean isList = env.getFieldType().toString().startsWith("[");
                return isList ? authorized : (authorized.isEmpty() ? null : authorized.getFirst());
            }
        };

        GraphQLSchema baseSchema = SchemaBuilder.buildSchema(sdl, new SchemaConfig(), interceptor);
        GraphQLSchema schema = replaceAliasPropertyDataFetchers(baseSchema);
        GraphQL graphQL = GraphQL.newGraphQL(schema).build();

        GraphQLHandler graphQLHandler = GraphQLHandler.builder(graphQL)
                .beforeExecute(bc -> {
                    RoutingContext rc = bc.context();
                    SecurityIdentity resolved = rc.user() instanceof QuarkusHttpUser qUser
                            ? qUser.getSecurityIdentity()
                            : null;
                    bc.builder().graphQLContext(ctx -> {
                        if (resolved != null) {
                            ctx.put(SecurityIdentity.class, resolved);
                        }
                    });
                })
                .build();

        router.route("/graphql").handler(BodyHandler.create()).handler(graphQLHandler);
        router.route("/graphiql/*").handler(
                GraphiQLHandler.create(new GraphiQLHandlerOptions().setEnabled(true))
        );
    }

    OpaClient.OpaDecision doKontrollAvRoller(
            DataFetchingEnvironment env,
            SecurityIdentity caller,
            boolean isMutation
    ) {
        if (!authEnabled) {
            return new OpaClient.OpaDecision(true, true, Set.of(), false);
        }
        if (isAnonymous(caller)) {
            throw new GraphQLException("Unauthorized: authentication is required.");
        }

        String operation = isMutation ? "mutation" : "query";
        String rootField = env.getField().getName();
        String rootTargetType = unwrapTypeName(env.getFieldType());

        OpaClient.OpaDecision decision = authorizeTarget(
                caller, operation, rootField, rootTargetType, env.getArguments(), isMutation
        );

        DataFetchingFieldSelectionSet selectionSet = env.getSelectionSet();
        if (selectionSet != null) {
            Set<String> checked = new HashSet<>();
            checked.add(rootField + "|" + rootTargetType);

            for (SelectedField selected : selectionSet.getFields("**")) {
                GraphQLUnmodifiedType unwrapped = GraphQLTypeUtil.unwrapAll(selected.getType());
                if (!(unwrapped instanceof GraphQLObjectType objType) || objType.getName().startsWith("__")) {
                    continue;
                }
                String nestedField = selected.getName();
                String nestedType = objType.getName();
                if (!checked.add(nestedField + "|" + nestedType)) {
                    continue;
                }
                OpaClient.OpaDecision nestedDecision = authorizeTarget(
                        caller, "query", nestedField, nestedType, selected.getArguments(), false
                );
                decision = mergeDecisions(decision, nestedDecision);
            }
        }

        return decision;
    }

    private OpaClient.OpaDecision authorizeTarget(
            SecurityIdentity caller,
            String operation,
            String fieldName,
            String targetType,
            Map<String, Object> arguments,
            boolean isMutation
    ) {
        if (opaClient != null && opaClient.isEnabled()) {
            OpaClient.OpaDecision decision = opaClient.evaluate(
                    caller.getPrincipal().getName(),
                    List.copyOf(caller.getRoles()),
                    operation,
                    fieldName,
                    targetType,
                    arguments
            );
            if (!decision.allow()) {
                throw new GraphQLException("Forbidden: denied by OPA policy for '" + fieldName + "'");
            }
            return decision;
        }

        if (isMutation && !hasAnyRole(caller, MUTATION_ROLES)) {
            throw new GraphQLException("Forbidden: mutation requires one of roles " + MUTATION_ROLES);
        }

        Set<String> requiredTypeRoles = TYPE_ROLES.get(targetType);
        if (requiredTypeRoles != null && !hasAnyRole(caller, requiredTypeRoles)) {
            throw new GraphQLException("Forbidden: access to type '" + targetType + "' requires one of roles " + requiredTypeRoles);
        }
        return new OpaClient.OpaDecision(true, caller.hasRole("admin"), RESTRICTED_STATUSES, true);
    }

    private OpaClient.OpaDecision mergeDecisions(
            OpaClient.OpaDecision base,
            OpaClient.OpaDecision nested
    ) {
        Set<String> mergedDenied = new HashSet<>(base.deniedStatuses());
        mergedDenied.addAll(nested.deniedStatuses());
        return new OpaClient.OpaDecision(
                base.allow() && nested.allow(),
                base.allowAllStatuses() && nested.allowAllStatuses(),
                Set.copyOf(mergedDenied),
                base.requireOwnerMatch() || nested.requireOwnerMatch()
        );
    }

    String bindAuthParams(String query) {
        return query
                .replace("__authEnabled__", "$authEnabled")
                .replace("__authRoles__", "$authRoles")
                .replace("__allowAllStatuses__", "$allowAllStatuses")
                .replace("__deniedStatuses__", "$deniedStatuses")
                .replace("__requireOwnerMatch__", "$requireOwnerMatch")
                .replace("__authUser__", "$authUser");
    }

    List<Object> filterAuthorizedRecords(
            List<Object> records,
            SecurityIdentity caller,
            OpaClient.OpaDecision decision
    ) {
        if (!authEnabled || decision.allowAllStatuses()) {
            return records;
        }
        List<String> nodeIds = extractNodeIds(records);
        Map<String, OpaClient.OpaDecision> nodeDecisions = Map.of();
        if (opaClient != null && opaClient.isEnabled() && !nodeIds.isEmpty()) {
            nodeDecisions = opaClient.batchEvaluate(
                    caller.getPrincipal().getName(),
                    List.copyOf(caller.getRoles()),
                    nodeIds
            );
        }
        Map<String, OpaClient.OpaDecision> finalNodeDecisions = nodeDecisions;
        return records.stream()
                .filter(record -> isRecordAccessible(record, caller, decision, finalNodeDecisions))
                .map(value -> filterNestedRecords(value, caller, decision, finalNodeDecisions))
                .toList();
    }

    private List<String> extractNodeIds(List<Object> records) {
        List<String> ids = new ArrayList<>();
        for (Object record : records) {
            if (record instanceof Map<?, ?> map) {
                Object id = map.get("id");
                if (id != null) {
                    ids.add(String.valueOf(id));
                }
            }
        }
        return ids.stream().distinct().toList();
    }

    private boolean isRecordAccessible(
            Object record,
            SecurityIdentity caller,
            OpaClient.OpaDecision decision,
            Map<String, OpaClient.OpaDecision> nodeDecisions
    ) {
        if (!(record instanceof Map<?, ?> map)) {
            return true;
        }
        Object id = map.get("id");
        if (id instanceof String nodeId && !nodeDecisions.isEmpty()) {
            OpaClient.OpaDecision nodeDecision = nodeDecisions.get(nodeId);
            if (nodeDecision != null) {
                if (!nodeDecision.allow()) {
                    return false;
                }
                if (nodeDecision.requireOwnerMatch() && !isAnonymous(caller)) {
                    Object ownerId = map.get("ownerId");
                    if (ownerId instanceof String owner && !owner.equals(caller.getPrincipal().getName())) {
                        return false;
                    }
                }
                Object status = map.get("status");
                if (status instanceof String s && nodeDecision.deniedStatuses().contains(s.toLowerCase())) {
                    return false;
                }
                return true;
            }
        }
        Object status = map.get("status");
        if (status instanceof String s && decision.deniedStatuses().contains(s.toLowerCase())) {
            return false;
        }
        if (decision.requireOwnerMatch() && !isAnonymous(caller)) {
            Object ownerId = map.get("ownerId");
            if (ownerId instanceof String owner && !owner.equals(caller.getPrincipal().getName())) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private Object filterNestedRecords(
            Object value,
            SecurityIdentity caller,
            OpaClient.OpaDecision decision,
            Map<String, OpaClient.OpaDecision> nodeDecisions
    ) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(item -> isRecordAccessible(item, caller, decision, nodeDecisions))
                    .map(item -> filterNestedRecords(item, caller, decision, nodeDecisions))
                    .toList();
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> filtered = new HashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                filtered.put(String.valueOf(entry.getKey()), filterNestedRecords(entry.getValue(), caller, decision, nodeDecisions));
            }
            return filtered;
        }
        return value;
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

    private String unwrapTypeName(GraphQLType type) {
        GraphQLUnmodifiedType unwrapped = GraphQLTypeUtil.unwrapAll(type);
        return unwrapped.getName();
    }

    private GraphQLSchema replaceAliasPropertyDataFetchers(GraphQLSchema baseSchema) {
        GraphQLCodeRegistry.Builder codeRegistry = GraphQLCodeRegistry.newCodeRegistry(baseSchema.getCodeRegistry());
        for (GraphQLType type : baseSchema.getAllTypesAsList()) {
            if (type instanceof GraphQLObjectType objType
                    && !objType.getName().startsWith("__")
                    && !"Query".equals(objType.getName())
                    && !"Mutation".equals(objType.getName())
                    && !"Subscription".equals(objType.getName())) {
                for (GraphQLFieldDefinition field : objType.getFieldDefinitions()) {
                    FieldCoordinates coords = FieldCoordinates.coordinates(objType, field);
                    DataFetcher<?> existing = baseSchema.getCodeRegistry().getDataFetcher(coords, field);
                    if (existing != null && existing.getClass().getName().contains("AliasPropertyDataFetcher")) {
                        codeRegistry.dataFetcher(coords, (DataFetcher<Object>) env -> {
                            Object source = env.getSource();
                            String key = env.getField().getAlias() != null
                                    ? env.getField().getAlias()
                                    : env.getField().getName();
                            if (source instanceof Map<?, ?> map) {
                                return map.containsKey(key) ? map.get(key) : map.get(env.getField().getName());
                            }
                            return PropertyDataFetcher.fetching(key).get(env);
                        });
                    }
                }
            }
        }
        return baseSchema.transform(b -> b.codeRegistry(codeRegistry.build()));
    }

    private String loadSdl(String path) throws IOException {
        try (InputStream is = Objects.requireNonNull(getClass().getResourceAsStream(path),
                "Missing SDL file: " + path)) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
