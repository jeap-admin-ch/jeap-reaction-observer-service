package ch.admin.bit.jeap.reaction.observer.web;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Action;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Edge;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Graph;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.HttpOperation;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Message;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Predecessor;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.ReactionStatus;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Trigger;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.SemanticType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The graph of a component that moved to reaction model version 2, for the tests of the API v2: the reaction as
 * model version 1 reported it, superseded by the one with the HTTP call that model version 2 sees as well.
 * <pre>
 *   [OrderSubmitted I21] --> (order-service R21) --> [OrderConfirmed I22]
 *   [OrderSubmitted I21] --> (order-service R22) --> [OrderConfirmed I22], [POST /api/payments I23]
 *   (R22) --predecessor--> (R21)
 * </pre>
 */
public final class UpgradedComponentTestGraph {

    public static final Message SUBMITTED = new Message(21, "OrderSubmitted", null, SemanticType.EVENT);
    public static final Message CONFIRMED = new Message(22, "OrderConfirmed", null, SemanticType.EVENT);
    public static final HttpOperation PAYMENT_CALL =
            new HttpOperation(23, "payment-service", "POST", "/api/payments");

    public static final Reaction EARLIER = earlier().build();
    public static final Reaction LATER = later().build();

    private UpgradedComponentTestGraph() {
    }

    /** The reaction as model version 1 reported it, to be built as it is or with another value. */
    public static Reaction.ReactionBuilder earlier() {
        return Reaction.builder().id(21).component("order-service").system("shop")
                .median(4).lastObserved(LocalDate.of(2026, 11, 10)).reactionModelVersion(1)
                .status(ReactionStatus.SUPERSEDED);
    }

    /** The reaction as model version 2 reports it, to be built as it is or with another value. */
    public static Reaction.ReactionBuilder later() {
        return Reaction.builder().id(22).component("order-service").system("shop")
                .median(6).lastObserved(LocalDate.of(2026, 11, 11)).reactionModelVersion(2)
                .status(ReactionStatus.ACTIVE);
    }

    public static Graph graph() {
        return graph(EARLIER, LATER, true);
    }

    /** The same graph with the two reactions as given, with or without the edge between them. */
    public static Graph graph(Reaction earlier, Reaction later, boolean connected) {
        List<Edge> edges = new ArrayList<>(List.of(
                Trigger.builder().source(SUBMITTED).target(earlier).median(earlier.median()).build(),
                Action.builder().source(earlier).target(CONFIRMED).build(),
                Trigger.builder().source(SUBMITTED).target(later).median(later.median()).build(),
                Action.builder().source(later).target(CONFIRMED).build(),
                Action.builder().source(later).target(PAYMENT_CALL).build()));
        if (connected) {
            edges.add(Predecessor.builder().source(later).target(earlier).build());
        }
        return new Graph(List.of(SUBMITTED, CONFIRMED, PAYMENT_CALL, earlier, later), edges);
    }
}
