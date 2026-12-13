# java-DTO (SmallRye GraphQL med byggtidsgenererade DTO:er)

Den här varianten genererar både GraphQL-resursen (`src/main/java/eu/frosteby/graphql/GraphQLResource.java`) och Java-DTO:er vid byggtid från `schema.json` → `src/main/resources/graphql/schema.graphqls` (`../python/apoc_to_graphqls.py` + `graphql-codegen-maven-plugin`) och exponerar API:t med Quarkus SmallRye GraphQL.

## Fördelar

1. **Full auktorisering och `WHERE`-pushdown på alla nivåer**: Både rot-queries (`Neo4jGraphRepository.findNodes`) och nästlade relationer (`Neo4jGraphRepository.findRelatedBatch`) filtrerar varje traverserad nod direkt i Cypher (`AUTH_WHERE_CLAUSE`) och i `GraphQLAuthService.isNodeAccessible`.
2. **Oberoende av klientens fälturval**: `status`, `allowedRoles` och `ownerId` filtreras i Neo4j och kontrolleras mot fullständiga `Node`-objekt i Java — även om klienten t.ex. bara ber om `{ characters { name scenes { title } } }`.
3. **OPA tillfrågas även för nästlade typer**: Varje `@Source`-resolver anropar `GraphQLAuthService.authorize(...)`, så OPA (eller `TYPE_ROLES`) ser även nästlade typer som `HigherPower`.
4. **Inget N+1 mot Neo4j eller OPA**: `@Source List<T>`-resolvers batchar varje relationsnivå i **1 Cypher-fråga** med `UNWIND $sourceIds`, och `OpaDecisionCache` (`@RequestScoped`) cachar OPA-beslut per `(user, operation, field, targetType)` under samma HTTP-request.
5. **Schemabeoende handskriven Java-kod**: `Neo4jGraphRepository` mappar noder generiskt med Jackson `ObjectMapper` och `../python/apoc_to_graphqls.py --java-dto-dir java-DTO` genererar `schema.graphqls`, `GraphQLResource.java` och `pom.xml` (`<fieldsWithResolvers>`) direkt från `schema.json`.
6. **Byggtidsvalidering och typsäkerhet**: DTO:er och SmallRye GraphQL-schemat valideras vid kompilering och Quarkus-bygge i stället för vid runtime.

## Nackdelar / att tänka på

1. **1 Cypher-fråga per relationsnivå**: Till skillnad från `../java-runtime/` (som gör 1 total Cypher-fråga för hela trädet) gör `java-DTO` 1 batchad Cypher-fråga per nivå i en nästlad GraphQL-query (t.ex. 3 frågor för 3 nivåer, oberoende av antal noder).
2. **Extra kodgenereringssteg vid schemaändring**: När Neo4j-grafen ändras regenererar man med:
   ```bash
   python3 python/apoc_to_graphqls.py java-DTO/schema.json --java-dto-dir java-DTO
   ```
   och bygger om med Maven.
3. **Kvarvarande härdning**: Se `../TODO.md` för punkter som HTTP-skydd för introspection/GraphQL UI, justering av `isNodeAccessible` (`allowAllStatuses`) och mutationer.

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