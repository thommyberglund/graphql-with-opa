# json-to-graphqls

Python-delen är LLM-genererad och gör om ett schema.json till schema.graphqls. Källan i detta fall är ett uttag ut Neo4j.

/java/opa/graphql.rego innehåller definitionerna för OPA

compose.yaml är en docker-compose som startar en OPA för att testa mot.

## Exempel för cURL

```
# Kolla laddade policies
curl -s http://localhost:8181/v1/policies | jq '.result[].id'

# Kolla in i Neo4j 
curl -s -u neo4j:$PASS \
  -H "Content-Type: application/json" \
  -H "Accept: application/json" \
  -X POST http://$IP:$PORT/db/neo4j/query/v2 \
  -d '{
    "statement": "MATCH (c:Character {status: $status}) RETURN c.name AS name, c.allowedRoles as allowedroles",
    "parameters": { "status": "active" }
  }' | jq .


 1) Unauthenticated -> "Unauthorized: authentication is required."
curl -s http://localhost:8080/graphql \
  -H "Content-Type: application/json" \
  -d '{"query":"{ characters { id name status } }"}'

 2) Reader (alice) -> tillåten, draft/private/restricted nodes filtered out
curl -s -u alice:alice123 http://localhost:8080/graphql \
  -H "Content-Type: application/json" \
  -d '{"query":"{ characters { id name status } }"}'

 3) Editor (carol) -> tillåten, kan editera
curl -s -u carol:carol123 http://localhost:8080/graphql \
  -H "Content-Type: application/json" \
  -d '{"query":"{ characters { id name status } }"}'

 4) Admin (bob) -> tillåten, all statuses returned
curl -s -u bob:bob123 http://localhost:8080/graphql \
  -H "Content-Type: application/json" \
  -d '{"query":"{ characters { id name status } }"}'
```
## Authorization-flöde

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant Auth as Quarkus HTTP Auth
    participant Router as Vert.x GraphQLHandler
    participant Interceptor as GraphQLRouter Interceptor
    participant OPA as OpaClient / OPA Server
    participant Translator as neo4j-graphql-java
    participant Neo4j as Neo4j Driver

    Client->>Auth: POST /graphql (Basic Auth + query or mutation)
    Auth->>Router: RoutingContext with QuarkusHttpUser
    Router->>Router: beforeExecute: extract SecurityIdentity into GraphQLContext
    Router->>Interceptor: Execute root field

    alt app.graphql.auth.enabled = false
        Interceptor-->>Interceptor: Allow all (skip auth & filtering)
    else caller == null or caller.isAnonymous()
        Interceptor-->>Client: GraphQLException (Unauthorized)
    else Authenticated caller
        alt app.opa.enabled = true
            Interceptor->>OPA: POST /v1/data/graphql/authz/decision (user, roles, operation, field, targetType, arguments)
            OPA-->>Interceptor: OpaDecision (allow, allowAllStatuses, deniedStatuses, requireOwnerMatch)
        else app.opa.enabled = false (local fallback)
            Interceptor-->>Interceptor: Check MUTATION_ROLES & TYPE_ROLES
        end

        alt decision.allow = false
            Interceptor-->>Client: GraphQLException (Forbidden)
        else decision.allow = true
            Interceptor->>Translator: delegate.get(env) (@cypher in schema.graphqls)
            Translator-->>Interceptor: Cypher (query with placeholders, params)
            Interceptor-->>Interceptor: bindAuthParams() -> $authEnabled, $authUser, $authRoles, $allowAllStatuses, $deniedStatuses, $requireOwnerMatch

            alt Mutation
                Interceptor->>Neo4j: executeWrite(query, params)
                Neo4j-->>Interceptor: Write result
                Interceptor-->>Client: GraphQL JSON response
            else Query
                Interceptor->>Neo4j: executeRead(query, params) (WHERE push-down on allowedRoles, status, ownerId)
                Neo4j-->>Interceptor: Authorized records
                Interceptor->>Interceptor: filterAuthorizedRecords(records, caller, decision) (defense-in-depth on nested relations)
                Interceptor-->>Client: GraphQL JSON response
            end
        end
    end
```

# Open Policy Agent AD Sync

https://www.openpolicyagent.org/docs/external-data

En extern tjänst, exempelvis Python eller Java-backend syncar periodvis OPA med AD

