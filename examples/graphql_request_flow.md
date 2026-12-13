# Flöde för ett GraphQL-anrop i `java-DTO`

Exempel på vad som händer steg för steg när följande anrop skickas mot `java-DTO`:

```bash
curl -s -u alice:alice123 http://localhost:8080/graphql \
  -H "Content-Type: application/json" \
  -d '{"query":"{ characters { id name status } }"}'
```

## 1. HTTP & Basic Auth (Quarkus Security)
- Vert.x tar emot `POST /graphql` med headern `Authorization: Basic ...` för `alice:alice123`.
- Quarkus verifierar lösenordet mot konfigurationen i `java-DTO/src/main/resources/application.properties` och bygger en `SecurityIdentity` med:
  - `principal`: `"alice"`
  - `roles`: `["reader"]`

## 2. GraphQL-routning (SmallRye GraphQL)
- SmallRye GraphQL parsar `{"query":"{ characters { id name status } }"}` och matchar rotfältet `characters` mot `@Query("characters")` i `java-DTO/src/main/java/eu/frosteby/graphql/GraphQLResource.java`.

## 3. Auktorisering mot OPA
- `GraphQLResource.characters()` anropar `authService.authorize("query", "characters", "Character", Map.of())` i `java-DTO/src/main/java/eu/frosteby/graphql/GraphQLAuthService.java`.
- Eftersom `app.graphql.auth.enabled=true` och `app.opa.enabled=true` skickar `java-DTO/src/main/java/eu/frosteby/graphql/OpaClient.java` en `POST` till `OPA_URL` (`/v1/data/graphql/authz/decision`) med:

```json
{
  "input": {
    "user": "alice",
    "roles": ["reader"],
    "operation": "query",
    "field": "characters",
    "targetType": "Character",
    "arguments": {}
  }
}
```

- Regeln för `"reader"` + `input.operation == "query"` i `java-DTO/opa/graphql.rego` matchar och OPA svarar:

```json
{
  "result": {
    "allow": true,
    "allowAllStatuses": false,
    "deniedStatuses": ["draft", "private", "restricted"],
    "requireOwnerMatch": false
  }
}
```

- `decision.allow()` är `true` och exekveringen fortsätter.

## 4. Fråga mot Neo4j (med `WHERE`-pushdown)
- `repository.findCharacters(decision)` i `java-DTO/src/main/java/eu/frosteby/graphql/Neo4jGraphRepository.java` kör följande Cypher-query i en read-transaktion:

```cypher
MATCH (n:Character)
WHERE NOT $authEnabled
   OR (
        (n.allowedRoles IS NULL OR any(r IN n.allowedRoles WHERE r IN $authRoles))
        AND ($allowAllStatuses OR n.status IS NULL OR NOT toLower(n.status) IN $deniedStatuses)
        AND (NOT $requireOwnerMatch OR n.ownerId IS NULL OR n.ownerId = $authUser)
   )
RETURN n
```

med parametrarna:
- `$authEnabled = true`
- `$authUser = "alice"`
- `$authRoles = ["reader"]`
- `$allowAllStatuses = false`
- `$deniedStatuses = ["draft", "private", "restricted"]`
- `$requireOwnerMatch = false`

Neo4j filtrerar alltså bort alla `Character`-noder som har `status` i `draft`/`private`/`restricted` eller som har en `allowedRoles`-lista som inte innehåller `"reader"`.

## 5. Defense-in-depth & DTO-mappning i Java
- Varje returnerad Neo4j-`Node` dubbelkontrolleras av `authService.isNodeAccessible(...)` i `Neo4jGraphRepository.java`.
- Godkända noder mappas av `toCharacter(node)` till byggtidsgenererade `eu.frosteby.graphql.dto.Character`-objekt.

## 6. Inga `@Source`-anrop + JSON-svar
- Eftersom frågan bara ber om skalärfälten `{ id name status }` anropas **inga** `@Source`-metoder (`scenes`, `povCharacterScenes`, `characters`) — det blir alltså bara **1 OPA-anrop och 1 Neo4j-query**.
- SmallRye GraphQL läser `getId()`, `getName()` och `getStatus()` på varje `Character`-DTO och returnerar JSON-svaret:

```json
{
  "data": {
    "characters": [
      { "id": "...", "name": "...", "status": "active" }
    ]
  }
}
```
