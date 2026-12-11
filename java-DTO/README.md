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