// AUTO-GENERATED from Neo4j APOC schema by python/apoc_to_graphqls.py
// Regenerate with: python3 python/apoc_to_graphqls.py java-DTO/schema.json --java-dto-dir java-DTO
package eu.frosteby.graphql;

import eu.frosteby.graphql.dto.Character;
import eu.frosteby.graphql.dto.HigherPower;
import eu.frosteby.graphql.dto.Location;
import eu.frosteby.graphql.dto.Organization;
import eu.frosteby.graphql.dto.PlotThread;
import eu.frosteby.graphql.dto.Scene;
import jakarta.inject.Inject;
import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.Name;
import org.eclipse.microprofile.graphql.Query;
import org.eclipse.microprofile.graphql.Source;

import java.util.List;
import java.util.Map;

@GraphQLApi
public class GraphQLResource {

    @Inject
    GraphQLAuthService authService;

    @Inject
    Neo4jGraphRepository repository;

    @Query("characters")
    public List<Character> characters() {
        OpaClient.OpaDecision decision = authService.authorize("query", "characters", "Character", Map.of());
        return repository.findNodes("Character", decision, Character.class);
    }

    @Query("higherpowers")
    public List<HigherPower> higherpowers() {
        OpaClient.OpaDecision decision = authService.authorize("query", "higherpowers", "HigherPower", Map.of());
        return repository.findNodes("HigherPower", decision, HigherPower.class);
    }

    @Query("locations")
    public List<Location> locations() {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findNodes("Location", decision, Location.class);
    }

    @Query("organizations")
    public List<Organization> organizations() {
        OpaClient.OpaDecision decision = authService.authorize("query", "organizations", "Organization", Map.of());
        return repository.findNodes("Organization", decision, Organization.class);
    }

    @Query("plotthreads")
    public List<PlotThread> plotthreads() {
        OpaClient.OpaDecision decision = authService.authorize("query", "plotthreads", "PlotThread", Map.of());
        return repository.findNodes("PlotThread", decision, PlotThread.class);
    }

    @Query("scenes")
    public List<Scene> scenes() {
        OpaClient.OpaDecision decision = authService.authorize("query", "scenes", "Scene", Map.of());
        return repository.findNodes("Scene", decision, Scene.class);
    }

    // Character relationships (batched to avoid N+1)
    @Name("scenes")
    public List<List<Scene>> characterScenes(@Source List<Character> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "scenes", "Scene", Map.of());
        return repository.findRelatedBatch(
                "Character",
                sources.stream().map(Character::getId).toList(),
                "<-[:FEATURES]-",
                "Scene",
                decision,
                Scene.class
        );
    }

    @Name("povCharacterScenes")
    public List<List<Scene>> characterPovCharacterScenes(@Source List<Character> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "povCharacterScenes", "Scene", Map.of());
        return repository.findRelatedBatch(
                "Character",
                sources.stream().map(Character::getId).toList(),
                "<-[:POV_CHARACTER]-",
                "Scene",
                decision,
                Scene.class
        );
    }

    @Name("characters")
    public List<List<Character>> characterCharacters(@Source List<Character> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "characters", "Character", Map.of());
        return repository.findRelatedBatch(
                "Character",
                sources.stream().map(Character::getId).toList(),
                "-[:RELATION]->",
                "Character",
                decision,
                Character.class
        );
    }


    // HigherPower relationships (batched to avoid N+1)
    @Name("locations")
    public List<List<Location>> higherpowerLocations(@Source List<HigherPower> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findRelatedBatch(
                "HigherPower",
                sources.stream().map(HigherPower::getId).toList(),
                "-[:EXPANDS_INTO]->",
                "Location",
                decision,
                Location.class
        );
    }

    @Name("formerlyRuledLocations")
    public List<List<Location>> higherpowerFormerlyRuledLocations(@Source List<HigherPower> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "formerlyRuledLocations", "Location", Map.of());
        return repository.findRelatedBatch(
                "HigherPower",
                sources.stream().map(HigherPower::getId).toList(),
                "-[:FORMERLY_RULED]->",
                "Location",
                decision,
                Location.class
        );
    }

    @Name("organizations")
    public List<List<Organization>> higherpowerOrganizations(@Source List<HigherPower> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "organizations", "Organization", Map.of());
        return repository.findRelatedBatch(
                "HigherPower",
                sources.stream().map(HigherPower::getId).toList(),
                "<-[:INFLUENCED_BY]-",
                "Organization",
                decision,
                Organization.class
        );
    }

    @Name("plotthreads")
    public List<List<PlotThread>> higherpowerPlotthreads(@Source List<HigherPower> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "plotthreads", "PlotThread", Map.of());
        return repository.findRelatedBatch(
                "HigherPower",
                sources.stream().map(HigherPower::getId).toList(),
                "<-[:INVOLVES]-",
                "PlotThread",
                decision,
                PlotThread.class
        );
    }

    @Name("loyalToOrganizations")
    public List<List<Organization>> higherpowerLoyalToOrganizations(@Source List<HigherPower> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "loyalToOrganizations", "Organization", Map.of());
        return repository.findRelatedBatch(
                "HigherPower",
                sources.stream().map(HigherPower::getId).toList(),
                "<-[:LOYAL_TO]-",
                "Organization",
                decision,
                Organization.class
        );
    }

    @Name("higherpowers")
    public List<List<HigherPower>> higherpowerHigherpowers(@Source List<HigherPower> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "higherpowers", "HigherPower", Map.of());
        return repository.findRelatedBatch(
                "HigherPower",
                sources.stream().map(HigherPower::getId).toList(),
                "-[:RIVAL_OF]->",
                "HigherPower",
                decision,
                HigherPower.class
        );
    }


    // Location relationships (batched to avoid N+1)
    @Name("higherpowers")
    public List<List<HigherPower>> locationHigherpowers(@Source List<Location> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "higherpowers", "HigherPower", Map.of());
        return repository.findRelatedBatch(
                "Location",
                sources.stream().map(Location::getId).toList(),
                "<-[:EXPANDS_INTO]-",
                "HigherPower",
                decision,
                HigherPower.class
        );
    }

    @Name("formerlyRuledHigherPowers")
    public List<List<HigherPower>> locationFormerlyRuledHigherPowers(@Source List<Location> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "formerlyRuledHigherPowers", "HigherPower", Map.of());
        return repository.findRelatedBatch(
                "Location",
                sources.stream().map(Location::getId).toList(),
                "<-[:FORMERLY_RULED]-",
                "HigherPower",
                decision,
                HigherPower.class
        );
    }

    @Name("organizations")
    public List<List<Organization>> locationOrganizations(@Source List<Location> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "organizations", "Organization", Map.of());
        return repository.findRelatedBatch(
                "Location",
                sources.stream().map(Location::getId).toList(),
                "<-[:GUARDS]-",
                "Organization",
                decision,
                Organization.class
        );
    }

    @Name("plotthreads")
    public List<List<PlotThread>> locationPlotthreads(@Source List<Location> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "plotthreads", "PlotThread", Map.of());
        return repository.findRelatedBatch(
                "Location",
                sources.stream().map(Location::getId).toList(),
                "<-[:INVOLVES]-",
                "PlotThread",
                decision,
                PlotThread.class
        );
    }

    @Name("scenes")
    public List<List<Scene>> locationScenes(@Source List<Location> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "scenes", "Scene", Map.of());
        return repository.findRelatedBatch(
                "Location",
                sources.stream().map(Location::getId).toList(),
                "<-[:OCCURRED_AT]-",
                "Scene",
                decision,
                Scene.class
        );
    }

    @Name("operatesInOrganizations")
    public List<List<Organization>> locationOperatesInOrganizations(@Source List<Location> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "operatesInOrganizations", "Organization", Map.of());
        return repository.findRelatedBatch(
                "Location",
                sources.stream().map(Location::getId).toList(),
                "<-[:OPERATES_IN]-",
                "Organization",
                decision,
                Organization.class
        );
    }

    @Name("locations")
    public List<List<Location>> locationLocations(@Source List<Location> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findRelatedBatch(
                "Location",
                sources.stream().map(Location::getId).toList(),
                "-[:PART_OF]->",
                "Location",
                decision,
                Location.class
        );
    }


    // Organization relationships (batched to avoid N+1)
    @Name("locations")
    public List<List<Location>> organizationLocations(@Source List<Organization> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findRelatedBatch(
                "Organization",
                sources.stream().map(Organization::getId).toList(),
                "-[:GUARDS]->",
                "Location",
                decision,
                Location.class
        );
    }

    @Name("higherpowers")
    public List<List<HigherPower>> organizationHigherpowers(@Source List<Organization> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "higherpowers", "HigherPower", Map.of());
        return repository.findRelatedBatch(
                "Organization",
                sources.stream().map(Organization::getId).toList(),
                "-[:INFLUENCED_BY]->",
                "HigherPower",
                decision,
                HigherPower.class
        );
    }

    @Name("plotthreads")
    public List<List<PlotThread>> organizationPlotthreads(@Source List<Organization> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "plotthreads", "PlotThread", Map.of());
        return repository.findRelatedBatch(
                "Organization",
                sources.stream().map(Organization::getId).toList(),
                "<-[:INVOLVES]-",
                "PlotThread",
                decision,
                PlotThread.class
        );
    }

    @Name("loyalToHigherPowers")
    public List<List<HigherPower>> organizationLoyalToHigherPowers(@Source List<Organization> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "loyalToHigherPowers", "HigherPower", Map.of());
        return repository.findRelatedBatch(
                "Organization",
                sources.stream().map(Organization::getId).toList(),
                "-[:LOYAL_TO]->",
                "HigherPower",
                decision,
                HigherPower.class
        );
    }

    @Name("operatesInLocations")
    public List<List<Location>> organizationOperatesInLocations(@Source List<Organization> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "operatesInLocations", "Location", Map.of());
        return repository.findRelatedBatch(
                "Organization",
                sources.stream().map(Organization::getId).toList(),
                "-[:OPERATES_IN]->",
                "Location",
                decision,
                Location.class
        );
    }

    @Name("rivalOfHigherPowers")
    public List<List<HigherPower>> organizationRivalOfHigherPowers(@Source List<Organization> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "rivalOfHigherPowers", "HigherPower", Map.of());
        return repository.findRelatedBatch(
                "Organization",
                sources.stream().map(Organization::getId).toList(),
                "-[:RIVAL_OF]->",
                "HigherPower",
                decision,
                HigherPower.class
        );
    }

    @Name("organizations")
    public List<List<Organization>> organizationOrganizations(@Source List<Organization> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "organizations", "Organization", Map.of());
        return repository.findRelatedBatch(
                "Organization",
                sources.stream().map(Organization::getId).toList(),
                "-[:RIVAL_OF]->",
                "Organization",
                decision,
                Organization.class
        );
    }


    // PlotThread relationships (batched to avoid N+1)
    @Name("higherpowers")
    public List<List<HigherPower>> plotthreadHigherpowers(@Source List<PlotThread> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "higherpowers", "HigherPower", Map.of());
        return repository.findRelatedBatch(
                "PlotThread",
                sources.stream().map(PlotThread::getId).toList(),
                "-[:INVOLVES]->",
                "HigherPower",
                decision,
                HigherPower.class
        );
    }

    @Name("locations")
    public List<List<Location>> plotthreadLocations(@Source List<PlotThread> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findRelatedBatch(
                "PlotThread",
                sources.stream().map(PlotThread::getId).toList(),
                "-[:INVOLVES]->",
                "Location",
                decision,
                Location.class
        );
    }

    @Name("organizations")
    public List<List<Organization>> plotthreadOrganizations(@Source List<PlotThread> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "organizations", "Organization", Map.of());
        return repository.findRelatedBatch(
                "PlotThread",
                sources.stream().map(PlotThread::getId).toList(),
                "-[:INVOLVES]->",
                "Organization",
                decision,
                Organization.class
        );
    }

    @Name("scenes")
    public List<List<Scene>> plotthreadScenes(@Source List<PlotThread> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "scenes", "Scene", Map.of());
        return repository.findRelatedBatch(
                "PlotThread",
                sources.stream().map(PlotThread::getId).toList(),
                "<-[:TIED_TO_THREAD]-",
                "Scene",
                decision,
                Scene.class
        );
    }


    // Scene relationships (batched to avoid N+1)
    @Name("characters")
    public List<List<Character>> sceneCharacters(@Source List<Scene> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "characters", "Character", Map.of());
        return repository.findRelatedBatch(
                "Scene",
                sources.stream().map(Scene::getId).toList(),
                "-[:FEATURES]->",
                "Character",
                decision,
                Character.class
        );
    }

    @Name("locations")
    public List<List<Location>> sceneLocations(@Source List<Scene> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findRelatedBatch(
                "Scene",
                sources.stream().map(Scene::getId).toList(),
                "-[:OCCURRED_AT]->",
                "Location",
                decision,
                Location.class
        );
    }

    @Name("povCharacterCharacters")
    public List<List<Character>> scenePovCharacterCharacters(@Source List<Scene> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "povCharacterCharacters", "Character", Map.of());
        return repository.findRelatedBatch(
                "Scene",
                sources.stream().map(Scene::getId).toList(),
                "-[:POV_CHARACTER]->",
                "Character",
                decision,
                Character.class
        );
    }

    @Name("plotthreads")
    public List<List<PlotThread>> scenePlotthreads(@Source List<Scene> sources) {
        OpaClient.OpaDecision decision = authService.authorize("query", "plotthreads", "PlotThread", Map.of());
        return repository.findRelatedBatch(
                "Scene",
                sources.stream().map(Scene::getId).toList(),
                "-[:TIED_TO_THREAD]->",
                "PlotThread",
                decision,
                PlotThread.class
        );
    }
}
