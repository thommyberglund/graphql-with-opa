#!/usr/bin/env python3
import argparse
import json
import re
from dataclasses import dataclass
from pathlib import Path
from typing import Any

# Map APOC property types to GraphQL scalars
TYPE_MAP = {
    "STRING": "String",
    "INTEGER": "Int",
    "LONG": "Int",
    "FLOAT": "Float",
    "DOUBLE": "Float",
    "BOOLEAN": "Boolean",
    "DATE": "Date",
    "DATE_TIME": "DateTime",
    "ZONED_DATE_TIME": "DateTime",
    "LOCAL_DATE_TIME": "DateTime",
    "TIME": "Time",
    "LOCAL_TIME": "Time",
    "POINT": "Point",
}


@dataclass(frozen=True)
class RelationField:
    source_label: str
    field_name: str
    target_label: str
    rel_type: str
    direction: str  # "OUT" or "IN"

    @property
    def cypher_pattern(self) -> str:
        if self.direction == "IN":
            return f"<-[:{self.rel_type}]-"
        return f"-[:{self.rel_type}]->"


@dataclass(frozen=True)
class NodeModel:
    label: str
    query_field: str
    properties: list[tuple[str, str]]
    relations: list[RelationField]


def to_camel_case(name: str) -> str:
    """Convert relationship/label names like ACTED_IN or MovieReview to camelCase."""
    parts = re.split(r"[^a-zA-Z0-9]+", name)
    parts = [p for p in parts if p]
    if not parts:
        return name.lower()
    return parts[0].lower() + "".join(p.capitalize() for p in parts[1:])


def pluralize(name: str) -> str:
    """Simple pluralizer for relationship field names."""
    if name.endswith("y") and len(name) > 1 and name[-2] not in "aeiou":
        return name[:-1] + "ies"
    if name.endswith("s"):
        return name + "es"
    return name + "s"


def map_property_type(prop_meta: dict[str, Any]) -> str:
    """Resolve scalar or list types and non-null constraints from APOC metadata."""
    raw_type = prop_meta.get("type", "STRING").upper()
    is_required = prop_meta.get("existence", False) or prop_meta.get("unique", False)
    bang = "!" if is_required else ""

    if raw_type == "LIST":
        # APOC sometimes exposes array element type via 'elements' or defaults to String
        elem_raw = prop_meta.get("elements", "STRING").upper()
        elem_gql = TYPE_MAP.get(elem_raw, "String")
        return f"[{elem_gql}!]{bang}"

    gql_type = TYPE_MAP.get(raw_type, "String")
    return f"{gql_type}{bang}"


def extract_graph_model(
    schema: dict[str, Any],
    include_incoming: bool = True,
    exclude_labels: set[str] | None = None,
    include_auth_fields: bool = False,
) -> list[NodeModel]:
    """Extract normalized node models (properties + disambiguated relationships) from APOC schema."""
    exclude_labels = exclude_labels or set()
    nodes = {
        label: meta
        for label, meta in schema.items()
        if isinstance(meta, dict)
        and meta.get("type") == "node"
        and label not in exclude_labels
        and not label.startswith("_")
    }

    models: list[NodeModel] = []
    for label, meta in sorted(nodes.items()):
        seen_field_names: set[str] = set()
        prop_list: list[tuple[str, str]] = []

        properties: dict[str, Any] = meta.get("properties", {})
        for prop_name, prop_meta in sorted(properties.items()):
            gql_type = map_property_type(prop_meta)
            prop_list.append((prop_name, gql_type))
            seen_field_names.add(prop_name)

        if include_auth_fields and "allowedRoles" not in seen_field_names:
            prop_list.append(("allowedRoles", "[String!]"))
            seen_field_names.add("allowedRoles")

        rel_list: list[RelationField] = []
        relationships: dict[str, Any] = meta.get("relationships", {})
        for rel_type, rel_meta in sorted(relationships.items()):
            direction = rel_meta.get("direction", "out").upper()
            if direction == "IN" and not include_incoming:
                continue

            targets = [
                t for t in rel_meta.get("labels", [])
                if t in nodes and t not in exclude_labels
            ]

            for target_label in sorted(targets):
                base_name = pluralize(to_camel_case(target_label))
                field_name = (
                    f"{to_camel_case(rel_type)}{target_label}s"
                    if base_name in seen_field_names
                    else base_name
                )
                seen_field_names.add(field_name)
                rel_list.append(
                    RelationField(
                        source_label=label,
                        field_name=field_name,
                        target_label=target_label,
                        rel_type=rel_type,
                        direction=direction,
                    )
                )

        models.append(
            NodeModel(
                label=label,
                query_field=pluralize(to_camel_case(label)),
                properties=prop_list,
                relations=rel_list,
            )
        )

    return models


def convert_apoc_to_sdl(
    schema: dict[str, Any],
    include_directives: bool = False,
    include_incoming: bool = True,
    exclude_labels: set[str] | None = None,
    include_auth_fields: bool = False,
) -> str:
    models = extract_graph_model(
        schema=schema,
        include_incoming=include_incoming,
        exclude_labels=exclude_labels,
        include_auth_fields=include_auth_fields,
    )
    used_custom_scalars: set[str] = set()
    lines: list[str] = []
    type_blocks: list[str] = []

    for model in models:
        field_lines: list[str] = []
        for prop_name, gql_type in model.properties:
            base_scalar = gql_type.strip("[]!")
            if base_scalar in {"Date", "DateTime", "Time", "Point"}:
                used_custom_scalars.add(base_scalar)
            field_lines.append(f"    {prop_name}: {gql_type}")

        for rel in model.relations:
            directive = (
                f' @relation(name: "{rel.rel_type}", direction: {rel.direction})'
                if include_directives
                else ""
            )
            field_lines.append(f"    {rel.field_name}: [{rel.target_label}!]{directive}")

        if not field_lines:
            field_lines.append("    _empty: String")

        type_blocks.append(f"type {model.label} {{\n" + "\n".join(field_lines) + "\n}")

    for scalar in sorted(used_custom_scalars):
        lines.append(f"scalar {scalar}")
    if used_custom_scalars:
        lines.append("")

    lines.append("\n\n".join(type_blocks))

    if not include_directives and models:
        query_fields = [
            f"    {model.query_field}: [{model.label}!]!"
            for model in models
        ]
        lines.append("\ntype Query {\n" + "\n".join(query_fields) + "\n}")

    return "\n".join(lines) + "\n"


AUTH_WHERE_PLACEHOLDERS = """        WHERE NOT __authEnabled__
           OR (
                (n.allowedRoles IS NULL OR any(r IN n.allowedRoles WHERE r IN __authRoles__))
                AND (__allowAllStatuses__ OR n.status IS NULL OR NOT toLower(n.status) IN __deniedStatuses__)
                AND (NOT __requireOwnerMatch__ OR n.ownerId IS NULL OR n.ownerId = __authUser__)
           )"""


def generate_runtime_sdl(
    schema: dict[str, Any],
    include_incoming: bool = True,
    exclude_labels: set[str] | None = None,
) -> str:
    """Generate GraphQL SDL with @cypher auth push-down on both root Query and nested relations."""
    models = extract_graph_model(
        schema=schema,
        include_incoming=include_incoming,
        exclude_labels=exclude_labels,
        include_auth_fields=True,
    )
    used_custom_scalars: set[str] = set()
    lines: list[str] = []
    type_blocks: list[str] = []

    for model in models:
        field_lines: list[str] = []
        for prop_name, gql_type in model.properties:
            base_scalar = gql_type.strip("[]!")
            if base_scalar in {"Date", "DateTime", "Time", "Point"}:
                used_custom_scalars.add(base_scalar)
            field_lines.append(f"    {prop_name}: {gql_type}")

        for rel in model.relations:
            cypher = (
                f'    {rel.field_name}: [{rel.target_label}!] @cypher(statement: """\n'
                f"        MATCH (this){rel.cypher_pattern}(n:{rel.target_label})\n"
                f"{AUTH_WHERE_PLACEHOLDERS}\n"
                f"        RETURN DISTINCT n\n"
                f'    """)'
            )
            field_lines.append(cypher)

        if not field_lines:
            field_lines.append("    _empty: String")

        type_blocks.append(f"type {model.label} {{\n" + "\n".join(field_lines) + "\n}")

    for scalar in sorted(used_custom_scalars):
        lines.append(f"scalar {scalar}")
    if used_custom_scalars:
        lines.append("")

    lines.append("\n\n".join(type_blocks))

    if models:
        query_fields = [
            f'    {model.query_field}: [{model.label}!]! @cypher(statement: """\n'
            f"        MATCH (n:{model.label})\n"
            f"{AUTH_WHERE_PLACEHOLDERS}\n"
            f"        RETURN n\n"
            f'    """)'
            for model in models
        ]
        lines.append("\ntype Query {\n" + "\n".join(query_fields) + "\n}")

    return "\n".join(lines) + "\n"


def generate_fields_with_resolvers(
    schema: dict[str, Any],
    include_incoming: bool = True,
    exclude_labels: set[str] | None = None,
) -> list[str]:
    """Return Type.field entries for graphql-codegen-maven-plugin <fieldsWithResolvers>."""
    models = extract_graph_model(
        schema=schema,
        include_incoming=include_incoming,
        exclude_labels=exclude_labels,
    )
    return [
        f"{model.label}.{rel.field_name}"
        for model in models
        for rel in model.relations
    ]


def generate_smallrye_resource(
    schema: dict[str, Any],
    package: str = "eu.frosteby.graphql",
    dto_package: str = "eu.frosteby.graphql.dto",
    class_name: str = "GraphQLResource",
    include_incoming: bool = True,
    exclude_labels: set[str] | None = None,
) -> str:
    """Generate a Quarkus SmallRye @GraphQLApi class with batched @Source List<T> resolvers."""
    models = extract_graph_model(
        schema=schema,
        include_incoming=include_incoming,
        exclude_labels=exclude_labels,
    )

    lines: list[str] = [
        "// AUTO-GENERATED from Neo4j APOC schema by python/apoc_to_graphqls.py",
        "// Regenerate with: python3 python/apoc_to_graphqls.py java-DTO/schema.json --java-dto-dir java-DTO",
        f"package {package};",
        "",
    ]

    for model in models:
        lines.append(f"import {dto_package}.{model.label};")

    lines.extend(
        [
            "import jakarta.inject.Inject;",
            "import org.eclipse.microprofile.graphql.GraphQLApi;",
            "import org.eclipse.microprofile.graphql.Name;",
            "import org.eclipse.microprofile.graphql.Query;",
            "import org.eclipse.microprofile.graphql.Source;",
            "",
            "import java.util.List;",
            "import java.util.Map;",
            "",
            "@GraphQLApi",
            f"public class {class_name} {{",
            "",
            "    @Inject",
            "    GraphQLAuthService authService;",
            "",
            "    @Inject",
            "    Neo4jGraphRepository repository;",
        ]
    )

    for model in models:
        lines.extend(
            [
                "",
                f'    @Query("{model.query_field}")',
                f"    public List<{model.label}> {model.query_field}() {{",
                f'        OpaClient.OpaDecision decision = authService.authorize("query", "{model.query_field}", "{model.label}", Map.of());',
                f'        return repository.findNodes("{model.label}", decision, {model.label}.class);',
                "    }",
            ]
        )

    for model in models:
        if not model.relations:
            continue
        lines.append("")
        lines.append(f"    // {model.label} relationships (batched to avoid N+1)")
        method_prefix = to_camel_case(model.label)
        for rel in model.relations:
            method_name = f"{method_prefix}{rel.field_name[0].upper()}{rel.field_name[1:]}"
            lines.extend(
                [
                    f'    @Name("{rel.field_name}")',
                    f"    public List<List<{rel.target_label}>> {method_name}(@Source List<{model.label}> sources) {{",
                    f'        OpaClient.OpaDecision decision = authService.authorize("query", "{rel.field_name}", "{rel.target_label}", Map.of());',
                    "        return repository.findRelatedBatch(",
                    f'                "{model.label}",',
                    f"                sources.stream().map({model.label}::getId).toList(),",
                    f'                "{rel.cypher_pattern}",',
                    f'                "{rel.target_label}",',
                    "                decision,",
                    f"                {rel.target_label}.class",
                    "        );",
                    "    }",
                    "",
                ]
            )

    if lines[-1] == "":
        lines.pop()
    lines.append("}")
    return "\n".join(lines) + "\n"


def update_pom_fields_with_resolvers(pom_content: str, fields: list[str]) -> str:
    """Replace the <fieldsWithResolvers>...</fieldsWithResolvers> block in pom.xml."""
    indent = "                            "
    param_lines = "\n".join(f"{indent}    <param>{f}</param>" for f in fields)
    replacement = f"{indent}<fieldsWithResolvers>\n{param_lines}\n{indent}</fieldsWithResolvers>"
    pattern = re.compile(r"[ \t]*<fieldsWithResolvers>.*?</fieldsWithResolvers>", re.DOTALL)
    if not pattern.search(pom_content):
        raise ValueError("Could not find <fieldsWithResolvers>...</fieldsWithResolvers> in pom.xml")
    return pattern.sub(replacement, pom_content, count=1)


def unwrap_apoc_schema(raw_data: Any) -> dict[str, Any]:
    """Unwrap Neo4j Browser / JS driver or cypher-shell JSON wrappers around apoc.meta.schema()."""
    if isinstance(raw_data, list) and raw_data:
        raw_data = raw_data[0]

    if isinstance(raw_data, dict):
        if "_fields" in raw_data and isinstance(raw_data["_fields"], list) and raw_data["_fields"]:
            lookup = raw_data.get("_fieldLookup")
            idx = lookup.get("value", 0) if isinstance(lookup, dict) else 0
            if isinstance(idx, int) and 0 <= idx < len(raw_data["_fields"]):
                raw_data = raw_data["_fields"][idx]
        elif "value" in raw_data and isinstance(raw_data["value"], dict):
            raw_data = raw_data["value"]

    if not isinstance(raw_data, dict):
        raise ValueError(
            f"Expected APOC schema JSON object, got {type(raw_data).__name__}"
        )
    return raw_data


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Convert Neo4j apoc.meta.schema() JSON into GraphQL SDL (.graphqls) and SmallRye GraphQL resolvers."
    )
    parser.add_argument("input", type=Path, help="Path to apoc_schema.json")
    parser.add_argument(
        "-o", "--output", type=Path, default=Path("schema.graphqls"), help="Output .graphqls path"
    )
    parser.add_argument(
        "--with-directives",
        action="store_true",
        help="Emit @relation directives for neo4j-graphql-java (omits root Query type)",
    )
    parser.add_argument(
        "--out-only",
        action="store_true",
        help="Only emit outgoing relationships (avoids cyclic fields)",
    )
    parser.add_argument(
        "--exclude",
        nargs="*",
        default=[],
        help="Node labels to exclude from the schema",
    )
    parser.add_argument(
        "--java-dto-dir",
        type=Path,
        default=None,
        help="Generate SmallRye schema.graphqls, batched GraphQLResource.java, and pom.xml fieldsWithResolvers into this directory",
    )
    parser.add_argument(
        "--java-runtime-dir",
        type=Path,
        default=None,
        help="Generate neo4j-graphql-java schema.graphqls with nested @cypher auth push-down into this directory",
    )
    parser.add_argument(
        "--package",
        default="eu.frosteby.graphql",
        help="Java package for generated GraphQLResource (default: eu.frosteby.graphql)",
    )

    args = parser.parse_args()
    raw_data = json.loads(args.input.read_text(encoding="utf-8"))
    schema = unwrap_apoc_schema(raw_data)
    exclude_labels = set(args.exclude)
    include_incoming = not args.out_only

    if args.java_dto_dir is not None:
        base = args.java_dto_dir
        sdl_path = base / "src/main/resources/graphql/schema.graphqls"
        pkg_path = Path(*args.package.split("."))
        resource_path = base / "src/main/java" / pkg_path / "GraphQLResource.java"
        pom_path = base / "pom.xml"

        sdl = convert_apoc_to_sdl(
            schema=schema,
            include_directives=False,
            include_incoming=include_incoming,
            exclude_labels=exclude_labels,
            include_auth_fields=True,
        )
        sdl_path.parent.mkdir(parents=True, exist_ok=True)
        sdl_path.write_text(sdl, encoding="utf-8")
        print(f"Wrote {sdl_path} ({len(sdl.splitlines())} lines)")

        resource_java = generate_smallrye_resource(
            schema=schema,
            package=args.package,
            dto_package=f"{args.package}.dto",
            include_incoming=include_incoming,
            exclude_labels=exclude_labels,
        )
        resource_path.parent.mkdir(parents=True, exist_ok=True)
        resource_path.write_text(resource_java, encoding="utf-8")
        print(f"Wrote {resource_path} ({len(resource_java.splitlines())} lines)")

        if pom_path.exists():
            fields = generate_fields_with_resolvers(
                schema=schema,
                include_incoming=include_incoming,
                exclude_labels=exclude_labels,
            )
            updated_pom = update_pom_fields_with_resolvers(
                pom_path.read_text(encoding="utf-8"),
                fields,
            )
            pom_path.write_text(updated_pom, encoding="utf-8")
            print(f"Updated {pom_path} ({len(fields)} fieldsWithResolvers)")
        return

    if args.java_runtime_dir is not None:
        sdl_path = args.java_runtime_dir / "src/main/resources/graphql/schema.graphqls"
        sdl = generate_runtime_sdl(
            schema=schema,
            include_incoming=include_incoming,
            exclude_labels=exclude_labels,
        )
        sdl_path.parent.mkdir(parents=True, exist_ok=True)
        sdl_path.write_text(sdl, encoding="utf-8")
        print(f"Wrote {sdl_path} ({len(sdl.splitlines())} lines)")
        return

    sdl = convert_apoc_to_sdl(
        schema=schema,
        include_directives=args.with_directives,
        include_incoming=include_incoming,
        exclude_labels=exclude_labels,
    )

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(sdl, encoding="utf-8")
    print(f"Wrote {args.output} ({len(sdl.splitlines())} lines)")


if __name__ == "__main__":
    main()
