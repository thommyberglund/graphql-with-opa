package eu.frosteby.graphql;

import eu.frosteby.graphql.dto.Character;
import eu.frosteby.graphql.dto.Scene;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Neo4jGraphRepositoryTest {

    private final Neo4jGraphRepository repository = new Neo4jGraphRepository();

    @Test
    void mapPropsMapsCharacterAndIgnoresUnknownProperties() {
        Map<String, Object> props = Map.of(
                "id", "char-1",
                "name", "Matt",
                "occupation", "Investigator",
                "pov_eligible", true,
                "role", "protagonist",
                "status", "active",
                "allowedRoles", List.of("admin", "editor"),
                "ownerId", "alice"
        );

        Character character = repository.mapProps(props, Character.class);

        assertEquals("char-1", character.getId());
        assertEquals("Matt", character.getName());
        assertEquals("Investigator", character.getOccupation());
        assertTrue(character.getPov_eligible());
        assertEquals("protagonist", character.getRole());
        assertEquals("active", character.getStatus());
        assertEquals(List.of("admin", "editor"), character.getAllowedRoles());
    }

    @Test
    void mapPropsConvertsNeo4jLongsToDtoIntegersAndUnderscoreFields() {
        Map<String, Object> props = Map.of(
                "id", "scene-1",
                "chapter", 3L,
                "scene_number", 12L,
                "scene_id", "ch3-s12",
                "title", "Opening",
                "location", "Harbor",
                "status", "active"
        );

        Scene scene = repository.mapProps(props, Scene.class);

        assertEquals("scene-1", scene.getId());
        assertEquals(3, scene.getChapter());
        assertEquals(12, scene.getScene_number());
        assertEquals("ch3-s12", scene.getScene_id());
        assertEquals("Opening", scene.getTitle());
        assertEquals("Harbor", scene.getLocation());
        assertEquals("active", scene.getStatus());
    }
}
