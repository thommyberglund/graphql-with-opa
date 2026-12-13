# java-runtime (Runtime-genererat GraphQL-schema med `neo4j-graphql-java`)

Den här varianten bygger GraphQL-schemat i runtime med `quarkus-vertx-graphql` och `neo4j-graphql-java` utifrån `src/main/resources/graphql/schema.graphqls` (som genereras från `schema.json` via `../python/apoc_to_graphqls.py --java-runtime-dir java-runtime`).

## Inget N+1-problem och nästlad auktorisering

- **1 Cypher-fråga mot Neo4j**: `neo4j-graphql-java` översätter hela GraphQL-trädet (inklusive nästlade relationer) till en enda Cypher-query med sub-projektioner.
- **Nästlad `WHERE`-pushdown i Cypher**: Både rotfälten i `type Query` och alla relationsfält i `src/main/resources/graphql/schema.graphqls` har `@cypher`-satser med `WHERE`-filter på `allowedRoles`, `status` och `ownerId`. Filtreringen sker i Neo4j även om klienten utelämnar dessa fält i sin GraphQL-fråga.
- **OPA-kontroll på nästlade typer**: `DataFetchingInterceptor` i `src/main/java/eu/frosteby/graphql/GraphQLRouter.java` inspekterar hela `env.getSelectionSet().getFields("**")` och auktoriserar varje unik traverserad objekttyp/fält mot OPA (eller `TYPE_ROLES`) innan Cypher körs mot Neo4j.

## Regenerera schema från `schema.json`

```bash
python3 python/apoc_to_graphqls.py java-DTO/schema.json --java-runtime-dir java-runtime
```

## Kvarvarande begränsningar

1. **Delade filterparametrar per fråga**: Alla nivåer i den genererade Cypher-frågan delar samma sammanslagna `$deniedStatuses` / `$allowAllStatuses` / `$requireOwnerMatch`-parametrar (den striktaste kombinationen av rot- och nästlade OPA-beslut).
2. **Föråldrat bibliotek**: `neo4j-graphql-java` underhålls inte längre aktivt, till skillnad från Quarkus SmallRye GraphQL i `../java-DTO/`.

## Alternativ: `../java-DTO/` (SmallRye GraphQL)

I `../java-DTO/` körs auktorisering och Cypher `WHERE`-pushdown på varje nivå via genererade, batchade `@Source List<T>`-resolvers (`UNWIND $sourceIds`) tillsammans med `@RequestScoped`-cachning av `OpaDecision` (`OpaDecisionCache`) och generisk `ObjectMapper`-mappning — med byggtidsvalidering och en aktiv Quarkus/SmallRye-stack.
