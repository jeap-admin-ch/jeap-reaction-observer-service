package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.GraphNavigator;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Action;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Edge;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Graph;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.HttpOperation;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Message;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Node;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Predecessor;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.ReactionStatus;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.SemanticType;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Trigger;

import java.util.List;

/**
 * A small graph for the tests:
 * <pre>
 * R3 (scheduled, no trigger) -> I1 OrderCreatedEvent -> R1 (order-service) -> I2 OrderShippedEvent
 * I2 -> R2 (billing-service, ACTIVE)     -> I3 //payments.example GET /api/pay
 * I2 -> R4 (billing-service, SUPERSEDED) ; R2 has R4 as its predecessor
 * I4 LegacyCommand -> R5 (legacy-service)
 * </pre>
 */
final class TestGraph {

    static final Message I1 = new Message(1, "ch.example.OrderCreatedEvent", null, SemanticType.EVENT);
    static final Message I2 = new Message(2, "ch.example.OrderShippedEvent", "v2", SemanticType.EVENT);
    static final HttpOperation I3 = new HttpOperation(3, "//payments.example", "GET", "/api/pay");
    static final Message I4 = new Message(4, "ch.example.LegacyCommand", null, SemanticType.COMMAND);

    static final Reaction R1 = reaction(11, "order-service", "orders", ReactionStatus.ACTIVE);
    static final Reaction R2 = reaction(12, "billing-service", "billing", ReactionStatus.ACTIVE);
    static final Reaction R3 = reaction(13, "scheduler-service", "orders", ReactionStatus.ACTIVE);
    static final Reaction R4 = reaction(14, "billing-service", "billing", ReactionStatus.SUPERSEDED);
    static final Reaction R5 = reaction(15, "legacy-service", "legacy", ReactionStatus.ACTIVE);

    private TestGraph() {
    }

    static Graph graph() {
        List<Node> nodes = List.of(I1, I2, I3, I4, R1, R2, R3, R4, R5);
        List<Edge> edges = List.of(
                new Action(R3, I1),
                new Trigger(I1, R1, null),
                new Action(R1, I2),
                new Trigger(I2, R2, null),
                new Action(R2, I3),
                new Trigger(I2, R4, null),
                new Predecessor(R2, R4),
                new Trigger(I4, R5, null));
        return new Graph(nodes, edges);
    }

    static GraphNavigator navigator() {
        return GraphNavigator.of(graph());
    }

    private static Reaction reaction(long id, String component, String system, ReactionStatus status) {
        return Reaction.builder().id(id).component(component).system(system).median(10).status(status).build();
    }
}
