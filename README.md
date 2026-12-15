# json-to-graphqls

Python-delen gör om ett `schema.json` (från Neo4j APOC) till `schema.graphqls`.

## Auktorisering: OPA + extern data (AD)

Behörighet sätts **inte** som attribut på noderna (`allowedRoles` finns inte längre).
Istället används OPA med extern data:

- `data.ad_directory` – synkas från AD: användare → grupper, grupp → app-roller
- `data.permissions.nodes` – `nodeId → {roles, owner}` mappning per nod

Java skickar `nodeIds` i batch till OPA (`/v1/data/graphql/authz/batch_decision`) och
filtrerar resultatet utifrån beslutet. Ingen behörighetsproperty behövs på noderna.

### Synka extern data till OPA

```bash
# AD-grupper → roller
curl -X PUT http://localhost:8181/v1/data/ad_directory \
  -H "Content-Type: application/json" \
  -d '{
    "users": {"alice": ["Neo4j-GraphQL-Readers"], "bob": ["Neo4j-GraphQL-Admins"]},
    "role_map": {
      "Neo4j-GraphQL-Readers": ["reader"],
      "Neo4j-GraphQL-Editors": ["editor"],
      "Neo4j-GraphQL-Admins": ["admin"]
    }
  }'

# Node-behörigheter
curl -X PUT http://localhost:8181/v1/data/permissions \
  -H "Content-Type: application/json" \
  -d '{
    "nodes": {
      "char-1": {"roles": ["admin", "editor"], "owner": "alice"},
      "char-2": {"roles": ["admin"], "owner": "bob"}
    }
  }'
```

Se `examples/ad_sync_exempel.rego` för ett komplett exempel.

`compose.yaml` startar en OPA-server för test.

## Exempel för cURL

```
# Kolla laddade policies
curl -s http://localhost:8181/v1/policies | jq '.result[].id'

 1) Unauthenticated -> "Unauthorized: authentication is required."
curl -s http://localhost:8080/graphql \
  -H "Content-Type: application/json" \
  -d '{"query":"{ characters { id name status } }"}'

 2) Reader (alice) -> tillåten, noder utan behörighet filtreras bort via OPA
curl -s -u alice:alice123 http://localhost:8080/graphql \
  -H "Content-Type: application/json" \
  -d '{"query":"{ characters { id name status } }"}'

 3) Editor (carol) -> tillåten
curl -s -u carol:carol123 http://localhost:8080/graphql \
  -H "Content-Type: application/json" \
  -d '{"query":"{ characters { id name status } }"}'

 4) Admin (bob) -> tillåten, alla noder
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
    participant Router as GraphQL Interceptor
    participant OPA as OPA Server (extern data: AD + permissions)
    participant Neo4j as Neo4j Driver

    Client->>Auth: POST /graphql (Basic Auth + query)
    Auth->>Router: SecurityIdentity (roller från inloggning)
    Router->>OPA: POST /v1/data/graphql/authz/decision (user, roles, operation, field, targetType)
    OPA-->>Router: OpaDecision (allow, allowAllStatuses, deniedStatuses, requireOwnerMatch)
    Router->>Neo4j: Cypher med status/owner push-down
    Neo4j-->>Router: records
    Router->>OPA: POST /v1/data/graphql/authz/batch_decision (nodeIds)
    OPA-->>Router: per-node decisions från data.permissions.nodes
    Router-->>Client: filtrerade records
```
