#!/usr/bin/env python3
import argparse
import json
import re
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


def convert_apoc_to_sdl(
    schema: dict[str, Any],
    include_directives: bool = False,
    include_incoming: bool = True,
    exclude_labels: set[str] | None = None,
) -> str:
    exclude_labels = exclude_labels or set()
    used_custom_scalars: set[str] = set()
    lines: list[str] = []

    # Filter only node entries (APOC also includes top-level 'relationship' entries)
    nodes = {
        label: meta
        for label, meta in schema.items()
        if isinstance(meta, dict)
        and meta.get("type") == "node"
        and label not in exclude_labels
        and not label.startswith("_")
    }

    type_blocks: list[str] = []

    for label, meta in sorted(nodes.items()):
        field_lines: list[str] = []
        seen_field_names: set[str] = set()

        # 1. Node properties
        properties: dict[str, Any] = meta.get("properties", {})
        for prop_name, prop_meta in sorted(properties.items()):
            gql_type = map_property_type(prop_meta)
            base_scalar = gql_type.strip("[]!")
            if base_scalar in {"Date", "DateTime", "Time", "Point"}:
                used_custom_scalars.add(base_scalar)

            field_lines.append(f"    {prop_name}: {gql_type}")
            seen_field_names.add(prop_name)

        # 2. Relationships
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
                # Disambiguate if multiple relationship types point to the same target label
                field_name = (
                    f"{to_camel_case(rel_type)}{target_label}s"
                    if base_name in seen_field_names
                    else base_name
                )
                seen_field_names.add(field_name)

                directive = (
                    f' @relation(name: "{rel_type}", direction: {direction})'
                    if include_directives
                    else ""
                )
                field_lines.append(f"    {field_name}: [{target_label}!]{directive}")

        if not field_lines:
            field_lines.append("    _empty: String")

        block = f"type {label} {{\n" + "\n".join(field_lines) + "\n}"
        type_blocks.append(block)

    # Prepend scalar declarations if temporal/spatial properties were found
    for scalar in sorted(used_custom_scalars):
        lines.append(f"scalar {scalar}")
    if used_custom_scalars:
        lines.append("")

    lines.append("\n\n".join(type_blocks))

    # Add root Query block when generating plain SDL for DGS / SmallRye
    if not include_directives and nodes:
        query_fields = [
            f"    {pluralize(to_camel_case(label))}: [{label}!]!"
            for label in sorted(nodes.keys())
        ]
        lines.append("\ntype Query {\n" + "\n".join(query_fields) + "\n}")

    return "\n".join(lines) + "\n"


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
        description="Convert Neo4j apoc.meta.schema() JSON into GraphQL SDL (.graphqls)."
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

    args = parser.parse_args()
    raw_data = json.loads(args.input.read_text(encoding="utf-8"))
    schema = unwrap_apoc_schema(raw_data)

    sdl = convert_apoc_to_sdl(
        schema=schema,
        include_directives=args.with_directives,
        include_incoming=not args.out_only,
        exclude_labels=set(args.exclude),
    )

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(sdl, encoding="utf-8")
    print(f"Wrote {args.output} ({len(sdl.splitlines())} lines)")


if __name__ == "__main__":
    main()