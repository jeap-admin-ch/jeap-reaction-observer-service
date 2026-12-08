package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.GraphNavigator;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.IdentifiedComponent;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.CauseStep;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.Causes;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.ComponentStatus;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.DeadEnd;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.Effects;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.InterfaceMatches;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.InterfaceUsage;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.Subgraph;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Action;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Edge;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Graph;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Message;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Node;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.ReactionStatus;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.SemanticType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import java.util.LinkedHashSet;
import java.util.List;

import static ch.admin.bit.jeap.reaction.observer.mcp.tools.TestGraph.I1;
import static ch.admin.bit.jeap.reaction.observer.mcp.tools.TestGraph.I2;
import static ch.admin.bit.jeap.reaction.observer.mcp.tools.TestGraph.I3;
import static ch.admin.bit.jeap.reaction.observer.mcp.tools.TestGraph.I4;
import static ch.admin.bit.jeap.reaction.observer.mcp.tools.TestGraph.R1;
import static ch.admin.bit.jeap.reaction.observer.mcp.tools.TestGraph.R2;
import static ch.admin.bit.jeap.reaction.observer.mcp.tools.TestGraph.R3;
import static ch.admin.bit.jeap.reaction.observer.mcp.tools.TestGraph.R4;
import static org.assertj.core.api.Assertions.assertThat;

class GraphQueriesTest {

    private final GraphNavigator navigator = TestGraph.navigator();

    @Test
    void subgraph_hidesSupersededReactions() {
        Subgraph subgraph = GraphQueries.subgraph(navigator, new LinkedHashSet<>(List.of(R2, R4)), false, 0, 10);

        assertThat(subgraph.total()).isEqualTo(1);
        assertThat(subgraph.hiddenSuperseded()).isEqualTo(1);
        assertThat(subgraph.reactions()).singleElement().satisfies(reaction -> {
            assertThat(reaction.reaction().id()).isEqualTo("R12");
            assertThat(reaction.trigger()).isEqualTo("I2");
            assertThat(reaction.actions()).containsExactly("I3");
            assertThat(reaction.predecessors()).containsExactly(new ReactionLink("R14", "SUPERSEDED"));
        });
        assertThat(subgraph.interfaces()).extracting(InterfaceRef::id).containsExactly("I2", "I3");
        assertThat(subgraph.nextOffset()).isNull();
    }

    @Test
    void subgraph_pages() {
        Subgraph subgraph = GraphQueries.subgraph(navigator, new LinkedHashSet<>(List.of(R1, R2, R3, R4)), true, 1,
                2);

        assertThat(subgraph.total()).isEqualTo(4);
        assertThat(subgraph.reactions()).extracting(r -> r.reaction().id()).containsExactly("R12", "R13");
        assertThat(subgraph.nextOffset()).isEqualTo(3);
    }

    @Test
    void interfaces_matchAPartOfTheNameAndCountActiveUses() {
        InterfaceMatches matches = GraphQueries.interfaces(navigator, "shipped", null, null, 0, 10);

        assertThat(matches.interfaces()).singleElement().satisfies(usage -> {
            assertThat(usage.anInterface().id()).isEqualTo("I2");
            assertThat(usage.anInterface().kind()).isEqualTo(InterfaceRef.MESSAGE);
            assertThat(usage.anInterface().variant()).isEqualTo("v2");
            assertThat(usage.emittedBy()).isEqualTo(1);
            assertThat(usage.triggers()).isEqualTo(1);
            assertThat(usage.emittingComponents()).containsExactly("order-service");
            assertThat(usage.consumingComponents()).containsExactly("billing-service");
        });
    }

    @Test
    void interfaces_flagOperationsTheCallerNamed() {
        InterfaceMatches matches = GraphQueries.interfaces(navigator, null, "http_request", null, 0, 10);

        assertThat(matches.interfaces()).extracting(InterfaceUsage::callerNamed).containsExactly(true);
        assertThat(matches.interfaces().getFirst().anInterface().provider()).isEqualTo("//payments.example");
    }

    @Test
    void interfaces_ofASubject() {
        InterfaceMatches matches = GraphQueries.interfaces(navigator, null, null,
                SubjectResolver.ofSystem("ORDERS"), 0, 10);

        assertThat(matches.interfaces()).extracting(usage -> usage.anInterface().id())
                .containsExactlyInAnyOrder("I1", "I2");
    }

    @Test
    void interfaces_ofASubjectLeaveOutItsSupersededReactions() {
        InterfaceMatches matches = GraphQueries.interfaces(navigator, null, null,
                reaction -> reaction.id() == TestGraph.R4.id(), 0, 10);

        assertThat(matches.total()).isZero();
    }

    @Test
    void causes_walkBackToAReactionWithoutTrigger() {
        Causes causes = GraphQueries.causesOf(navigator, R2, 3, false);

        assertThat(causes.deadEnd()).isNull();
        assertThat(causes.steps()).extracting(CauseStep::depth, CauseStep::anInterface)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, "I2"),
                        org.assertj.core.groups.Tuple.tuple(2, "I1"));
        assertThat(causes.steps().get(0).emittedBy()).singleElement().satisfies(emitter -> {
            assertThat(emitter.reaction().id()).isEqualTo("R11");
            assertThat(emitter.triggeredBy()).isEqualTo("I1");
            assertThat(emitter.deadEnd()).isNull();
        });
        assertThat(causes.steps().get(1).emittedBy()).singleElement().satisfies(emitter -> {
            assertThat(emitter.reaction().id()).isEqualTo("R13");
            assertThat(emitter.deadEnd()).isEqualTo(GraphQueries.ACTION_ONLY_REACTION);
        });
    }

    @Test
    void causes_stopAtTheDepth() {
        Causes causes = GraphQueries.causesOf(navigator, R2, 1, false);

        assertThat(causes.steps()).singleElement().satisfies(step ->
                assertThat(step.emittedBy().getFirst().deadEnd()).isEqualTo(GraphQueries.DEPTH_LIMIT));
        assertThat(causes.interfaces()).extracting(InterfaceRef::id).containsExactly("I2", "I1");
    }

    @Test
    void causes_ofAReactionWithoutTrigger() {
        Causes causes = GraphQueries.causesOf(navigator, R3, 2, false);

        assertThat(causes.deadEnd()).isEqualTo(GraphQueries.ACTION_ONLY_REACTION);
        assertThat(causes.steps()).isEmpty();
    }

    @Test
    void causes_ofAnInterfaceNoReactionEmits() {
        Causes causes = GraphQueries.causes(navigator, List.of(I4), 2, false);

        assertThat(causes.steps()).singleElement().satisfies(step -> {
            assertThat(step.deadEnd()).isEqualTo(GraphQueries.NO_PRODUCER_OBSERVED);
            assertThat(step.emittedBy()).isEmpty();
        });
    }

    @Test
    void causes_stopAtTheNodeLimitAlsoWithinTheEmittersOfOneInterface() {
        // One interface emitted by more reactions than the walk may visit
        Message hub = new Message(1, "ch.example.HubEvent", null, SemanticType.EVENT);
        List<Node> nodes = new ArrayList<>(List.of(hub));
        List<Edge> edges = new ArrayList<>();
        for (int i = 0; i < GraphQueries.MAX_WALKED_NODES + 50; i++) {
            Reaction emitter = Reaction.builder().id(1000 + i).component("c" + i).system("s").build();
            nodes.add(emitter);
            edges.add(new Action(emitter, hub));
        }
        GraphNavigator wide = GraphNavigator.of(new Graph(nodes, edges));

        Causes causes = GraphQueries.causes(wide, List.of(hub), 1, false);

        assertThat(causes.truncated()).isTrue();
        assertThat(causes.steps().getFirst().emittedBy()).hasSizeLessThan(GraphQueries.MAX_WALKED_NODES);
    }

    @Test
    void effects_walkForward() {
        Effects effects = GraphQueries.effects(navigator, List.of(I1), 3, false);

        assertThat(effects.steps()).extracting(step -> step.depth() + ":" + step.reaction().id())
                .containsExactly("1:R11", "2:R12");
        assertThat(effects.deadEnds()).containsExactly(new DeadEnd(3, "I3", GraphQueries.NO_CONSUMER_OBSERVED));
        assertThat(effects.truncated()).isFalse();
    }

    @Test
    void effects_stopAtTheDepth() {
        Effects effects = GraphQueries.effects(navigator, List.of(I1), 1, true);

        assertThat(effects.steps()).extracting(step -> step.reaction().id()).containsExactly("R11");
        assertThat(effects.deadEnds()).containsExactly(new DeadEnd(2, "I2", GraphQueries.DEPTH_LIMIT));
    }

    @Test
    void effects_includeSupersededOnRequest() {
        Effects effects = GraphQueries.effects(navigator, List.of(I2), 1, true);

        assertThat(effects.steps()).extracting(step -> step.reaction().id()).containsExactly("R12", "R14");
    }

    @Test
    void componentStatus_tellsComponentsWithoutReactionsInTheGraph() {
        List<ComponentStatus> status = GraphQueries.componentStatus(navigator, List.of(
                new IdentifiedComponent("billing-service", "billing", 3),
                new IdentifiedComponent("gone-service", "billing", 1),
                new IdentifiedComponent("order-service", "orders", 1)), SubjectResolver.ofSystem("Billing"));

        assertThat(status).containsExactly(
                new ComponentStatus("billing-service", "billing", 3, 2, null, true),
                new ComponentStatus("gone-service", "billing", 1, 0, null, false));
    }

    @Test
    void componentStatus_ordersSystemsIgnoringCase() {
        List<ComponentStatus> status = GraphQueries.componentStatus(navigator, List.of(
                new IdentifiedComponent("x-service", "billing", 1),
                new IdentifiedComponent("y-service", "WVS", 1),
                new IdentifiedComponent("z-service", "agir", 1)), null);

        assertThat(status).extracting(ComponentStatus::system).containsExactly("agir", "billing", "WVS");
    }

    @Test
    void componentStatus_keepsTheComponentsOfOneSystemTogetherWhateverItsSpelling() {
        List<ComponentStatus> status = GraphQueries.componentStatus(navigator, List.of(
                new IdentifiedComponent("c-service", "WVS", 1),
                new IdentifiedComponent("b-service", "wvs", 1),
                new IdentifiedComponent("a-service", "WVS", 1)), null);

        assertThat(status).extracting(ComponentStatus::name).containsExactly("a-service", "b-service", "c-service");
    }

    @Test
    void interfaces_tellTheTopicsOfAMessageApart() {
        Message onOrders = new Message(31, "event", "ch.example.PaymentEvent", "ch.example.PaymentEvent", null,
                SemanticType.EVENT, "payments-orders");
        Message onBilling = new Message(32, "event", "ch.example.PaymentEvent", "ch.example.PaymentEvent", null,
                SemanticType.EVENT, "payments-billing");
        Reaction emitter = Reaction.builder().id(41).component("payment-service").system("payments")
                .status(ReactionStatus.ACTIVE).build();
        List<Node> nodes = List.of(onOrders, onBilling, emitter);
        List<Edge> edges = List.of(new Action(emitter, onOrders), new Action(emitter, onBilling));
        GraphNavigator withTopics = GraphNavigator.of(new Graph(nodes, edges));

        InterfaceMatches byName = GraphQueries.interfaces(withTopics, "PaymentEvent", null, null, 0, 10);
        assertThat(byName.interfaces()).extracting(usage -> usage.anInterface().topic())
                .containsExactly("payments-billing", "payments-orders");

        InterfaceMatches byTopic = GraphQueries.interfaces(withTopics, "ORDERS", null, null, 0, 10);
        assertThat(byTopic.interfaces()).singleElement()
                .satisfies(usage -> assertThat(usage.anInterface().id()).isEqualTo("I31"));
    }

    @Test
    void interfaceRefs() {
        assertThat(InterfaceRef.of(I3)).isEqualTo(new InterfaceRef("I3", "http_request",
                "//payments.example GET /api/pay", InterfaceRef.HTTP_OPERATION, null, null, null,
                "//payments.example", "GET", "/api/pay"));
        assertThat(InterfaceRef.of(I1).fqn()).isEqualTo("ch.example.OrderCreatedEvent");
    }
}
