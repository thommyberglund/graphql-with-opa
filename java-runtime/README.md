# java-runtime (Runtime-genererat GraphQL-schema med `neo4j-graphql-java`)

Den här varianten bygger GraphQL-schemat i runtime med `quarkus-vertx-graphql` och `neo4j-graphql-java` utifrån `src/main/resources/graphql/schema.graphqls`.

## Inget N+1-problem

Lösningen har **inte** N+1-problem mot varken Neo4j eller OPA:

- **1 Cypher-fråga mot Neo4j**: `neo4j-graphql-java` översätter hela GraphQL-trädet (inklusive nästlade relationer) till en enda Cypher-query med sub-projektioner.
- **1 OPA-anrop per rotfält**: `DataFetchingInterceptor` i `src/main/java/eu/frosteby/graphql/GraphQLRouter.java` körs bara på rotfältet (t.ex. `characters`), inte per nästlad nod.

## Säkerhetskompromisser på nästlade relationer

Det man vinner i färre anrop tappar man i kontroll på nästlad auktorisering:

1. **Ingen `WHERE`-pushdown på nästlade noder**: `@cypher`-satserna i `src/main/resources/graphql/schema.graphqls` filtrerar bara rotnoden `n`. Nästlade relationer hämtas ofiltrerade från Neo4j och filtreras i efterhand i Java via `filterNestedRecords` i `GraphQLRouter.java`.
2. **Känslig för vilka fält klienten väljer**: Om en klient t.ex. frågar `{ characters { name scenes { title } } }` utan att ta med `status`, `allowedRoles` och `ownerId` på `scenes`, finns de nycklarna inte i svars-mappen från Neo4j — då kan `filterNestedRecords` inte filtrera bort `draft`-/begränsade scener.
3. **OPA tillfrågas inte för nästlade typer**: OPA ser bara rotfältet och rotnodens typ (t.ex. `Character`), inte att klienten traverserar vidare till en skyddad nästlad typ (t.ex. `HigherPower`).

## Alternativ: `../java-DTO/` (SmallRye GraphQL)

I `../java-DTO/` körs auktorisering och Cypher `WHERE`-pushdown på varje nivå via genererade, batchade `@Source List<T>`-resolvers (`UNWIND $sourceIds`) tillsammans med `@RequestScoped`-cachning av `OpaDecision` (`OpaDecisionCache`) och generisk `ObjectMapper`-mappning — vilket löser bristerna ovan utan N+1-problem eller manuell mappning.
