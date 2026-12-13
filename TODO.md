# TODO: Förbättringar för OPA och RBAC

Kända brister och återstående uppgifter för att göra lösningen produktionsklar ur ett OPA- och RBAC-perspektiv.

- [ ] **Fixa bugg i `isNodeAccessible` (`allowAllStatuses` hoppar över roll- och ägarkontroll)**
  - I `java-DTO/src/main/java/eu/frosteby/graphql/GraphQLAuthService.java` returnerar `isNodeAccessible` tidigt `true` när `decision.allowAllStatuses()` är `true`, vilket gör att kontrollerna för `allowedRoles` och `ownerId` hoppas över.
  - Cypher-filtret `AUTH_WHERE_CLAUSE` i `java-DTO/src/main/java/eu/frosteby/graphql/Neo4jGraphRepository.java` hoppar däremot bara över `status`-villkoret när `$allowAllStatuses` är `true`.
  - Anpassa `isNodeAccessible` (och motsvarande logik i `java-runtime/src/main/java/eu/frosteby/graphql/GraphQLRouter.java`) så att `allowAllStatuses` enbart styr `status`-kontrollen.

- [ ] **Koppla typ- och fältnivå-RBAC till OPA (`graphql.rego`)**
  - När `app.opa.enabled=true` används inte `TYPE_ROLES` i `java-DTO/src/main/java/eu/frosteby/graphql/GraphQLAuthService.java`, och `java-DTO/opa/graphql.rego` ignorerar i dag `input.field` och `input.targetType`.
  - Lägg till regler för `input.targetType` och `input.field` i `java-DTO/opa/graphql.rego` (samt tester i `java-DTO/opa/graphql_test.rego`).

- [ ] **Skydda GraphQL-introspection och GraphQL UI mot oautentiserade anrop**
  - Auktorisering sker i dag inne i `@Query`/`@Source`-metoder i `java-DTO/src/main/java/eu/frosteby/graphql/GraphQLResource.java`, vilket innebär att oautentiserade anropare fortfarande kan köra GraphQL-introspection (`__schema` / `__type`) och nå `/q/graphql-ui`.
  - Kräv autentisering på HTTP-/endpoint-nivå (t.ex. via `quarkus.http.auth.permission.*` i `java-DTO/src/main/resources/application.properties` eller `@Authenticated`) och överväg att stänga av introspection i produktion.

- [ ] **Lägg till fält-/egenskapsnivå-RBAC (scalar properties) vid behov**
  - Åtkomst styrs i dag per query, relation och nod, inte per enskilt fält på en DTO (t.ex. kan `allowedRoles` läsas av alla som har läsrättighet till noden).
  - Utvärdera vilka fält som behöver maskas/filtreras eller exkluderas beroende på roll eller OPA-beslut.

- [ ] **Låt OPA returnera effektiva roller vid AD-synk**
  - I dag hämtas `$authRoles` alltid från Quarkus `SecurityIdentity` i `GraphQLAuthService.buildAuthParams`.
  - Om OPA ska vara källa för AD-grupper (se `examples/ad_sync_exempel.rego`), låt OPA returnera användarens effektiva roller/grupper i `decision`-svaret och matcha `OpaClient`-kontraktet (`input.user`, `input.roles`, `input.operation`, `decision`-objekt).

- [x] **Eliminera N+1-anrop mot OPA och Neo4j på nästlade `@Source`-fält**
  - Löst i `java-DTO`: `python/apoc_to_graphqls.py` genererar batchade `@Source List<T>`-resolvers som använder `Neo4jGraphRepository.findRelatedBatch` (`UNWIND $sourceIds`), och `OpaDecisionCache` (`@RequestScoped`) cachar OPA-beslut per `(user, operation, field, targetType)`.

- [ ] **Implementera mutationer med motsvarande auktorisering**
  - `GraphQLAuthService` och `java-DTO/opa/graphql.rego` har redan stöd för `operation == "mutation"`, men `java-DTO/src/main/resources/graphql/schema.graphqls` och `GraphQLResource` exponerar i dag enbart läs-queries.
  - Lägg till `@Mutation`-metoder (i en separat `@GraphQLApi`-klass så de inte skrivs över vid regenerering av `GraphQLResource.java`, eller i `python/apoc_to_graphqls.py`), skrivoperationer i `Neo4jGraphRepository` och verifiera ägar-/rollkontroller vid skapande, uppdatering och borttagning.
