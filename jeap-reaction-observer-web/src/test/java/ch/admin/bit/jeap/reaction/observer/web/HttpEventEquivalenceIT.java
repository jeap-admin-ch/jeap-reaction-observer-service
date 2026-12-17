package ch.admin.bit.jeap.reaction.observer.web;

import ch.admin.bit.jeap.reaction.observer.domain.models.Reaction;
import ch.admin.bit.jeap.reaction.observer.event.identified.v2.ReactionIdentifiedEvent;
import ch.admin.bit.jeap.reaction.observer.event.observed.ReactionsObservedEvent;
import ch.admin.bit.jeap.reaction.observer.service.test.ReactionIdentifiedV2EventBuilder;
import ch.admin.bit.jeap.reaction.observer.service.test.ReactionsObservedEventBuilder;
import ch.admin.bit.jeap.reaction.observer.service.test.model.TestObservation;
import ch.admin.bit.jeap.reaction.observer.service.test.model.TestReaction;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.chrono.ChronoZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The two inputs carry the same business data, and nothing after them knows which one the data came by: the same
 * reactions, reported once as events by one component and once over HTTP by another, are stored the same way -
 * the same reactions, the same interfaces, the same counts on the same day.
 */
class HttpEventEquivalenceIT extends IntegrationTestBase {

    private static final String SYSTEM = "JME";
    private static final String EVENT_COMPONENT = "jme-eq-event-service";
    private static final String HTTP_COMPONENT = "jme-eq-http-service";
    private static final int MODEL_VERSION = 2;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final TestReaction TRIGGER_ONLY = new TestReaction(
            message("event", "JmeEqOrderSubmittedEvent", "jme-eq-order-submitted"), List.of(),
            "event:JmeEqOrderSubmittedEvent#triggerOnly");
    private static final TestReaction ACTION_ONLY = new TestReaction(null,
            List.of(message("command", "JmeEqReserveStockCommand", "jme-eq-reserve-stock")),
            "actionOnly");
    private static final TestReaction FULL = new TestReaction(
            TestObservation.ofHttpRequest("jme-eq-order-service", "POST", "/api/orders"),
            List.of(message("event", "JmeEqOrderAcceptedEvent", "jme-eq-order-accepted"),
                    TestObservation.ofHttpRequest("jme-eq-partner-service", "GET", "/api/partners/{}")),
            "http_request:jme-eq-order-service POST /api/orders#full");
    private static final List<TestReaction> REACTIONS = List.of(TRIGGER_ONLY, ACTION_ONLY, FULL);

    @Test
    void theSameReactions_reportedAsEventsAndOverHttp_areStoredTheSameWay() throws Exception {
        Instant end = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant start = end.minusSeconds(300);
        Map<String, Integer> counts = Map.of(TRIGGER_ONLY.id(), 3, ACTION_ONLY.id(), 5, FULL.id(), 7);

        Map<String, Instant> identifiedAt = reportAsEvents(start, end, counts);
        reportOverHttp(start, end, counts, identifiedAt);

        for (TestReaction testReaction : REACTIONS) {
            Reaction byEvent = reactionRepository.findByComponentAndReactionId(EVENT_COMPONENT, testReaction.id())
                    .orElseThrow();
            Reaction byHttp = reactionRepository.findByComponentAndReactionId(HTTP_COMPONENT, testReaction.id())
                    .orElseThrow();
            assertThat(byHttp)
                    .describedAs(testReaction.id())
                    .usingRecursiveComparison()
                    .ignoringFields("component")
                    .withComparatorForType(ChronoZonedDateTime.timeLineOrder(), ZonedDateTime.class)
                    .isEqualTo(byEvent);
            assertThat(byHttp.system()).isEqualTo("jme");
            assertThat(interfacesOf(HTTP_COMPONENT, testReaction.id()))
                    .describedAs("the interfaces of " + testReaction.id())
                    .isEqualTo(interfacesOf(EVENT_COMPONENT, testReaction.id()))
                    .isNotEmpty();
            assertThat(countsOf(HTTP_COMPONENT, testReaction.id()))
                    .describedAs("the counts of " + testReaction.id())
                    .isEqualTo(countsOf(EVENT_COMPONENT, testReaction.id()))
                    .hasSize(1);
        }
    }

    /** Reports the reactions as events and returns when each was identified, the time its event was created. */
    private Map<String, Instant> reportAsEvents(Instant start, Instant end, Map<String, Integer> counts) {
        Map<String, Instant> identifiedAt = new HashMap<>();
        for (TestReaction testReaction : REACTIONS) {
            ReactionIdentifiedEvent event = ReactionIdentifiedV2EventBuilder.buildEvent(SYSTEM, EVENT_COMPONENT,
                    testReaction, MODEL_VERSION);
            identifiedAt.put(testReaction.id(), event.getIdentity().getCreated());
            sendSync("reaction-identified", event);
        }
        await().until(() -> REACTIONS.stream().allMatch(reaction ->
                reactionRepository.findByComponentAndReactionId(EVENT_COMPONENT, reaction.id()).isPresent()));

        ReactionsObservedEvent observed = new ReactionsObservedEventBuilder(EVENT_COMPONENT, SYSTEM)
                .serviceInstanceIdentifier(UUID.randomUUID())
                .countByReactionId(counts)
                .reactionModelVersion(MODEL_VERSION)
                .timeframe(start, end)
                .build();
        sendSync("reactions-observed", observed);
        await().until(() -> observedReactionIsPersisted(observed.getIdentity().getIdempotenceId()) == REACTIONS.size());
        return identifiedAt;
    }

    private void reportOverHttp(Instant start, Instant end, Map<String, Integer> counts,
                                Map<String, Instant> identifiedAt)
            throws Exception {
        ObjectNode report = JSON.createObjectNode();
        report.put("schemaVersion", 1);
        report.put("system", SYSTEM);
        report.put("component", HTTP_COMPONENT);
        report.put("reportId", UUID.randomUUID().toString());
        report.putObject("timeframe")
                .put("start", start.atOffset(ZoneOffset.ofHours(1)).toString())
                .put("end", end.atOffset(ZoneOffset.ofHours(1)).toString());
        ArrayNode entries = report.putArray("entries");
        for (TestReaction testReaction : REACTIONS) {
            ObjectNode entry = entries.addObject();
            entry.put("reactionId", testReaction.id());
            entry.put("count", counts.get(testReaction.id()));
            entry.put("reactionModelVersion", MODEL_VERSION);
            ObjectNode definition = entry.putObject("definition");
            definition.put("identifiedAt", identifiedAt.get(testReaction.id()).toString());
            if (testReaction.trigger() != null) {
                definition.set("trigger", observation(testReaction.trigger()));
            }
            ArrayNode actions = definition.putArray("actions");
            testReaction.actions().forEach(action -> actions.add(observation(action)));
        }

        mvc.perform(post(HttpIngestionTestBase.REPORTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(report.toString())
                        .with(authentication(HttpIngestionTestBase.token(HttpIngestionTestBase.REPORT_ROLE))))
                .andExpect(status().isNoContent());
    }

    private List<Map<String, Object>> interfacesOf(String component, String reactionId) {
        return jdbcTemplate.queryForList("""
                select 'trigger' as role, i.type, i.fqn, null as action_id from reaction r
                    join interface i on i.id = r.interface_id
                    where r.component = ? and r.reaction_id = ?
                union all
                select 'action', i.type, i.fqn, a.action_id from reaction r
                    join action a on a.reaction_id = r.id
                    join interface i on i.id = a.interface_id
                    where r.component = ? and r.reaction_id = ?
                order by role, type, fqn""", component, reactionId, component, reactionId);
    }

    private List<Map<String, Object>> countsOf(String component, String reactionId) {
        return jdbcTemplate.queryForList("""
                select o.timeframe_start, o.timeframe_end, o.observation_date, o.count
                from observed_reaction o join reaction r on r.id = o.reaction_fk
                where r.component = ? and r.reaction_id = ?""", component, reactionId);
    }

    private static ObjectNode observation(TestObservation observation) {
        ObjectNode node = JSON.createObjectNode();
        node.put("id", observation.id());
        node.put("type", observation.type());
        node.put("fqn", observation.fqn());
        ObjectNode props = node.putObject("props");
        observation.props().forEach(props::put);
        return node;
    }

    private static TestObservation message(String type, String messageType, String topic) {
        return new TestObservation(type, messageType, new TreeMap<>(Map.of("topic", topic)),
                type + ":" + messageType + "#" + topic);
    }
}
