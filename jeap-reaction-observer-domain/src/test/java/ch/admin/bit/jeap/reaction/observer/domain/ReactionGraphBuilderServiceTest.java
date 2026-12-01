package ch.admin.bit.jeap.reaction.observer.domain;

import ch.admin.bit.jeap.reaction.observer.domain.models.ReactionStatistics;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredInterface;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredObservation;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredReaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReactionGraphBuilderServiceTest {

    private static final LocalDate FROM_DATE = LocalDate.of(2026, 11, 1);
    private static final LocalDate DAY_10 = FROM_DATE.plusDays(10);
    private static final LocalDate DAY_11 = FROM_DATE.plusDays(11);

    private static final Message SUBMITTED_NODE = new Message(11, "event", "OrderSubmitted", "OrderSubmitted", null,
            SemanticType.EVENT);
    private static final Message CONFIRMED_NODE = new Message(12, "event", "OrderConfirmed/eu", "OrderConfirmed",
            "eu", SemanticType.EVENT);
    private static final HttpOperation PAYMENT_CALL_NODE = new HttpOperation(13, "http_request",
            "payment-service POST /api/payments", "payment-service", "POST", "/api/payments");

    private static final RegisteredObservation SUBMITTED = observation("event:OrderSubmitted", SUBMITTED_NODE);
    private static final RegisteredObservation CONFIRMED = observation("event:OrderConfirmed", CONFIRMED_NODE);
    private static final RegisteredObservation PAYMENT_CALL =
            observation("http_request:payment-service POST /api/payments", PAYMENT_CALL_NODE);

    @Mock
    private ReactionRepository reactionRepository;

    @Mock
    private ObservedReactionsAggregatedRepository statisticsRepository;

    @Mock
    private ReactionObserverMetrics metrics;

    private ReactionGraphBuilderService graphBuilderService;

    @BeforeEach
    void setUp() {
        // With the factory itself: the nodes of the graph are the ones it creates of the registered interfaces
        graphBuilderService = new ReactionGraphBuilderService(reactionRepository, statisticsRepository,
                new InterfaceNodeFactory(metrics));
    }

    @Test
    void buildGraph_aReactionWithATrigger_hasItsMedianOnTheNodeAndOnTheTriggerEdge() {
        given(Map.of(200L, counted(42, DAY_10, 1)), reaction(200, 1, SUBMITTED));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        Reaction node = Reaction.builder().id(200L).component("comp").system("sys").median(42)
                .lastObserved(DAY_10).reactionModelVersion(1).status(ReactionStatus.ACTIVE).build();
        assertThat(graph.nodes()).containsExactlyInAnyOrder(node, SUBMITTED_NODE);
        // Node and edge hold the same reaction, or the extractor no longer matches one to the other
        assertThat(graph.edges()).containsExactly(new Trigger(SUBMITTED_NODE, node, 42));
    }

    @Test
    void buildGraph_aReactionWithoutATrigger_stillCarriesItsMedianOnTheNode() {
        given(Map.of(200L, counted(9252, DAY_10, 1)), reaction(200, 1, null, CONFIRMED));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        // There is no trigger edge to carry the number, which is the whole point of having it on the node
        assertThat(graph.edges()).noneMatch(Trigger.class::isInstance);
        assertThat(reactionNodes(graph)).extracting(Reaction::median).containsExactly(9252);
    }

    @Test
    void buildGraph_aReactionWithSeveralActions_hasAnEdgeToTheNodeOfEachOfThem() {
        given(Map.of(200L, counted(3, DAY_10, 2)), reaction(200, 2, SUBMITTED, CONFIRMED, PAYMENT_CALL));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        Reaction node = reactionNodes(graph).getFirst();
        assertThat(graph.nodes()).containsExactlyInAnyOrder(node, SUBMITTED_NODE, CONFIRMED_NODE, PAYMENT_CALL_NODE);
        assertThat(graph.edges()).containsExactlyInAnyOrder(
                new Trigger(SUBMITTED_NODE, node, 3),
                new Action(node, CONFIRMED_NODE),
                new Action(node, PAYMENT_CALL_NODE));
    }

    @Test
    void buildGraph_twoActionsOnTheSameInterface_areTwoEdgesAsTheyAreStored() {
        RegisteredObservation confirmedOnAnotherTopic = observation("event:OrderConfirmed&topic=y", CONFIRMED_NODE);
        given(Map.of(200L, counted(3, DAY_10, 1)), reaction(200, 1, SUBMITTED, CONFIRMED, confirmedOnAnotherTopic));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        assertThat(graph.nodes()).filteredOn(Interface.class::isInstance)
                .containsExactlyInAnyOrder(SUBMITTED_NODE, CONFIRMED_NODE);
        assertThat(graph.edges()).filteredOn(Action.class::isInstance).hasSize(2);
    }

    @Test
    void buildGraph_withInterfacesOfEveryKind_hasEachOfThemAsANode() {
        GenericInterface jobNode = new GenericInterface(14, "scheduled", "nightly-job");
        RegisteredObservation job = observation("scheduled:nightly-job", jobNode);
        given(Map.of(200L, counted(3, DAY_10, 2)), reaction(200, 2, PAYMENT_CALL, CONFIRMED, job));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        assertThat(graph.nodes()).filteredOn(Interface.class::isInstance)
                .containsExactlyInAnyOrder(PAYMENT_CALL_NODE, CONFIRMED_NODE, jobNode);
        assertThat(graph.edges()).filteredOn(Trigger.class::isInstance)
                .extracting(edge -> ((Trigger) edge).source())
                .containsExactly(PAYMENT_CALL_NODE);
        assertThat(graph.edges()).filteredOn(Action.class::isInstance).hasSize(2);
    }

    /**
     * The API v2 promises a median for every reaction. The reactions of the graph are therefore those the
     * statistics were read for, not those of a second read that an aggregation run could come between.
     */
    @Test
    void buildGraph_hasTheReactionsReportedWithinThePeriod_alsoWithAMedianOfZero_andNoOther() {
        given(Map.of(200L, counted(42, DAY_10, 1), 201L, onlyCountsOfZero()),
                reaction(200, 1, SUBMITTED),
                reaction(201, 1, SUBMITTED, CONFIRMED),
                // Not reported within the period: hidden, with the interface only it refers to
                reaction(202, 1, PAYMENT_CALL));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        assertThat(reactionNodes(graph)).extracting(Reaction::id).containsExactlyInAnyOrder(200L, 201L);
        assertThat(reactionNodes(graph)).extracting(Reaction::median).containsExactlyInAnyOrder(42, 0);
        assertThat(graph.nodes()).filteredOn(Interface.class::isInstance)
                .containsExactlyInAnyOrder(SUBMITTED_NODE, CONFIRMED_NODE);
        assertThat(graph.edges()).hasSize(3);
        verifyNoMoreInteractions(statisticsRepository);
    }

    @Test
    void buildGraph_withoutReactions_isEmpty() {
        given(Map.of());

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        assertThat(graph.nodes()).isEmpty();
        assertThat(graph.edges()).isEmpty();
    }

    @Test
    void buildGraph_aReactionOnlyReportedWithCountsOfZero_isInTheGraphWithoutALastDay_andActive() {
        // Without a counted day there is no model version of a day: the one of the last identification stands in
        given(Map.of(200L, onlyCountsOfZero(), 201L, counted(5, DAY_11, 2)),
                reaction(200, 2, SUBMITTED, CONFIRMED),
                reaction(201, 2, SUBMITTED, CONFIRMED, PAYMENT_CALL));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        assertThat(reactionNodes(graph)).contains(Reaction.builder().id(200L).component("comp").system("sys")
                .median(0).lastObserved(null).reactionModelVersion(2).status(ReactionStatus.ACTIVE).build());
        assertThat(graph.edges()).noneMatch(Predecessor.class::isInstance);
    }

    @Test
    void buildGraph_presentsTheModelVersionOfTheLastDay_andTheOneOfTheLastIdentificationWhereThatDayHasNone() {
        given(Map.of(
                        // Counted by model version 2 before, and by model version 1 on its last day
                        200L, new ReactionStatistics(3, DAY_11, 2, 1, true),
                        // The last day was aggregated without a model version
                        201L, new ReactionStatistics(3, DAY_11, 1, null, false)),
                reaction(200, 2, SUBMITTED),
                reaction(201, 2, SUBMITTED, CONFIRMED));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        assertThat(reactionNodes(graph)).extracting(Reaction::id, Reaction::reactionModelVersion)
                .containsExactlyInAnyOrder(
                        tuple(200L, 1),
                        tuple(201L, 2));
    }

    @Test
    void buildGraph_connectsAReactionToItsEarlierView_whichStaysActiveWhileObservedOnTheSameDay() {
        given(Map.of(200L, counted(7, DAY_10, 1), 201L, counted(5, DAY_10, 2)),
                reaction(200, 1, SUBMITTED, CONFIRMED),
                reaction(201, 2, SUBMITTED, CONFIRMED, PAYMENT_CALL));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        Reaction earlier = reactionNode(graph, 200);
        Reaction later = reactionNode(graph, 201);
        assertThat(earlier.status()).isEqualTo(ReactionStatus.ACTIVE);
        assertThat(later.status()).isEqualTo(ReactionStatus.ACTIVE);
        assertThat(graph.edges()).filteredOn(Predecessor.class::isInstance)
                .containsExactly(new Predecessor(later, earlier));
    }

    @Test
    void buildGraph_marksTheEarlierViewAsSuperseded_onceItsSuccessorWasObservedOnALaterDay() {
        given(Map.of(200L, counted(7, DAY_10, 1), 201L, counted(5, DAY_11, 2)),
                reaction(200, 1, SUBMITTED, CONFIRMED),
                reaction(201, 2, SUBMITTED, CONFIRMED, PAYMENT_CALL));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        Reaction earlier = reactionNode(graph, 200);
        Reaction later = reactionNode(graph, 201);
        assertThat(earlier).isEqualTo(Reaction.builder().id(200L).component("comp").system("sys").median(7)
                .lastObserved(DAY_10).reactionModelVersion(1).status(ReactionStatus.SUPERSEDED).build());
        assertThat(later.status()).isEqualTo(ReactionStatus.ACTIVE);
        // The edges hold the nodes of the graph, with their status
        assertThat(graph.edges()).contains(
                new Predecessor(later, earlier),
                new Trigger(SUBMITTED_NODE, earlier, 7),
                new Action(earlier, CONFIRMED_NODE));
    }

    /** An interface is a node, and counted where it cannot be parsed, once a reaction of the graph refers to it. */
    @Test
    void buildGraph_createsTheNodesOfTheInterfacesOfTheReactionsInTheGraphOnly() {
        RegisteredObservation unparsableCall =
                observation("http_request:garbage", new RegisteredInterface(18, "http_request", "garbage"));
        RegisteredReaction notReported = reaction(201, 2, SUBMITTED, unparsableCall);
        given(Map.of(200L, counted(7, DAY_10, 1)), reaction(200, 1, SUBMITTED, CONFIRMED), notReported);

        Graph withoutTheCall = graphBuilderService.buildGraph(FROM_DATE);

        assertThat(withoutTheCall.nodes()).extracting(Node::id).containsExactly(200L, 11L, 12L);
        verifyNoInteractions(metrics);

        given(Map.of(200L, counted(7, DAY_10, 1), 201L, counted(5, DAY_11, 2)),
                reaction(200, 1, SUBMITTED, CONFIRMED), notReported);

        Graph withTheCall = graphBuilderService.buildGraph(FROM_DATE);

        assertThat(withTheCall.nodes()).contains(new GenericInterface(18, "http_request", "garbage"));
        verify(metrics).unparsableInterface("http_request");
    }

    /**
     * The order of the nodes decides where two stored interfaces are the same message type and variant: the graph
     * of that message in the API v1 is the one of the first.
     */
    @Test
    void buildGraph_hasItsNodesInTheOrderOfTheirIds_whateverOrderTheReactionsAreReadIn() {
        // Ids that neither come out in their order by chance nor in the order the reactions use them in
        RegisteredObservation first = observation("event:First", new RegisteredInterface(15, "event", "First"));
        RegisteredObservation second = observation("event:Second", new RegisteredInterface(16, "event", "Second"));
        RegisteredObservation third = observation("event:Third", new RegisteredInterface(17, "event", "Third"));
        given(Map.of(200L, counted(7, DAY_10, 1), 201L, counted(5, DAY_10, 1)),
                reaction(201, 1, third, second),
                reaction(200, 1, second, first));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        assertThat(graph.nodes()).extracting(Node::id).containsExactly(200L, 201L, 15L, 16L, 17L);
    }

    /** The lineage hands out its links as a set, whose order differs from one start of the JVM to the next. */
    @Test
    void buildGraph_hasItsPredecessorEdgesInTheOrderOfTheIdsOfTheirEnds() {
        Map<Long, ReactionStatistics> statistics = new HashMap<>();
        List<RegisteredReaction> reactions = new ArrayList<>();
        // Eight reactions with one earlier view each ...
        for (long pair = 0; pair < 8; pair++) {
            RegisteredObservation trigger = observation("event:Trigger" + pair,
                    new RegisteredInterface(20 + pair, "event", "Trigger" + pair));
            long earlier = 300 + 2 * pair;
            long later = earlier + 1;
            reactions.add(reaction(earlier, 1, trigger, CONFIRMED));
            reactions.add(reaction(later, 2, trigger, CONFIRMED, PAYMENT_CALL));
            statistics.put(earlier, counted(7, DAY_10, 1));
            statistics.put(later, counted(5, DAY_10, 2));
        }
        // ... and one with two of them
        reactions.add(reaction(398, 1, SUBMITTED, CONFIRMED));
        reactions.add(reaction(399, 1, SUBMITTED, CONFIRMED));
        reactions.add(reaction(400, 2, SUBMITTED, CONFIRMED, PAYMENT_CALL));
        statistics.put(398L, counted(7, DAY_10, 1));
        statistics.put(399L, counted(7, DAY_10, 1));
        statistics.put(400L, counted(5, DAY_10, 2));
        given(statistics, reactions.toArray(RegisteredReaction[]::new));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        List<Predecessor> predecessorEdges = graph.edges().stream()
                .filter(Predecessor.class::isInstance)
                .map(Predecessor.class::cast)
                .toList();
        assertThat(predecessorEdges).extracting(edge -> edge.source().id(), edge -> edge.target().id())
                .containsExactly(
                        tuple(301L, 300L), tuple(303L, 302L), tuple(305L, 304L), tuple(307L, 306L),
                        tuple(309L, 308L), tuple(311L, 310L), tuple(313L, 312L), tuple(315L, 314L),
                        tuple(400L, 398L), tuple(400L, 399L));
    }

    /** E.g. an emitter other than the library, which reports an HTTP call with model version 1. */
    @Test
    void buildGraph_aReactionThatIsNoSuccessor_isInTheGraphWithTheReactionThatLooksLikeItsEarlierView_unconnected() {
        given(Map.of(200L, counted(7, DAY_10, 1), 201L, counted(5, DAY_11, 1)),
                reaction(200, 1, SUBMITTED, CONFIRMED),
                reaction(201, 1, SUBMITTED, CONFIRMED, PAYMENT_CALL));

        Graph graph = graphBuilderService.buildGraph(FROM_DATE);

        assertThat(reactionNodes(graph)).extracting(Reaction::id, Reaction::status)
                .containsExactlyInAnyOrder(
                        tuple(200L, ReactionStatus.ACTIVE),
                        tuple(201L, ReactionStatus.ACTIVE));
        assertThat(graph.edges()).noneMatch(Predecessor.class::isInstance);
    }

    private void given(Map<Long, ReactionStatistics> statistics, RegisteredReaction... reactions) {
        when(statisticsRepository.getStatisticsPerReaction(FROM_DATE)).thenReturn(statistics);
        when(reactionRepository.findAllRegistered()).thenReturn(List.of(reactions));
    }

    /** The observation of the registered interface the factory creates the given node of. */
    private static RegisteredObservation observation(String observationId, Interface node) {
        return observation(observationId, new RegisteredInterface(node.id(), node.type(), node.fqn()));
    }

    private static RegisteredObservation observation(String observationId, RegisteredInterface observedInterface) {
        return new RegisteredObservation(observationId, observedInterface);
    }

    private static RegisteredReaction reaction(long id, int lastIdentifiedByModelVersion,
                                               RegisteredObservation trigger, RegisteredObservation... actions) {
        return new RegisteredReaction(id, "sys", "comp", lastIdentifiedByModelVersion, trigger, List.of(actions));
    }

    /** Counted on every day up to the given one by the given model version. */
    private static ReactionStatistics counted(int median, LocalDate lastObserved, int modelVersion) {
        return new ReactionStatistics(median, lastObserved, modelVersion, modelVersion, true);
    }

    private static ReactionStatistics onlyCountsOfZero() {
        return new ReactionStatistics(0, null, null, null, false);
    }

    private static List<Reaction> reactionNodes(Graph graph) {
        return graph.nodes().stream()
                .filter(Reaction.class::isInstance)
                .map(Reaction.class::cast)
                .toList();
    }

    private static Reaction reactionNode(Graph graph, long id) {
        return reactionNodes(graph).stream().filter(node -> node.id() == id).findFirst().orElseThrow();
    }
}
