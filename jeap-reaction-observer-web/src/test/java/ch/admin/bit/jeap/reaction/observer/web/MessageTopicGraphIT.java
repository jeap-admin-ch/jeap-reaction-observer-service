package ch.admin.bit.jeap.reaction.observer.web;

import ch.admin.bit.jeap.reaction.observer.domain.aggregation.AggregationService;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Action;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Message;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Trigger;
import ch.admin.bit.jeap.reaction.observer.service.test.model.TestObservation;
import ch.admin.bit.jeap.reaction.observer.service.test.model.TestReaction;
import ch.admin.bit.jeap.reaction.observer.web.service.ScheduledTasksService;
import ch.admin.bit.jeap.security.test.resource.JeapAuthenticationTestTokenBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static ch.admin.bit.jeap.reaction.observer.domain.aggregation.TimeUtils.getToday;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MessageTopicGraphIT extends IntegrationTestBase {
    @Autowired
    private AggregationService aggregationService;
    @Autowired
    private ScheduledTasksService scheduledTasksService;
    @Autowired
    private GraphHolder graphHolder;
    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void topicIdentitySurvivesKafkaPersistenceAndBothGraphExports() throws Exception {
        jdbcTemplate.update("UPDATE topic_identity_state SET enabled = true WHERE id = 1");
        var a = observation("topic-a");
        var b = observation("topic-b");
        persist("producer-a", null, List.of(a));
        persist("consumer-a", a, List.of());
        persist("producer-b", null, List.of(b));
        persist("consumer-b", b, List.of());
        persist("legacy", TestObservation.ofEvent("Shared/variant"), List.of());
        refresh();

        var messages = graphHolder.getGraph().nodes().stream().filter(Message.class::isInstance).map(Message.class::cast).toList();
        assertThat(messages).hasSize(3).extracting(Message::topic).containsExactlyInAnyOrder("topic-a", "topic-b", null);
        assertThat(messages).extracting(Message::id).doesNotHaveDuplicates();
        assertThat(messages).extracting(Message::fqn).containsOnly("Shared/variant");
        long aId = messages.stream().filter(m -> "topic-a".equals(m.topic())).findFirst().orElseThrow().id();
        long bId = messages.stream().filter(m -> "topic-b".equals(m.topic())).findFirst().orElseThrow().id();
        assertEdges("producer-a", "consumer-a", aId);
        assertEdges("producer-b", "consumer-b", bId);
        assertExports(aId, bId);
        assertInterfaceIndexTopics();

        // Only a genuinely observed reaction may connect the two topics.
        persist("bridge", a, List.of(b));
        refresh();
        long bridgeId = reactionId("bridge");
        assertThat(graphHolder.getGraph().edges()).anyMatch(e -> e instanceof Trigger t && t.source().getId() == aId && t.target().id() == bridgeId);
        assertThat(graphHolder.getGraph().edges()).anyMatch(e -> e instanceof Action action && action.source().id() == bridgeId && action.target().getId() == bId);
        assertExports(aId, bId);
    }

    private void assertEdges(String producer, String consumer, long messageId) {
        var edges = graphHolder.getGraph().edges();
        assertThat(edges).filteredOn(e -> e instanceof Action a && a.target().getId() == messageId)
                .singleElement().satisfies(e -> assertThat(((Action) e).source().id()).isEqualTo(reactionId(producer)));
        assertThat(edges).filteredOn(e -> e instanceof Trigger t && t.source().getId() == messageId)
                .singleElement().satisfies(e -> assertThat(((Trigger) e).target().id()).isEqualTo(reactionId(consumer)));
    }

    private void assertExports(long aId, long bId) throws Exception {
        for (String path : List.of("/api/graphs", "/api/v2/graphs", "/api/graphs/messages/Shared")) {
            var token = JeapAuthenticationTestTokenBuilder.create().withUserRoles("reactionobserver_@reactions_#read").build();
            String response = mvc.perform(get(path).with(authentication(token))).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            JsonNode root = jsonMapper.readTree(response);
            if (path.endsWith("/Shared")) {
                root = root.get("Shared/variant");
            }
            JsonNode nodes = root.has("graph") ? root.get("graph").get("nodes") : root.get("nodes");
            var messages = new java.util.ArrayList<JsonNode>();
            nodes.forEach(n -> { if ("MESSAGE".equals(n.path("nodeType").asString())) messages.add(n); });
            assertThat(messages).hasSize(3);
            if (path.contains("v2")) {
                assertThat(messages).extracting(n -> n.path("id").asString()).contains("I" + aId, "I" + bId).doesNotHaveDuplicates();
                assertThat(messages).extracting(n -> n.path("topic").isTextual() ? n.get("topic").asString() : null).contains("topic-a", "topic-b");
                assertThat(messages).extracting(n -> n.path("fqn").asString()).containsOnly("Shared/variant");
            } else {
                assertThat(messages).extracting(n -> n.path("id").asLong()).contains(aId, bId).doesNotHaveDuplicates();
            }
        }
    }

    private void assertInterfaceIndexTopics() throws Exception {
        var token = JeapAuthenticationTestTokenBuilder.create().withUserRoles("reactionobserver_@reactions_#read").build();
        String response = mvc.perform(get("/api/v2/graphs/interfaces").with(authentication(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var topics = new java.util.ArrayList<String>();
        jsonMapper.readTree(response).get("entries").forEach(entry -> {
            if ("Shared/variant".equals(entry.path("fqn").asString())) {
                topics.add(entry.path("topic").isTextual() ? entry.get("topic").asString() : null);
            }
        });
        assertThat(topics).containsExactlyInAnyOrder("topic-a", "topic-b", null);
    }

    private long reactionId(String component) {
        return graphHolder.getGraph().nodes().stream().filter(Reaction.class::isInstance).map(Reaction.class::cast)
                .filter(r -> component.equals(r.component())).findFirst().orElseThrow().id();
    }

    private void persist(String component, TestObservation trigger, List<TestObservation> actions) {
        var reaction = new TestReaction(trigger, actions, component);
        sendAndAwaitReactionPersistence(reaction, "system", component);
        sendAndAwaitObservedEventForReaction(reaction, "system", component, 5);
    }

    private void refresh() {
        aggregationService.aggregateData(getToday());
        scheduledTasksService.refreshReactionGraphInternal();
    }

    private static TestObservation observation(String topic) {
        return new TestObservation("event", "Shared/variant", new TreeMap<>(Map.of("topic", topic)), "event:Shared/variant:" + topic);
    }
}
