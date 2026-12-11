package eu.frosteby.graphql;

import eu.frosteby.graphql.dto.Character;
import eu.frosteby.graphql.dto.HigherPower;
import eu.frosteby.graphql.dto.Location;
import eu.frosteby.graphql.dto.Organization;
import eu.frosteby.graphql.dto.PlotThread;
import eu.frosteby.graphql.dto.Scene;
import jakarta.inject.Inject;
import org.eclipse.microprofile.graphql.GraphQLApi;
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
        return repository.findCharacters(decision);
    }

    @Query("higherpowers")
    public List<HigherPower> higherpowers() {
        OpaClient.OpaDecision decision = authService.authorize("query", "higherpowers", "HigherPower", Map.of());
        return repository.findHigherPowers(decision);
    }

    @Query("locations")
    public List<Location> locations() {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findLocations(decision);
    }

    @Query("organizations")
    public List<Organization> organizations() {
        OpaClient.OpaDecision decision = authService.authorize("query", "organizations", "Organization", Map.of());
        return repository.findOrganizations(decision);
    }

    @Query("plotthreads")
    public List<PlotThread> plotthreads() {
        OpaClient.OpaDecision decision = authService.authorize("query", "plotthreads", "PlotThread", Map.of());
        return repository.findPlotThreads(decision);
    }

    @Query("scenes")
    public List<Scene> scenes() {
        OpaClient.OpaDecision decision = authService.authorize("query", "scenes", "Scene", Map.of());
        return repository.findScenes(decision);
    }

    // Vilken karaktär gillar vem?
    public List<Scene> scenes(@Source Character character) {
        OpaClient.OpaDecision decision = authService.authorize("query", "scenes", "Scene", Map.of());
        return repository.findRelated("Character", character.getId(), "<-[:FEATURES]-", "Scene", decision, repository::toScene);
    }

    public List<Scene> povCharacterScenes(@Source Character character) {
        OpaClient.OpaDecision decision = authService.authorize("query", "povCharacterScenes", "Scene", Map.of());
        return repository.findRelated("Character", character.getId(), "<-[:POV_CHARACTER]-", "Scene", decision, repository::toScene);
    }

    public List<Character> characters(@Source Character character) {
        OpaClient.OpaDecision decision = authService.authorize("query", "characters", "Character", Map.of());
        return repository.findRelated("Character", character.getId(), "-[:RELATION]->", "Character", decision, repository::toCharacter);
    }

    // Vilka högre makter håller ihop?
    public List<Location> locations(@Source HigherPower higherPower) {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findRelated("HigherPower", higherPower.getId(), "-[:EXPANDS_INTO]->", "Location", decision, repository::toLocation);
    }

    public List<Location> formerlyRuledLocations(@Source HigherPower higherPower) {
        OpaClient.OpaDecision decision = authService.authorize("query", "formerlyRuledLocations", "Location", Map.of());
        return repository.findRelated("HigherPower", higherPower.getId(), "-[:FORMERLY_RULED]->", "Location", decision, repository::toLocation);
    }

    public List<Organization> organizations(@Source HigherPower higherPower) {
        OpaClient.OpaDecision decision = authService.authorize("query", "organizations", "Organization", Map.of());
        return repository.findRelated("HigherPower", higherPower.getId(), "<-[:INFLUENCED_BY]-", "Organization", decision, repository::toOrganization);
    }

    public List<Organization> loyalToOrganizations(@Source HigherPower higherPower) {
        OpaClient.OpaDecision decision = authService.authorize("query", "loyalToOrganizations", "Organization", Map.of());
        return repository.findRelated("HigherPower", higherPower.getId(), "<-[:LOYAL_TO]-", "Organization", decision, repository::toOrganization);
    }

    public List<PlotThread> plotthreads(@Source HigherPower higherPower) {
        OpaClient.OpaDecision decision = authService.authorize("query", "plotthreads", "PlotThread", Map.of());
        return repository.findRelated("HigherPower", higherPower.getId(), "<-[:INVOLVES]-", "PlotThread", decision, repository::toPlotThread);
    }

    public List<HigherPower> higherpowers(@Source HigherPower higherPower) {
        OpaClient.OpaDecision decision = authService.authorize("query", "higherpowers", "HigherPower", Map.of());
        return repository.findRelated("HigherPower", higherPower.getId(), "-[:RIVAL_OF]->", "HigherPower", decision, repository::toHigherPower);
    }

    // Platser
    public List<HigherPower> higherpowers(@Source Location location) {
        OpaClient.OpaDecision decision = authService.authorize("query", "higherpowers", "HigherPower", Map.of());
        return repository.findRelated("Location", location.getId(), "<-[:EXPANDS_INTO]-", "HigherPower", decision, repository::toHigherPower);
    }

    public List<HigherPower> formerlyRuledHigherPowers(@Source Location location) {
        OpaClient.OpaDecision decision = authService.authorize("query", "formerlyRuledHigherPowers", "HigherPower", Map.of());
        return repository.findRelated("Location", location.getId(), "<-[:FORMERLY_RULED]-", "HigherPower", decision, repository::toHigherPower);
    }

    public List<Organization> organizations(@Source Location location) {
        OpaClient.OpaDecision decision = authService.authorize("query", "organizations", "Organization", Map.of());
        return repository.findRelated("Location", location.getId(), "<-[:GUARDS]-", "Organization", decision, repository::toOrganization);
    }

    public List<Organization> operatesInOrganizations(@Source Location location) {
        OpaClient.OpaDecision decision = authService.authorize("query", "operatesInOrganizations", "Organization", Map.of());
        return repository.findRelated("Location", location.getId(), "<-[:OPERATES_IN]-", "Organization", decision, repository::toOrganization);
    }

    public List<PlotThread> plotthreads(@Source Location location) {
        OpaClient.OpaDecision decision = authService.authorize("query", "plotthreads", "PlotThread", Map.of());
        return repository.findRelated("Location", location.getId(), "<-[:INVOLVES]-", "PlotThread", decision, repository::toPlotThread);
    }

    public List<Scene> scenes(@Source Location location) {
        OpaClient.OpaDecision decision = authService.authorize("query", "scenes", "Scene", Map.of());
        return repository.findRelated("Location", location.getId(), "<-[:OCCURRED_AT]-", "Scene", decision, repository::toScene);
    }

    public List<Location> locations(@Source Location location) {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findRelated("Location", location.getId(), "-[:PART_OF]->", "Location", decision, repository::toLocation);
    }

    // Organisationer osv
    public List<Location> locations(@Source Organization organization) {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findRelated("Organization", organization.getId(), "-[:GUARDS]->", "Location", decision, repository::toLocation);
    }

    public List<Location> operatesInLocations(@Source Organization organization) {
        OpaClient.OpaDecision decision = authService.authorize("query", "operatesInLocations", "Location", Map.of());
        return repository.findRelated("Organization", organization.getId(), "-[:OPERATES_IN]->", "Location", decision, repository::toLocation);
    }

    public List<HigherPower> higherpowers(@Source Organization organization) {
        OpaClient.OpaDecision decision = authService.authorize("query", "higherpowers", "HigherPower", Map.of());
        return repository.findRelated("Organization", organization.getId(), "-[:INFLUENCED_BY]->", "HigherPower", decision, repository::toHigherPower);
    }

    public List<HigherPower> loyalToHigherPowers(@Source Organization organization) {
        OpaClient.OpaDecision decision = authService.authorize("query", "loyalToHigherPowers", "HigherPower", Map.of());
        return repository.findRelated("Organization", organization.getId(), "-[:LOYAL_TO]->", "HigherPower", decision, repository::toHigherPower);
    }

    public List<HigherPower> rivalOfHigherPowers(@Source Organization organization) {
        OpaClient.OpaDecision decision = authService.authorize("query", "rivalOfHigherPowers", "HigherPower", Map.of());
        return repository.findRelated("Organization", organization.getId(), "-[:RIVAL_OF]->", "HigherPower", decision, repository::toHigherPower);
    }

    public List<PlotThread> plotthreads(@Source Organization organization) {
        OpaClient.OpaDecision decision = authService.authorize("query", "plotthreads", "PlotThread", Map.of());
        return repository.findRelated("Organization", organization.getId(), "<-[:INVOLVES]-", "PlotThread", decision, repository::toPlotThread);
    }

    public List<Organization> organizations(@Source Organization organization) {
        OpaClient.OpaDecision decision = authService.authorize("query", "organizations", "Organization", Map.of());
        return repository.findRelated("Organization", organization.getId(), "-[:RIVAL_OF]->", "Organization", decision, repository::toOrganization);
    }

    // Plotten!
    public List<HigherPower> higherpowers(@Source PlotThread plotThread) {
        OpaClient.OpaDecision decision = authService.authorize("query", "higherpowers", "HigherPower", Map.of());
        return repository.findRelated("PlotThread", plotThread.getId(), "-[:INVOLVES]->", "HigherPower", decision, repository::toHigherPower);
    }

    public List<Location> locations(@Source PlotThread plotThread) {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findRelated("PlotThread", plotThread.getId(), "-[:INVOLVES]->", "Location", decision, repository::toLocation);
    }

    public List<Organization> organizations(@Source PlotThread plotThread) {
        OpaClient.OpaDecision decision = authService.authorize("query", "organizations", "Organization", Map.of());
        return repository.findRelated("PlotThread", plotThread.getId(), "-[:INVOLVES]->", "Organization", decision, repository::toOrganization);
    }

    public List<Scene> scenes(@Source PlotThread plotThread) {
        OpaClient.OpaDecision decision = authService.authorize("query", "scenes", "Scene", Map.of());
        return repository.findRelated("PlotThread", plotThread.getId(), "<-[:TIED_TO_THREAD]-", "Scene", decision, repository::toScene);
    }

    // Scener
    public List<Character> characters(@Source Scene scene) {
        OpaClient.OpaDecision decision = authService.authorize("query", "characters", "Character", Map.of());
        return repository.findRelated("Scene", scene.getId(), "-[:FEATURES]->", "Character", decision, repository::toCharacter);
    }

    public List<Character> povCharacterCharacters(@Source Scene scene) {
        OpaClient.OpaDecision decision = authService.authorize("query", "povCharacterCharacters", "Character", Map.of());
        return repository.findRelated("Scene", scene.getId(), "-[:POV_CHARACTER]->", "Character", decision, repository::toCharacter);
    }

    public List<Location> locations(@Source Scene scene) {
        OpaClient.OpaDecision decision = authService.authorize("query", "locations", "Location", Map.of());
        return repository.findRelated("Scene", scene.getId(), "-[:OCCURRED_AT]->", "Location", decision, repository::toLocation);
    }

    public List<PlotThread> plotthreads(@Source Scene scene) {
        OpaClient.OpaDecision decision = authService.authorize("query", "plotthreads", "PlotThread", Map.of());
        return repository.findRelated("Scene", scene.getId(), "-[:TIED_TO_THREAD]->", "PlotThread", decision, repository::toPlotThread);
    }
}
