package ch.admin.bit.jeap.reaction.observer.web.service;

import ch.admin.bit.jeap.reaction.observer.web.GraphV2TestGraph;
import ch.admin.bit.jeap.reaction.observer.web.models.graph.*;
import ch.admin.bit.jeap.reaction.observer.web.models.graph.v2.EdgeV2Dto;
import ch.admin.bit.jeap.reaction.observer.web.models.graph.v2.GraphV2Dto;
import ch.admin.bit.jeap.reaction.observer.web.models.graph.v2.NodeV2Dto;
import ch.admin.bit.jeap.reaction.observer.web.models.graph.v2.ReactionNodeV2Dto;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

class GraphFingerprintCalculatorTest {

    private final JsonMapper jsonMapper = new JsonMapper();
    private final GraphFingerprintCalculator calculator = new GraphFingerprintCalculator(jsonMapper);

    @Test
    void shouldCalculateValidFingerprintForGraphDto() {
        GraphDto graphDto = createSampleGraph();

        String fingerprint = calculator.calculate(graphDto);

        assertThat(fingerprint)
                .isNotNull()
                .hasSize(64); // SHA-256 hex string length
    }

    @Test
    void shouldReturnSameFingerprintForSameGraphDto() {
        GraphDto graphDto1 = createSampleGraph();
        GraphDto graphDto2 = createSampleGraph();

        String fingerprint1 = calculator.calculate(graphDto1);
        String fingerprint2 = calculator.calculate(graphDto2);

        assertThat(fingerprint1).isEqualTo(fingerprint2);
    }

    @Test
    void shouldReturnSameFingerprintForSameGraphWithDifferentOrder() {
        MessageNodeDto messageNode = new MessageNodeDto(1L, "TestType", "v1");
        ReactionNodeDto reactionNode = new ReactionNodeDto(2L, "TestComponent", 5);
        TriggerEdgeDto triggerEdge = new TriggerEdgeDto(1L, NodeDtoType.MESSAGE, 2L, 5);

        // Original order
        GraphDto graphDto1 = new GraphDto(List.of(messageNode, reactionNode), List.of(triggerEdge));

        // Reversed order
        GraphDto graphDto2 = new GraphDto(List.of(reactionNode, messageNode), List.of(triggerEdge));

        String fingerprint1 = calculator.calculate(graphDto1);
        String fingerprint2 = calculator.calculate(graphDto2);

        assertThat(fingerprint1).isEqualTo(fingerprint2);
    }

    @Test
    void shouldReturnSameFingerprintForSameEdgesInDifferentOrder() {
        MessageNodeDto messageNode = new MessageNodeDto(1L, "TypeA", "v1");
        ReactionNodeDto reactionNode = new ReactionNodeDto(2L, "ComponentA", 5);
        TriggerEdgeDto edge1 = new TriggerEdgeDto(1L, NodeDtoType.MESSAGE, 2L, 5);
        ActionEdgeDto edge2 = new ActionEdgeDto(2L, 1L, NodeDtoType.MESSAGE);

        GraphDto graphDto1 = new GraphDto(List.of(messageNode, reactionNode), List.of(edge1, edge2));
        GraphDto graphDto2 = new GraphDto(List.of(messageNode, reactionNode), List.of(edge2, edge1));

        String fingerprint1 = calculator.calculate(graphDto1);
        String fingerprint2 = calculator.calculate(graphDto2);

        assertThat(fingerprint1).isEqualTo(fingerprint2);
    }

    @Test
    void shouldReturnDifferentFingerprintForDifferentMedian() {
        MessageNodeDto messageNode = new MessageNodeDto(1L, "TestType", "v1");
        ReactionNodeDto reactionNode = new ReactionNodeDto(2L, "TestComponent", 5);

        TriggerEdgeDto edge1 = new TriggerEdgeDto(1L, NodeDtoType.MESSAGE, 2L, 5);
        TriggerEdgeDto edge2 = new TriggerEdgeDto(1L, NodeDtoType.MESSAGE, 2L, 6); // different median

        GraphDto graphDto1 = new GraphDto(List.of(messageNode, reactionNode), List.of(edge1));
        GraphDto graphDto2 = new GraphDto(List.of(messageNode, reactionNode), List.of(edge2));

        String fingerprint1 = calculator.calculate(graphDto1);
        String fingerprint2 = calculator.calculate(graphDto2);

        assertThat(fingerprint1).isNotEqualTo(fingerprint2);
    }

    @Test
    void shouldReturnDifferentFingerprintForDifferentMedianOnTheReactionNode() {
        MessageNodeDto messageNode = new MessageNodeDto(1L, "TestType", "v1");
        TriggerEdgeDto edge = new TriggerEdgeDto(1L, NodeDtoType.MESSAGE, 2L, 5);

        GraphDto graphDto1 = new GraphDto(
                List.of(messageNode, new ReactionNodeDto(2L, "TestComponent", 5)), List.of(edge));
        GraphDto graphDto2 = new GraphDto(
                List.of(messageNode, new ReactionNodeDto(2L, "TestComponent", 6)), List.of(edge));

        assertThat(calculator.calculate(graphDto1)).isNotEqualTo(calculator.calculate(graphDto2));
    }

    @Test
    void shouldReturnValidFingerprintForEmptyGraph() {
        GraphDto emptyGraph = new GraphDto(List.of(), List.of());

        String fingerprint = calculator.calculate(emptyGraph);

        assertThat(fingerprint)
                .isNotNull()
                .hasSize(64);
    }

    private GraphDto createSampleGraph() {
        MessageNodeDto messageNode = new MessageNodeDto(1L, "TestType", "v1");
        ReactionNodeDto reactionNode = new ReactionNodeDto(2L, "TestComponent", 5);
        TriggerEdgeDto triggerEdge = new TriggerEdgeDto(1L, NodeDtoType.MESSAGE, 2L, 5);
        return new GraphDto(List.of(messageNode, reactionNode), List.of(triggerEdge));
    }

    /**
     * The value itself, over a graph that will not change - so that a change to how a fingerprint is computed
     * cannot pass unnoticed.
     * <p>
     * It matters because the fingerprint is <b>published</b>: it is the entity tag of every graph resource and
     * of every entry in the replication indexes, and a consumer stores it to decide whether to fetch again.
     * Changing how it is computed invalidates every stored tag - which is allowed, and has to be deliberate.
     */
    @Test
    void calculate_ofAFixedGraph_isThisValue() {
        GraphDto graph = new GraphDto(
                List.of(new MessageNodeDto(1L, "OrdersPaymentAcceptedEvent", null),
                        new ReactionNodeDto(2L, "orders-intake", 5)),
                List.of(new TriggerEdgeDto(1L, NodeDtoType.MESSAGE, 2L, 5)));

        assertThat(calculator.calculate(graph))
                .describedAs("if this changed on purpose, every entity tag a consumer stored is invalidated")
                .isEqualTo("07c9c6171566fc4b3be923a72c7fa0cc9f8411c2106c98cecbb490427f15b525");
    }

    // --- The API v2 -----------------------------------------------------------------------------------------

    @Test
    void v2_theSameGraphInAnotherOrder_hasTheSameFingerprint() {
        GraphV2Dto graph = GraphV2DtoMapper.map(GraphV2TestGraph.graph());
        GraphV2Dto reversed = new GraphV2Dto(graph.nodes().reversed(), graph.edges().reversed());

        assertThat(calculator.calculate(reversed)).isEqualTo(calculator.calculate(graph)).hasSize(64);
    }

    /** Every field of a node is fingerprinted, so that e.g. a reaction changing its status moves the entity tag. */
    @Test
    void v2_aReactionWithAnotherStatus_hasAnotherFingerprint() {
        GraphV2Dto graph = GraphV2DtoMapper.map(GraphV2TestGraph.graph());
        List<NodeV2Dto> nodes = graph.nodes().stream()
                .map(node -> node instanceof ReactionNodeV2Dto reaction && reaction.getId().equals("R11")
                        ? reaction.toBuilder().status("SUPERSEDED").build() : node)
                .toList();

        assertThat(calculator.calculate(new GraphV2Dto(nodes, graph.edges())))
                .isNotEqualTo(calculator.calculate(graph));
    }

    /** What the service derives for a reaction day by day moves the entity tag as well. */
    @Test
    void v2_aReactionWithAnotherLastDayOrAnotherModelVersion_hasAnotherFingerprint() {
        GraphV2Dto graph = GraphV2DtoMapper.map(GraphV2TestGraph.graph());

        assertThat(calculator.calculate(withReaction(graph, "R11",
                reaction -> reaction.toBuilder().lastObserved(LocalDate.of(2026, 11, 30)).build())))
                .isNotEqualTo(calculator.calculate(graph));
        assertThat(calculator.calculate(withReaction(graph, "R11",
                reaction -> reaction.toBuilder().reactionModelVersion(2).build())))
                .isNotEqualTo(calculator.calculate(graph));
    }

    private static GraphV2Dto withReaction(GraphV2Dto graph, String id,
                                           UnaryOperator<ReactionNodeV2Dto> change) {
        List<NodeV2Dto> nodes = graph.nodes().stream()
                .map(node -> node instanceof ReactionNodeV2Dto reaction && reaction.getId().equals(id)
                        ? change.apply(reaction) : node)
                .toList();
        return new GraphV2Dto(nodes, graph.edges());
    }

    @Test
    void v2_aGraphWithAnotherEdge_hasAnotherFingerprint() {
        GraphV2Dto graph = GraphV2DtoMapper.map(GraphV2TestGraph.graph());
        List<EdgeV2Dto> edges = new java.util.ArrayList<>(graph.edges());
        edges.add(new EdgeV2Dto(EdgeV2Dto.PREDECESSOR, "R11", "R13"));

        assertThat(calculator.calculate(new GraphV2Dto(graph.nodes(), edges)))
                .isNotEqualTo(calculator.calculate(graph));
    }
}
