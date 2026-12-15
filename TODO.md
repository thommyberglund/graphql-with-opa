# TODO: Förbättringar för OPA och RBAC

Kända brister och återstående uppgifter för att göra lösningen produktionsklar.

## Klart i denna branch (feature/auth-till-OPA)

- [x] **Behörighet per nod utan attribut på noderna** – `allowedRoles` är borttagen från
  alla GraphQL-schemas, Cypher WHERE-klausuler och Python-generatorn. Istället används
  OPA batch-beslut (`batch_decision`) med extern data (`data.permissions.nodes`).
- [x] **AD-grupper → roller via extern data** – `data.ad_directory` mappas till roller
  i OPA. Java skickar användarens roller från `SecurityIdentity`, men OPA kan även
  slå upp grupper via AD om `input.roles` är tom.
- [x] **Batch-beslut för nodeIds** – `OpaClient.batchEvaluate()` anropar
  `/v1/data/graphql/authz/batch_decision` och returnerar beslut per nodeId.

## Återstående

- [ ] **Fixa bugg i `isNodeAccessible` (`allowAllStatuses` hoppar över roll- och ägarkontroll)**
  - I `java-DTO/.../GraphQLAuthService.java` returnerar `isNodeAccessible` tidigt `true`
    när `decision.allowAllStatuses()` är `true` i fallback-läget (när OPA är av).
  - När OPA är på används per-node-beslut först, så buggen är mindre kritisk, men
    bör rättas i fallback-koden också.

- [ ] **Koppla typ- och fältnivå-RBAC till OPA (`graphql.rego`)**
  - Lägg till regler för `input.targetType` och `input.field` i `graphql.rego`
    (samt tester i `graphql_test.rego`).

- [ ] **Skydda GraphQL-introspection och GraphQL UI mot oautentiserade anrop**
  - Kräv autentisering på HTTP-/endpoint-nivå (t.ex. via `quarkus.http.auth.permission.*`).

- [ ] **Lägg till fält-/egenskapsnivå-RBAC (scalar properties) vid behov**

- [ ] **Implementera AD-synk-tjänst**
  - `examples/ad_sync_exempel.rego` och `examples/ad_directory.json` är exempel.
  - En riktig synk-tjänst (Java/Python) som periodiskt pushar AD-grupper och
    node-behörigheter till OPA:s Data API behövs för produktion.

- [ ] **Implementera mutationer med motsvarande auktorisering**
