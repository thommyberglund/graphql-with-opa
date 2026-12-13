import json
import unittest
from pathlib import Path

from apoc_to_graphqls import (
    convert_apoc_to_sdl,
    generate_fields_with_resolvers,
    generate_runtime_sdl,
    generate_smallrye_resource,
    map_property_type,
    pluralize,
    to_camel_case,
    unwrap_apoc_schema,
    update_pom_fields_with_resolvers,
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

    def _sample_schema_path(self) -> Path:
        repo_root = Path(__file__).resolve().parent.parent
        for candidate in (
            repo_root / "java-DTO" / "schema.json",
            Path(__file__).resolve().parent / "schema.json",
        ):
            if candidate.exists():
                return candidate
        self.fail("Could not locate sample schema.json")

    def test_convert_sample_schema_json(self) -> None:
        raw = json.loads(self._sample_schema_path().read_text(encoding="utf-8"))
        sdl = convert_apoc_to_sdl(unwrap_apoc_schema(raw))

        self.assertIn("type Character {", sdl)
        self.assertIn("type HigherPower {", sdl)
        self.assertIn("type Query {", sdl)
        self.assertIn("characters: [Character!]!", sdl)

    def test_generate_smallrye_resource_and_fields_with_resolvers(self) -> None:
        schema = unwrap_apoc_schema(json.loads(self._sample_schema_path().read_text(encoding="utf-8")))

        java_src = generate_smallrye_resource(schema)
        self.assertIn("@GraphQLApi", java_src)
        self.assertIn('@Query("characters")', java_src)
        self.assertIn('repository.findNodes("Character", decision, Character.class);', java_src)
        self.assertIn('@Name("scenes")', java_src)
        self.assertIn("public List<List<Scene>> characterScenes(@Source List<Character> sources)", java_src)
        self.assertIn('"<-[:FEATURES]-"', java_src)
        self.assertIn("public List<List<Location>> sceneLocations(@Source List<Scene> sources)", java_src)

        fields = generate_fields_with_resolvers(schema)
        self.assertEqual(len(fields), 31)
        self.assertIn("Character.scenes", fields)
        self.assertIn("HigherPower.formerlyRuledLocations", fields)
        self.assertIn("Scene.povCharacterCharacters", fields)

    def test_generate_runtime_sdl_includes_nested_cypher_auth(self) -> None:
        schema = unwrap_apoc_schema(json.loads(self._sample_schema_path().read_text(encoding="utf-8")))
        sdl = generate_runtime_sdl(schema)

        self.assertIn('scenes: [Scene!] @cypher(statement: """', sdl)
        self.assertIn("MATCH (this)<-[:FEATURES]-(n:Scene)", sdl)
        self.assertIn("MATCH (n:Character)", sdl)
        self.assertIn("WHERE NOT __authEnabled__", sdl)
        self.assertIn("allowedRoles: [String!]", sdl)

    def test_update_pom_fields_with_resolvers(self) -> None:
        pom = "<config>\n                            <fieldsWithResolvers>\n                                <param>Old.field</param>\n                            </fieldsWithResolvers>\n</config>"
        updated = update_pom_fields_with_resolvers(pom, ["Character.scenes", "Scene.characters"])
        self.assertIn("<param>Character.scenes</param>", updated)
        self.assertIn("<param>Scene.characters</param>", updated)
        self.assertNotIn("Old.field", updated)


if __name__ == "__main__":
    unittest.main()
