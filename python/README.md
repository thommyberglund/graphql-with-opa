# python (`apoc_to_graphqls.py`)

Python-delen konverterar en Neo4j-schemaexport från `CALL apoc.meta.schema()` (t.ex. `java-DTO/schema.json`) till:

1. **GraphQL SDL (`.graphqls`)** — för antingen SmallRye GraphQL (`../java-DTO/`) eller `neo4j-graphql-java` (`../java-runtime/`).
2. **Komplett SmallRye GraphQL-kodgenerering (`--java-dto-dir`)** — uppdaterar `schema.graphqls`, genererar en helt schemastyrd `GraphQLResource.java` med batchade `@Source List<T>`-resolvers och synkar `<fieldsWithResolvers>` i `pom.xml`.

Skriptet använder bara Pythons standardbibliotek (inga externa runtime-beroenden).

---

## Indataformat (`schema.json`)

`unwrap_apoc_schema()` hanterar automatiskt tre vanliga exportformat från `CALL apoc.meta.schema()`:

- **Neo4j Browser / JS-driver**: `[{"keys": ["value"], "_fields": [{ ... }], "_fieldLookup": {"value": 0}}]`
- **cypher-shell JSON**: `[{"value": { ... }}]`
- **Ren JSON-objektstruktur**: `{ "Character": { "type": "node", ... } }`

---

## Hur konverteringen fungerar

1. **Filtrering av noder (`extract_graph_model`)**:
   - Plockar ut alla poster med `"type": "node"` (utom interna labels som börjar med `_` och eventuella `--exclude`-labels).
2. **Egenskaper → GraphQL-typer (`map_property_type`)**:
   - Mappar APOC-typer via `TYPE_MAP` (`STRING` → `String`, `INTEGER`/`LONG` → `Int`, `FLOAT`/`DOUBLE` → `Float`, `BOOLEAN` → `Boolean`, `DATE`/`DATE_TIME`/`TIME`/`POINT` → custom scalars, `LIST` → `[T!]`).
   - Lägger till `!` (non-null) om `existence` eller `unique` är `true`.
   - I `--java-dto-dir`-läget läggs även `allowedRoles: [String!]` till på varje nodtyp för RBAC-stöd.
3. **Relationer & namnkonflikter**:
   - Genererar fältnamn som `pluralize(to_camel_case(target_label))` (t.ex. `Scene` → `scenes`, `HigherPower` → `higherpowers`).
   - Om flera relationstyper pekar mot samma måltyp disambigueras de med relationstypen som prefix: `<relType><Target>s` (t.ex. `POV_CHARACTER` → `povCharacterScenes`, `FORMERLY_RULED` → `formerlyRuledLocations`).
   - Riktning översätts till Cypher-mönster (`OUT` → `-[:REL]->`, `IN` → `<-[:REL]-`).
4. **SmallRye GraphQL-generering (`generate_smallrye_resource`)**:
   - Skapar en `@Query`-metod per nodtyp som anropar `Neo4jGraphRepository.findNodes(...)`.
   - Skapar en batchad `@Source List<T>`-metod per relation med `@Name("<graphql-fält>")` och unikt Java-metodnamn (t.ex. `characterScenes`, `sceneLocations`) för att undvika krockar vid Java type erasure och eliminera N+1 mot Neo4j.
   - Uppdaterar `<fieldsWithResolvers>` i `pom.xml` (`update_pom_fields_with_resolvers`) så `graphql-codegen-maven-plugin` utelämnar relationsfälten från DTO-klasserna (annars krockar de med `@Source` vid Quarkus-bygge).

---

## Användning

### 1. Uppdatera hela `java-DTO` eller `java-runtime` från `schema.json`

```bash
# SmallRye GraphQL (java-DTO): schema.graphqls + batchad GraphQLResource.java + pom.xml
python3 python/apoc_to_graphqls.py java-DTO/schema.json --java-dto-dir java-DTO

# Runtime neo4j-graphql-java (java-runtime): schema.graphqls med nästlad @cypher-auth
python3 python/apoc_to_graphqls.py java-DTO/schema.json --java-runtime-dir java-runtime
```

Detta skriver/uppdaterar:
- `java-DTO/src/main/resources/graphql/schema.graphqls`
- `java-DTO/src/main/java/eu/frosteby/graphql/GraphQLResource.java`
- `java-DTO/pom.xml` (`<fieldsWithResolvers>`)

### 2. Generera enbart `.graphqls`

```bash
# Ren SDL inkl. type Query
python3 python/apoc_to_graphqls.py java-DTO/schema.json -o schema.graphqls

# Med @relation-direktiv för neo4j-graphql-java (utelämnar type Query)
python3 python/apoc_to_graphqls.py java-DTO/schema.json --with-directives -o schema.graphqls

# Bara utgående relationer och exkludera vissa labels
python3 python/apoc_to_graphqls.py java-DTO/schema.json --out-only --exclude InternalNode
```

### CLI-flaggor

| Flagga | Beskrivning |
| --- | --- |
| `input` | Sökväg till exporterad `schema.json` från `apoc.meta.schema()`. |
| `-o`, `--output` | Utfil för `.graphqls` (standard: `schema.graphqls`). |
| `--java-dto-dir` | Genererar `schema.graphqls`, `GraphQLResource.java` och uppdaterar `pom.xml` i angiven `java-DTO`-katalog. |
| `--java-runtime-dir` | Genererar `schema.graphqls` med `@cypher` `WHERE`-pushdown på både rot- och relationsfält i angiven `java-runtime`-katalog. |
| `--package` | Java-paket för genererad `GraphQLResource` (standard: `eu.frosteby.graphql`). |
| `--with-directives` | Genererar `@relation(name: ..., direction: ...)` för `neo4j-graphql-java`. |
| `--out-only` | Tar bara med utgående relationer (`direction: out`). |
| `--exclude` | En eller flera nod-labels som ska hoppas över. |

---

## Tester

Kör enhetstesterna i `python/test_apoc_to_graphqls.py`:

```bash
python3 -m unittest discover -s python -v
```
