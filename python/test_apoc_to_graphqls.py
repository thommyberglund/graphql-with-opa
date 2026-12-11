import json
import unittest
from pathlib import Path

from apoc_to_graphqls import (
    convert_apoc_to_sdl,
    map_property_type,
    pluralize,
    to_camel_case,
    unwrap_apoc_schema,
)


class ApocToGraphqlsTest(unittest.TestCase):
    def test_unwrap_neo4j_browser_fields_format(self) -> None:
        raw = [
            {
                "keys": ["value"],
                "length": 1,
                "_fields": [{"Character": {"type": "node"}}],
                "_fieldLookup": {"value": 0},
            }
        ]
        self.assertEqual(unwrap_apoc_schema(raw), {"Character": {"type": "node"}})

    def test_unwrap_cypher_shell_value_format(self) -> None:
        raw = [{"value": {"Character": {"type": "node"}}}]
        self.assertEqual(unwrap_apoc_schema(raw), {"Character": {"type": "node"}})

    def test_unwrap_plain_dict(self) -> None:
        raw = {"Character": {"type": "node"}}
        self.assertEqual(unwrap_apoc_schema(raw), raw)

    def test_unwrap_invalid_raises(self) -> None:
        with self.assertRaises(ValueError):
            unwrap_apoc_schema(["not-a-dict"])

    def test_naming_helpers(self) -> None:
        self.assertEqual(to_camel_case("ACTED_IN"), "actedIn")
        self.assertEqual(pluralize("Character"), "Characters")
        self.assertEqual(pluralize("Story"), "Stories")
        self.assertEqual(pluralize("Boss"), "Bosses")

    def test_map_property_type(self) -> None:
        self.assertEqual(map_property_type({"type": "STRING", "unique": True}), "String!")
        self.assertEqual(map_property_type({"type": "INTEGER"}), "Int")
        self.assertEqual(
            map_property_type({"type": "LIST", "elements": "STRING", "existence": True}),
            "[String!]!",
        )

    def test_convert_sample_schema_json(self) -> None:
        schema_path = Path(__file__).parent / "schema.json"
        raw = json.loads(schema_path.read_text(encoding="utf-8"))
        sdl = convert_apoc_to_sdl(unwrap_apoc_schema(raw))

        self.assertIn("type Character {", sdl)
        self.assertIn("type HigherPower {", sdl)
        self.assertIn("type Query {", sdl)
        self.assertIn("characters: [Character!]!", sdl)


if __name__ == "__main__":
    unittest.main()
