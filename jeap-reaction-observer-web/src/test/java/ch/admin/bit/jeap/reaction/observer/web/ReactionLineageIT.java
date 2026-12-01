package ch.admin.bit.jeap.reaction.observer.web;

import ch.admin.bit.jeap.reaction.observer.domain.aggregation.AggregationService;
import ch.admin.bit.jeap.reaction.observer.event.observed.ReactionsObservedEvent;
import ch.admin.bit.jeap.reaction.observer.service.test.ReactionIdentifiedV2EventBuilder;
import ch.admin.bit.jeap.reaction.observer.service.test.ReactionsObservedEventBuilder;
import ch.admin.bit.jeap.reaction.observer.service.test.model.TestObservation;
import ch.admin.bit.jeap.reaction.observer.service.test.model.TestReaction;
import ch.admin.bit.jeap.reaction.observer.web.service.ScheduledTasksService;
import ch.admin.bit.jeap.security.resource.token.JeapAuthenticationToken;
import ch.admin.bit.jeap.security.test.resource.JeapAuthenticationTestTokenBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static ch.admin.bit.jeap.reaction.observer.domain.aggregation.TimeUtils.getToday;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A component moves to reaction model version 2, from the events to the answers: the API v2 connects the reaction
 * the component reported before to the one it reports now and marks it as superseded, while the API v1 shows the
 * two side by side as it did.
 */
class ReactionLineageIT extends IntegrationTestBase {

    private static final String READ_ROLE = "reactionobserver_@reactions_#read";
    private static final String SYSTEM = "shop";
    private static final String COMPONENT = "order-service";
    private static final int COUNT_PER_DAY = 5;

    private static final TestObservation ORDER_SUBMITTED = TestObservation.ofEvent("OrderSubmitted");
    private static final TestObservation ORDER_CONFIRMED = TestObservation.ofEvent("OrderConfirmed");
    private static final TestObservation PAYMENT_CALL =
            TestObservation.ofHttpRequest("payment-service", "POST", "/api/payments");

    /** What model version 1 reports, and what model version 2 reports for the same execution. */
    private static final TestReaction EARLIER =
            new TestReaction(ORDER_SUBMITTED, List.of(ORDER_CONFIRMED), "confirm-order");
    private static final TestReaction LATER =
            new TestReaction(ORDER_SUBMITTED, List.of(ORDER_CONFIRMED, PAYMENT_CALL), "confirm-order-with-payment");

    @Autowired
    AggregationService aggregationService;
    @Autowired
    ScheduledTasksService scheduledTasksService;
    @Autowired
    JsonMapper jsonMapper;

    @Test
    void anUpgradedComponent_hasItsEarlierReactionConnected_andSupersededOnceTheNewOneIsObservedOnALaterDay()
            throws Exception {
        LocalDate dayOfTheUpgrade = getToday().minusDays(2);
        LocalDate dayAfter = getToday().minusDays(1);
        identify(EARLIER, 1);
        identify(LATER, 2);
        // On the day of the upgrade old and new instances count
        count(EARLIER, dayOfTheUpgrade, 1);
        count(LATER, dayOfTheUpgrade, 2);

        // when: the day of the upgrade is aggregated
        aggregationService.aggregateData(dayOfTheUpgrade);
        scheduledTasksService.refreshReactionGraphInternal();

        // then: the two reactions are connected, and both are active, as they were observed on the same day
        JsonNode graphOnTheDayOfTheUpgrade = getJson("/api/v2/graphs").get("graph");
        String earlierId = reactionWithActions(graphOnTheDayOfTheUpgrade, 1).get("id").asString();
        String laterId = reactionWithActions(graphOnTheDayOfTheUpgrade, 2).get("id").asString();
        assertThat(edgesOfType(graphOnTheDayOfTheUpgrade, "PREDECESSOR")).containsExactly(laterId + " -> " + earlierId);
        assertThat(reaction(graphOnTheDayOfTheUpgrade, earlierId)).isEqualTo(jsonMapper.readTree("""
                {"nodeType":"REACTION","id":"%s","component":"order-service","system":"shop","median":5,\
                "status":"ACTIVE","reactionModelVersion":1,"lastObserved":"%s"}"""
                .formatted(earlierId, dayOfTheUpgrade)));
        assertThat(reaction(graphOnTheDayOfTheUpgrade, laterId).get("status").asString()).isEqualTo("ACTIVE");
        String tagV2OnTheDayOfTheUpgrade = entityTagOf("/api/v2/graphs/components/" + COMPONENT);
        String tagV1OnTheDayOfTheUpgrade = entityTagOf("/api/graphs/components/" + COMPONENT);

        // when: on the day after only new instances count, and that day is aggregated
        count(LATER, dayAfter, 2);
        aggregationService.aggregateData(dayAfter);
        scheduledTasksService.refreshReactionGraphInternal();

        // then: the earlier reaction is superseded, and each reaction says when and by which model version it was
        // observed last
        JsonNode graph = getJson("/api/v2/graphs/components/" + COMPONENT).get("graph");
        assertThat(edgesOfType(graph, "PREDECESSOR")).containsExactly(laterId + " -> " + earlierId);
        assertThat(reaction(graph, earlierId)).isEqualTo(jsonMapper.readTree("""
                {"nodeType":"REACTION","id":"%s","component":"order-service","system":"shop","median":5,\
                "status":"SUPERSEDED","reactionModelVersion":1,"lastObserved":"%s"}"""
                .formatted(earlierId, dayOfTheUpgrade)));
        assertThat(reaction(graph, laterId)).isEqualTo(jsonMapper.readTree("""
                {"nodeType":"REACTION","id":"%s","component":"order-service","system":"shop","median":5,\
                "status":"ACTIVE","reactionModelVersion":2,"lastObserved":"%s"}"""
                .formatted(laterId, dayAfter)));

        // and: the entity tag of the v2 has moved with the status and the day, the one of the v1 has not - the v1
        // shows the two reactions side by side and without an edge between them, as it did
        assertThat(entityTagOf("/api/v2/graphs/components/" + COMPONENT)).isNotEqualTo(tagV2OnTheDayOfTheUpgrade);
        assertThat(entityTagOf("/api/graphs/components/" + COMPONENT)).isEqualTo(tagV1OnTheDayOfTheUpgrade);
        JsonNode graphV1 = getJson("/api/graphs/components/" + COMPONENT).get("graph");
        assertThat(graphV1.get("nodes").valueStream()
                .filter(node -> "REACTION".equals(node.get("nodeType").asString())))
                .hasSize(2)
                .allSatisfy(node -> assertThat(node.propertyNames()).doesNotContain("status", "lastObserved"));
        assertThat(graphV1.get("edges").valueStream().map(edge -> edge.get("edgeType").asString()).distinct())
                .containsExactlyInAnyOrder("TRIGGER", "ACTION");

        // and: a refresh on the same data answers the same graphs
        String tagV2 = entityTagOf("/api/v2/graphs");
        scheduledTasksService.refreshReactionGraphInternal();
        assertThat(entityTagOf("/api/v2/graphs")).isEqualTo(tagV2);
    }

    /** The API promises the field of the last day for every reaction, also where there is no such day. */
    @Test
    void aReactionOnlyReportedWithCountsOfZero_isInTheGraph_activeAndWithNullAsItsLastDay() throws Exception {
        LocalDate yesterday = getToday().minusDays(1);
        identify(EARLIER, 1);
        count(EARLIER, yesterday, 1, 0);

        aggregationService.aggregateData(yesterday);
        scheduledTasksService.refreshReactionGraphInternal();

        JsonNode node = reactionWithActions(getJson("/api/v2/graphs").get("graph"), 1);
        assertThat(node).isEqualTo(jsonMapper.readTree("""
                {"nodeType":"REACTION","id":"%s","component":"order-service","system":"shop","median":0,\
                "status":"ACTIVE","reactionModelVersion":1,"lastObserved":null}"""
                .formatted(node.get("id").asString())));
    }

    private void identify(TestReaction reaction, int reactionModelVersion) {
        sendSync("reaction-identified",
                ReactionIdentifiedV2EventBuilder.buildEvent(SYSTEM, COMPONENT, reaction, reactionModelVersion));
        await().until(() -> reactionRepository.findByComponentAndReactionId(COMPONENT, reaction.id()).isPresent());
    }

    private void count(TestReaction reaction, LocalDate day, int reactionModelVersion) {
        count(reaction, day, reactionModelVersion, COUNT_PER_DAY);
    }

    /** The reaction is reported with the count by an emitter with the model version, in an interval of the day. */
    private void count(TestReaction reaction, LocalDate day, int reactionModelVersion, int count) {
        Instant start = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant();
        ReactionsObservedEvent event = new ReactionsObservedEventBuilder(COMPONENT, SYSTEM)
                .serviceInstanceIdentifier(UUID.randomUUID())
                .countByReactionId(Map.of(reaction.id(), count))
                .reactionModelVersion(reactionModelVersion)
                .timeframe(start, start.plusSeconds(300))
                .build();
        sendSync("reactions-observed", event);
        String idempotenceId = event.getIdentity().getIdempotenceId();
        await().until(() -> observedReactionIsPersisted(idempotenceId) == 1);
    }

    private JsonNode reactionWithActions(JsonNode graph, int numberOfActions) {
        return graph.get("nodes").valueStream()
                .filter(node -> "REACTION".equals(node.get("nodeType").asString()))
                .filter(node -> edgesOfType(graph, "ACTION").stream()
                                        .filter(edge -> edge.startsWith(node.get("id").asString() + " -> "))
                                        .count() == numberOfActions)
                .findFirst().orElseThrow();
    }

    private static JsonNode reaction(JsonNode graph, String id) {
        return graph.get("nodes").valueStream()
                .filter(node -> id.equals(node.get("id").asString()))
                .findFirst().orElseThrow();
    }

    /** The edges of the type, each as the ids of its source and its target. */
    private static List<String> edgesOfType(JsonNode graph, String edgeType) {
        return graph.get("edges").valueStream()
                .filter(edge -> edgeType.equals(edge.get("edgeType").asString()))
                .map(edge -> edge.get("sourceId").asString() + " -> " + edge.get("targetId").asString())
                .toList();
    }

    private String entityTagOf(String path) throws Exception {
        return fetch(path).getResponse().getHeader(HttpHeaders.ETAG);
    }

    private JsonNode getJson(String path) throws Exception {
        return jsonMapper.readTree(fetch(path).getResponse().getContentAsString());
    }

    private MvcResult fetch(String path) throws Exception {
        return mvc.perform(get(path).with(authentication(readRole())))
                .andExpect(status().isOk())
                .andReturn();
    }

    private static JeapAuthenticationToken readRole() {
        return JeapAuthenticationTestTokenBuilder.create().withUserRoles(READ_ROLE).build();
    }
}
