package ch.admin.bit.jeap.reaction.observer.domain;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;

import java.util.Set;

class GraphExtractorTest {

    private final GraphExtractor extractor = new GraphExtractor();
    // [M1] --trigger1--> [R1] --action1--> [M2] --unrelatedTrigger--> [R2]
    private final Message message1 = Message.builder()
            .id(1L)
            .messageType("TypeA")
            .variant("v1")
            .semantic(SemanticType.EVENT)
            .build();

    private final Message message2 = Message.builder()
            .id(2L)
            .messageType("TypeB")
            .variant("v1")
            .semantic(SemanticType.COMMAND)
            .build();

    private final Reaction reaction1 = Reaction.builder()
            .id(100L)
            .component("ComponentX")
            .system("SystemA")
            .build();

    private final Reaction reaction2 = Reaction.builder()
            .id(200L)
            .component("ComponentY")
            .system("SystemB")
            .build();

    private final Trigger trigger1 = Trigger.builder()
            .source(message1)
            .target(reaction1)
            .median(5)
            .build();

    private final Action action1 = Action.builder()
            .source(reaction1)
            .target(message2)
            .build();

    private final Trigger unrelatedTrigger = Trigger.builder()
            .source(message2)
            .target(reaction2)
            .median(3)
            .build();

    private final Graph fullGraph = new Graph(
            List.of(message1, message2, reaction1, reaction2),
            List.of(trigger1, action1, unrelatedTrigger)
    );

    @Test
    void messageGraphsIncludeAllTopicsWithoutMergingThem() {
        Message a = Message.builder().id(101).messageType("Shared").variant("v1").semantic(SemanticType.EVENT).topic("a").build();
        Message b = Message.builder().id(102).messageType("Shared").variant("v1").semantic(SemanticType.EVENT).topic("b").build();
        Reaction ra = Reaction.builder().id(201).component("a").build();
        Reaction rb = Reaction.builder().id(202).component("b").build();
        Graph graph = new Graph(List.of(a, b, ra, rb), List.of(
                Trigger.builder().source(a).target(ra).build(), Trigger.builder().source(b).target(rb).build()));

        Graph single = extractor.getMessageRelatedGraph(graph, "Shared", "v1");
        assertThat(single.nodes()).containsExactlyInAnyOrderElementsOf(graph.nodes());
        assertThat(single.edges()).containsExactlyInAnyOrderElementsOf(graph.edges());
        assertSameGraph(single, extractor.getMessageRelatedGraphs(graph).get(new GraphExtractor.MessageKey("Shared", "v1")), "all topics");
        assertThat(extractor.getInterfaceRelatedGraph(graph, 101).nodes()).containsExactlyInAnyOrder(a, ra);
        assertThat(extractor.getInterfaceRelatedGraph(graph, 102).nodes()).containsExactlyInAnyOrder(b, rb);
    }

    @Test
    void testGetSystemRelatedGraph() {
        Graph result = extractor.getSystemRelatedGraph(fullGraph, "SYSTEMA");

        assertEquals(3, result.nodes().size(), "Should contain 1 reaction and 2 messages");
        assertTrue(result.nodes().contains(reaction1));
        assertTrue(result.nodes().contains(message1));
        assertTrue(result.nodes().contains(message2));

        assertEquals(2, result.edges().size(), "Should contain 2 edges (trigger1 and action1)");
        assertTrue(result.edges().contains(trigger1));
        assertTrue(result.edges().contains(action1));

        assertFalse(result.nodes().contains(reaction2));
        assertFalse(result.edges().contains(unrelatedTrigger));
    }

    @Test
    void testGetComponentRelatedGraph() {
        Graph result = extractor.getComponentRelatedGraph(fullGraph, "ComponentX");

        assertEquals(3, result.nodes().size(), "Should contain 1 reaction and 2 messages");
        assertTrue(result.nodes().contains(reaction1));
        assertTrue(result.nodes().contains(message1));
        assertTrue(result.nodes().contains(message2));

        assertEquals(2, result.edges().size());
        assertTrue(result.edges().contains(trigger1));
        assertTrue(result.edges().contains(action1));
    }

    @Test
    void testGetMessageRelatedGraph() {
        Graph result = extractor.getMessageRelatedGraph(fullGraph, "TypeA", "v1");

        assertEquals(3, result.nodes().size(), "Should contain message1 , message2 and reaction1");
        assertTrue(result.nodes().contains(message1));
        assertTrue(result.nodes().contains(message2));
        assertTrue(result.nodes().contains(reaction1));

        assertEquals(2, result.edges().size());
        assertTrue(result.edges().contains(trigger1));
        assertTrue(result.edges().contains(action1));
    }

    @Test
    void testGetMessageRelatedGraph_followUpFromMessage2() {
        Graph result = extractor.getMessageRelatedGraph(fullGraph, "TypeB", "v1");

        // Expected: message2, reaction1, message1, reaction2
        assertEquals(4, result.nodes().size(), "Should contain message2, reaction1, message1, and reaction2");
        assertTrue(result.nodes().contains(message2));
        assertTrue(result.nodes().contains(reaction1));
        assertTrue(result.nodes().contains(message1));

        assertTrue(result.nodes().contains(reaction2));

        assertEquals(3, result.edges().size(), "Should contain action1, trigger1, and unrelatedTrigger");
        assertTrue(result.edges().contains(action1));
        assertTrue(result.edges().contains(trigger1));
        assertTrue(result.edges().contains(unrelatedTrigger));
    }

    @Test
    void testGetSystemRelatedGraph_emptyResult() {
        Graph result = extractor.getSystemRelatedGraph(fullGraph, "NonExistentSystem");

        assertTrue(result.nodes().isEmpty(), "Should return empty graph");
        assertTrue(result.edges().isEmpty());
    }

    @Test
    void testGetMessageRelatedGraph_emptyResult() {
        Graph result = extractor.getMessageRelatedGraph(fullGraph, "UnknownType", "vX");

        assertTrue(result.nodes().isEmpty(), "Should return empty graph");
        assertTrue(result.edges().isEmpty());
    }

    @Test
    void testGetMessageRelatedGraph_withNullVariant() {
        // Message with null variant
        Message messageWithNullVariant = Message.builder()
                .id(3L)
                .messageType("TypeC")
                .variant(null)
                .semantic(SemanticType.EVENT)
                .build();

        Reaction reaction = Reaction.builder()
                .id(300L)
                .component("ComponentZ")
                .system("SystemC")
                .build();

        Trigger trigger = Trigger.builder()
                .source(messageWithNullVariant)
                .target(reaction)
                .median(2)
                .build();

        Graph graph = new Graph(
                List.of(messageWithNullVariant, reaction),
                List.of(trigger)
        );

        Graph result = extractor.getMessageRelatedGraph(graph, "TypeC", null);

        assertEquals(2, result.nodes().size(), "Should contain message and reaction");
        assertTrue(result.nodes().contains(messageWithNullVariant));
        assertTrue(result.nodes().contains(reaction));

        assertEquals(1, result.edges().size());
        assertTrue(result.edges().contains(trigger));
    }

    @Test
    void testGetSystemRelatedGraph_withNullSystemReaction() {
        Reaction reactionWithNullSystem = Reaction.builder()
                .id(300L)
                .component("ComponentZ")
                .system(null) // bewusst null
                .build();

        Trigger triggerToNullSystemReaction = Trigger.builder()
                .source(message1)
                .target(reactionWithNullSystem)
                .median(1)
                .build();

        Graph graphWithNullSystem = new Graph(
                List.of(message1, reactionWithNullSystem),
                List.of(triggerToNullSystemReaction)
        );

        // Should return empty graph since no reaction matches the system name
        Graph result = extractor.getSystemRelatedGraph(graphWithNullSystem, "SystemA");

        assertTrue(result.nodes().isEmpty(), "Should return empty graph when system is null");
        assertTrue(result.edges().isEmpty(), "Should return empty edges when system is null");
    }

    // --- The batched forms, which have to answer exactly what the per-name forms answer -------------------

    /**
     * The batched extraction exists to make fingerprinting every subgraph of a landscape affordable, and it is
     * only worth having if it answers the same graphs. These four tests are that equivalence, over every graph
     * this class builds.
     */
    @Test
    void getSystemRelatedGraphs_answersWhatGetSystemRelatedGraphAnswers() {
        Graph graph = fullGraph;

        Map<String, Graph> batched = extractor.getSystemRelatedGraphs(graph);

        assertThat(batched.keySet()).containsExactlyInAnyOrder("systema", "systemb");
        batched.forEach((system, subgraph) -> assertSameGraph(
                extractor.getSystemRelatedGraph(graph, system), subgraph, "system " + system));
    }

    @Test
    void getComponentRelatedGraphs_answersWhatGetComponentRelatedGraphAnswers() {
        Graph graph = fullGraph;

        Map<String, Graph> batched = extractor.getComponentRelatedGraphs(graph);

        assertThat(batched.keySet()).containsExactlyInAnyOrder("ComponentX", "ComponentY");
        batched.forEach((component, subgraph) -> assertSameGraph(
                extractor.getComponentRelatedGraph(graph, component), subgraph, "component " + component));
    }

    @Test
    void getMessageRelatedGraphs_answersWhatGetMessageRelatedGraphAnswers() {
        Graph graph = fullGraph;

        Map<GraphExtractor.MessageKey, Graph> batched = extractor.getMessageRelatedGraphs(graph);

        assertThat(batched).isNotEmpty();
        batched.forEach((key, subgraph) -> assertSameGraph(
                extractor.getMessageRelatedGraph(graph, key.messageType(), key.variant()), subgraph,
                "message " + key));
    }

    /**
     * A dotless i is equal to an i for {@code String.equalsIgnoreCase}, but not once both are lower-cased: the
     * single form has to tell such names apart as the batched form does, or the graph of a system would hold
     * reactions that its entry in the index of the systems and its entity tag do not cover.
     */
    @Test
    void getSystemRelatedGraph_tellsApartTheNamesTheBatchedFormHasTwoKeysFor() {
        Reaction dotted = Reaction.builder().id(902L).component("Component9").system("sistem").build();
        Reaction dotless = Reaction.builder().id(903L).component("Component9").system("sıstem").build();
        Graph graph = new Graph(List.of(message1, dotted, dotless), List.of(
                Trigger.builder().source(message1).target(dotted).build(),
                Trigger.builder().source(message1).target(dotless).build()));

        Map<String, Graph> batched = extractor.getSystemRelatedGraphs(graph);

        assertThat(batched.keySet()).containsExactlyInAnyOrder("sistem", "sıstem");
        assertThat(extractor.getSystemRelatedGraph(graph, "SISTEM").nodes()).contains(dotted).doesNotContain(dotless);
        batched.forEach((system, subgraph) -> assertSameGraph(
                extractor.getSystemRelatedGraph(graph, system), subgraph, "system " + system));
    }

    @Test
    void getSystemRelatedGraphs_keysAreLowerCased_becauseTheSingleFormIgnoresCase() {
        Reaction upperCased = Reaction.builder().id(900L).component("Component9").system("SYSTEMA").build();
        Graph graph = new Graph(List.of(message1, upperCased),
                List.of(Trigger.builder().source(message1).target(upperCased).build()));

        Map<String, Graph> batched = extractor.getSystemRelatedGraphs(graph);

        assertThat(batched.keySet()).containsExactly("systema");
        assertSameGraph(extractor.getSystemRelatedGraph(graph, "SystemA"), batched.get("systema"),
                "a system spelled in upper case");
    }

    @Test
    void getSystemRelatedGraphs_aReactionWithoutASystem_isInNoSubgraph() {
        Reaction withoutSystem = Reaction.builder().id(901L).component("Component9").build();
        Graph graph = new Graph(List.of(message1, withoutSystem),
                List.of(Trigger.builder().source(message1).target(withoutSystem).build()));

        assertThat(extractor.getSystemRelatedGraphs(graph)).isEmpty();
        assertThat(extractor.getComponentRelatedGraphs(graph)).containsOnlyKeys("Component9");
    }

    @Test
    void getRelatedGraphs_ofAnEmptyGraph_areEmpty() {
        Graph empty = new Graph(List.of(), List.of());

        assertThat(extractor.getSystemRelatedGraphs(empty)).isEmpty();
        assertThat(extractor.getComponentRelatedGraphs(empty)).isEmpty();
        assertThat(extractor.getMessageRelatedGraphs(empty)).isEmpty();
    }

    // The reactions of an invented order service and partner service, made up to have interfaces of every kind:
    //   [submitted] --> [checkOrder] --> [checked], [reserveCredit], [nightlyJob]
    //   [reserveCredit] --> [reserve] --> [reserved]
    //   [startOrder] --> [start] --> [submitted]
    private final Message submitted = new Message(11, "OrderSubmitted", null, SemanticType.EVENT);
    private final Message checked = new Message(12, "OrderChecked", null, SemanticType.EVENT);
    private final Message reserved = new Message(13, "CreditReserved", null, SemanticType.EVENT);
    private final HttpOperation reserveCredit = new HttpOperation(14, "partner-service", "POST", "/api/credits");
    private final HttpOperation startOrder = new HttpOperation(15, "order-service", "POST", "/api/orders");
    private final GenericInterface nightlyJob = new GenericInterface(16, "scheduled", "nightly-job");
    private final Reaction checkOrder = Reaction.builder().id(11L).component("order-service").system("shop").build();
    private final Reaction reserve = Reaction.builder().id(12L).component("partner-service").system("shop").build();
    private final Reaction start = Reaction.builder().id(13L).component("order-service").system("shop").build();
    private final Trigger submittedTriggersCheck = Trigger.builder().source(submitted).target(checkOrder).build();
    private final Action checkSendsChecked = Action.builder().source(checkOrder).target(checked).build();
    private final Action checkCallsReserve = Action.builder().source(checkOrder).target(reserveCredit).build();
    private final Action checkStartsJob = Action.builder().source(checkOrder).target(nightlyJob).build();
    private final Trigger callTriggersReserve = Trigger.builder().source(reserveCredit).target(reserve).build();
    private final Action reserveSendsReserved = Action.builder().source(reserve).target(reserved).build();
    private final Trigger startTriggersStart = Trigger.builder().source(startOrder).target(start).build();
    private final Action startSendsSubmitted = Action.builder().source(start).target(submitted).build();
    private final Graph mixedGraph = new Graph(
            List.of(submitted, checked, reserved, reserveCredit, startOrder, nightlyJob, checkOrder, reserve, start),
            List.of(submittedTriggersCheck, checkSendsChecked, checkCallsReserve, checkStartsJob,
                    callTriggersReserve, reserveSendsReserved, startTriggersStart, startSendsSubmitted));

    /**
     * The reactions in the order of the graph, then the interfaces in the order of the edges of the graph: the
     * same on every instance of the service, which the order of a set of the nodes would not be.
     */
    @Test
    void theGraphsOfASystemAndOfAComponent_haveTheirNodesInTheOrderOfTheGraph() {
        assertThat(extractor.getSystemRelatedGraph(mixedGraph, "shop").nodes()).containsExactly(
                checkOrder, reserve, start, submitted, checked, reserveCredit, nightlyJob, reserved, startOrder);
        assertThat(extractor.getSystemRelatedGraphs(mixedGraph).get("shop").nodes()).containsExactly(
                checkOrder, reserve, start, submitted, checked, reserveCredit, nightlyJob, reserved, startOrder);
        assertThat(extractor.getComponentRelatedGraph(mixedGraph, "order-service").nodes()).containsExactly(
                checkOrder, start, submitted, checked, reserveCredit, nightlyJob, startOrder);
        assertThat(extractor.getComponentRelatedGraphs(mixedGraph).get("order-service").nodes()).containsExactly(
                checkOrder, start, submitted, checked, reserveCredit, nightlyJob, startOrder);
    }

    /** The message, the reactions it triggers and those that send it, then the other messages of these reactions. */
    @Test
    void theGraphOfAMessage_hasItsNodesInTheOrderTheyAreFoundIn() {
        Message paid = new Message(31, "OrderPaid", null, SemanticType.EVENT);
        Message shipped = new Message(32, "OrderShipped", null, SemanticType.EVENT);
        Message billed = new Message(33, "OrderBilled", null, SemanticType.EVENT);
        Message archived = new Message(34, "OrderArchived", null, SemanticType.COMMAND);
        Reaction ship = Reaction.builder().id(41L).component("shipping").system("shop").build();
        Reaction bill = Reaction.builder().id(42L).component("billing").system("shop").build();
        Reaction pay = Reaction.builder().id(43L).component("payment").system("shop").build();
        Graph graph = new Graph(
                List.of(archived, billed, shipped, paid, pay, bill, ship),
                List.of(Trigger.builder().source(paid).target(ship).build(),
                        Action.builder().source(ship).target(shipped).build(),
                        Action.builder().source(ship).target(archived).build(),
                        Trigger.builder().source(paid).target(bill).build(),
                        Action.builder().source(bill).target(billed).build(),
                        Action.builder().source(pay).target(paid).build()));

        assertThat(extractor.getMessageRelatedGraph(graph, "OrderPaid", null).nodes()).containsExactly(
                paid, ship, bill, pay, shipped, archived, billed);
    }

    @Test
    void getInterfaceRelatedGraph_ofAnHttpOperation_hasEveryReactionOfItWhole_andNoneOfItsNeighbours() {
        Graph graph = extractor.getInterfaceRelatedGraph(mixedGraph, reserveCredit.id());

        // The reaction calling the operation with its trigger and all its actions, of every kind of interface,
        // and the reaction the operation triggers - but not the reaction that only sends the neighbour [submitted]
        assertThat(graph.nodes()).containsExactlyInAnyOrder(
                reserveCredit, checkOrder, submitted, checked, nightlyJob, reserve, reserved);
        assertThat(graph.edges()).containsExactlyInAnyOrder(submittedTriggersCheck, checkSendsChecked,
                checkCallsReserve, checkStartsJob, callTriggersReserve, reserveSendsReserved);
    }

    @Test
    void getInterfaceRelatedGraph_ofAMessage_hasItsReactionsWholeWithTheirOtherKindsOfInterfaces() {
        Graph graph = extractor.getInterfaceRelatedGraph(mixedGraph, submitted.id());

        // The reaction sending the message is triggered by an HTTP operation, the one it triggers calls one
        assertThat(graph.nodes()).containsExactlyInAnyOrder(
                submitted, start, startOrder, checkOrder, checked, reserveCredit, nightlyJob);
        assertThat(graph.edges()).containsExactlyInAnyOrder(startTriggersStart, startSendsSubmitted,
                submittedTriggersCheck, checkSendsChecked, checkCallsReserve, checkStartsJob);
    }

    @Test
    void getInterfaceRelatedGraph_ofAnIdThatIsNoInterface_isEmpty() {
        // 11 is the id of an interface and of a reaction, 99 of none, and 13 the id of a reaction as well
        assertThat(extractor.getInterfaceRelatedGraph(mixedGraph, 99).nodes()).isEmpty();
        assertThat(extractor.getInterfaceRelatedGraph(mixedGraph, 11).nodes()).contains(submitted);
        assertThat(extractor.getInterfaceRelatedGraph(mixedGraph, 13).nodes()).contains(reserved).doesNotContain(start);
    }

    @Test
    void getInterfaceRelatedGraphs_answersWhatGetInterfaceRelatedGraphAnswers() {
        Map<Long, Graph> batched = extractor.getInterfaceRelatedGraphs(mixedGraph);

        assertThat(batched).containsOnlyKeys(11L, 12L, 13L, 14L, 15L, 16L);
        batched.forEach((id, subgraph) -> {
            assertSameGraph(extractor.getInterfaceRelatedGraph(mixedGraph, id), subgraph, "interface " + id);
            assertEdgesAreWiredToNodes(subgraph);
        });
    }

    @Test
    void getInterfaceRelatedGraphs_ofAGraphOfMessages_areTheMessageRelatedGraphs() {
        Map<Long, Graph> byInterface = extractor.getInterfaceRelatedGraphs(fullGraph);

        assertSameGraph(extractor.getMessageRelatedGraph(fullGraph, "TypeA", "v1"), byInterface.get(1L), "TypeA");
        assertSameGraph(extractor.getMessageRelatedGraph(fullGraph, "TypeB", "v1"), byInterface.get(2L), "TypeB");
    }

    @Test
    void everySubgraph_keepsItsEdgesWiredToItsNodes() {
        // The extractor matches an edge to its node by value, so a node rebuilt with one field changed - a
        // median applied to a finished graph, say - would leave every subgraph with its nodes and no edges.
        Reaction counted = Reaction.builder()
                .id(300L).component("ComponentZ").system("SystemC").median(9252).build();
        Message trigger = Message.builder()
                .id(3L).messageType("TypeC").variant("v1").semantic(SemanticType.EVENT).build();
        Graph graph = new Graph(
                List.of(message1, message2, reaction1, reaction2, counted, trigger),
                List.of(trigger1, action1, unrelatedTrigger,
                        Trigger.builder().source(trigger).target(counted).median(9252).build()));

        assertEdgesAreWiredToNodes(graph);
        extractor.getSystemRelatedGraphs(graph).values().forEach(GraphExtractorTest::assertEdgesAreWiredToNodes);
        extractor.getComponentRelatedGraphs(graph).values().forEach(GraphExtractorTest::assertEdgesAreWiredToNodes);
        extractor.getMessageRelatedGraphs(graph).values().forEach(GraphExtractorTest::assertEdgesAreWiredToNodes);

        // And the subgraph of the counted reaction really has its edge, rather than passing the assertion by
        // having none at all
        assertThat(extractor.getSystemRelatedGraph(graph, "SystemC").edges()).hasSize(1);
    }

    // An upgraded component: its reactions as model version 1 reported them, and as model version 2 does
    //   [orderSubmitted] --> (earlier) --> [orderConfirmed]
    //   [orderSubmitted] --> (later)   --> [orderConfirmed], [paymentCall]         later --predecessor--> earlier
    //   (sendsA1) --> [a1]      (sendsA2) --> [a2]
    //   [restRequest] --> (restTriggered) --> [a1], [a2]      restTriggered --predecessor--> sendsA1, sendsA2
    // and a predecessor stored with another system than its successor:
    //   [restRequest] --> (laterOfBilling) --> [a3]           laterOfBilling --predecessor--> sendsA3OfArchive
    private final Message orderSubmitted = new Message(21, "OrderSubmitted", null, SemanticType.EVENT);
    private final Message orderConfirmed = new Message(22, "OrderConfirmed", null, SemanticType.EVENT);
    private final HttpOperation paymentCall = new HttpOperation(23, "payment-service", "POST", "/api/payments");
    private final Message a1 = new Message(24, "A1", null, SemanticType.EVENT);
    private final Message a2 = new Message(25, "A2", null, SemanticType.EVENT);
    private final Message a3 = new Message(26, "A3", null, SemanticType.EVENT);
    private final HttpOperation restRequest = new HttpOperation(27, "order-service", "POST", "/api/orders");
    private final Reaction earlier = upgradedReaction(21, "order-service", "shop").status(ReactionStatus.SUPERSEDED)
            .build();
    private final Reaction later = upgradedReaction(22, "order-service", "shop").build();
    private final Reaction sendsA1 = upgradedReaction(23, "order-service", "shop").build();
    private final Reaction sendsA2 = upgradedReaction(24, "order-service", "shop").build();
    private final Reaction restTriggered = upgradedReaction(25, "order-service", "shop").build();
    private final Reaction sendsA3OfArchive = upgradedReaction(26, "billing-service", "archive").build();
    private final Reaction laterOfBilling = upgradedReaction(27, "billing-service", "billing").build();
    private final Predecessor laterToEarlier = new Predecessor(later, earlier);
    private final Predecessor restTriggeredToSendsA1 = new Predecessor(restTriggered, sendsA1);
    private final Predecessor restTriggeredToSendsA2 = new Predecessor(restTriggered, sendsA2);
    private final Predecessor acrossSystems = new Predecessor(laterOfBilling, sendsA3OfArchive);
    private final Graph upgradedGraph = new Graph(
            List.of(orderSubmitted, orderConfirmed, paymentCall, a1, a2, a3, restRequest, earlier, later, sendsA1,
                    sendsA2, restTriggered, sendsA3OfArchive, laterOfBilling),
            List.of(new Trigger(orderSubmitted, earlier, null), new Action(earlier, orderConfirmed),
                    new Trigger(orderSubmitted, later, null), new Action(later, orderConfirmed),
                    new Action(later, paymentCall),
                    new Action(sendsA1, a1), new Action(sendsA2, a2),
                    new Trigger(restRequest, restTriggered, null), new Action(restTriggered, a1),
                    new Action(restTriggered, a2),
                    new Action(sendsA3OfArchive, a3),
                    new Trigger(restRequest, laterOfBilling, null), new Action(laterOfBilling, a3),
                    laterToEarlier, restTriggeredToSendsA1, restTriggeredToSendsA2, acrossSystems));

    private static Reaction.ReactionBuilder upgradedReaction(long id, String component, String system) {
        return Reaction.builder().id(id).component(component).system(system);
    }

    @Test
    void getComponentRelatedGraph_hasEveryEdgeBetweenTheReactionsOfTheComponent() {
        Graph graph = extractor.getComponentRelatedGraph(upgradedGraph, "order-service");

        assertThat(reactionsOf(graph)).containsExactlyInAnyOrder(earlier, later, sendsA1, sendsA2, restTriggered);
        assertThat(predecessorsOf(graph)).containsExactlyInAnyOrder(
                laterToEarlier, restTriggeredToSendsA1, restTriggeredToSendsA2);
        assertEdgesAreWiredToNodes(graph);
    }

    @Test
    void getSystemRelatedGraph_hasTheEdgesBetweenItsReactions_andNoneToAReactionOfAnotherSystem() {
        assertThat(predecessorsOf(extractor.getSystemRelatedGraph(upgradedGraph, "shop"))).containsExactlyInAnyOrder(
                laterToEarlier, restTriggeredToSendsA1, restTriggeredToSendsA2);

        // The view does not pull in the reaction at the other end, so the edge is in neither of the two views
        Graph billing = extractor.getSystemRelatedGraph(upgradedGraph, "billing");
        assertThat(reactionsOf(billing)).containsExactly(laterOfBilling);
        assertThat(predecessorsOf(billing)).isEmpty();
        Graph archive = extractor.getSystemRelatedGraph(upgradedGraph, "archive");
        assertThat(reactionsOf(archive)).containsExactly(sendsA3OfArchive);
        assertThat(predecessorsOf(archive)).isEmpty();
    }

    @Test
    void getInterfaceRelatedGraph_ofAnInterfaceBothReactionsHave_hasBothAndTheEdgeBetweenThem() {
        for (Message sharedInterface : List.of(orderSubmitted, orderConfirmed)) {
            Graph graph = extractor.getInterfaceRelatedGraph(upgradedGraph, sharedInterface.id());

            assertThat(reactionsOf(graph)).containsExactlyInAnyOrder(earlier, later);
            assertThat(predecessorsOf(graph)).containsExactly(laterToEarlier);
            assertEdgesAreWiredToNodes(graph);
        }
    }

    @Test
    void getInterfaceRelatedGraph_ofAnInterfaceOnlyTheSuccessorHas_hasTheSuccessorAlone_withoutTheEdge() {
        Graph ofTheHttpAction = extractor.getInterfaceRelatedGraph(upgradedGraph, paymentCall.id());
        assertThat(reactionsOf(ofTheHttpAction)).containsExactly(later);
        assertThat(predecessorsOf(ofTheHttpAction)).isEmpty();

        Graph ofTheHttpTrigger = extractor.getInterfaceRelatedGraph(upgradedGraph, restRequest.id());
        assertThat(reactionsOf(ofTheHttpTrigger)).containsExactlyInAnyOrder(restTriggered, laterOfBilling);
        assertThat(predecessorsOf(ofTheHttpTrigger)).isEmpty();
    }

    @Test
    void getInterfaceRelatedGraph_ofAnActionOfASuccessorWithSeveralPredecessors_hasTheEdgeToItsOwnPredecessorOnly() {
        Graph ofA1 = extractor.getInterfaceRelatedGraph(upgradedGraph, a1.id());
        assertThat(reactionsOf(ofA1)).containsExactlyInAnyOrder(sendsA1, restTriggered);
        assertThat(predecessorsOf(ofA1)).containsExactly(restTriggeredToSendsA1);

        Graph ofA2 = extractor.getInterfaceRelatedGraph(upgradedGraph, a2.id());
        assertThat(reactionsOf(ofA2)).containsExactlyInAnyOrder(sendsA2, restTriggered);
        assertThat(predecessorsOf(ofA2)).containsExactly(restTriggeredToSendsA2);
    }

    @Test
    void theSubgraphsOfEveryKindInOnePass_answerWhatTheSingleFormsAnswer_alsoWithEdgesBetweenReactions() {
        Map<String, Graph> bySystem = extractor.getSystemRelatedGraphs(upgradedGraph);
        assertThat(bySystem).containsOnlyKeys("shop", "billing", "archive");
        bySystem.forEach((system, subgraph) -> assertSameGraph(
                extractor.getSystemRelatedGraph(upgradedGraph, system), subgraph, "system " + system));

        Map<String, Graph> byComponent = extractor.getComponentRelatedGraphs(upgradedGraph);
        assertThat(byComponent).containsOnlyKeys("order-service", "billing-service");
        byComponent.forEach((component, subgraph) -> assertSameGraph(
                extractor.getComponentRelatedGraph(upgradedGraph, component), subgraph, "component " + component));
        // Within a component, an edge does not depend on the system of its reactions
        assertThat(predecessorsOf(byComponent.get("billing-service"))).containsExactly(acrossSystems);

        Map<Long, Graph> byInterface = extractor.getInterfaceRelatedGraphs(upgradedGraph);
        assertThat(byInterface).containsOnlyKeys(21L, 22L, 23L, 24L, 25L, 26L, 27L);
        byInterface.forEach((id, subgraph) -> {
            assertSameGraph(extractor.getInterfaceRelatedGraph(upgradedGraph, id), subgraph, "interface " + id);
            assertEdgesAreWiredToNodes(subgraph);
        });
    }

    private static List<Reaction> reactionsOf(Graph graph) {
        return graph.nodes().stream().filter(Reaction.class::isInstance).map(Reaction.class::cast).toList();
    }

    private static List<Predecessor> predecessorsOf(Graph graph) {
        return graph.edges().stream().filter(Predecessor.class::isInstance).map(Predecessor.class::cast).toList();
    }

    private static void assertEdgesAreWiredToNodes(Graph graph) {
        Set<Node> nodes = Set.copyOf(graph.nodes());
        assertThat(graph.edges()).allSatisfy(edge -> {
            if (edge instanceof Trigger triggerEdge) {
                assertThat(nodes).contains(triggerEdge.source(), triggerEdge.target());
            } else if (edge instanceof Action actionEdge) {
                assertThat(nodes).contains(actionEdge.source(), actionEdge.target());
            } else if (edge instanceof Predecessor predecessorEdge) {
                assertThat(nodes).contains(predecessorEdge.source(), predecessorEdge.target());
            }
        });
    }

    /** Nodes and edges as sets: the order of a subgraph has tests of its own. */
    private static void assertSameGraph(Graph expected, Graph actual, String what) {
        assertThat(Set.copyOf(actual.nodes()))
                .describedAs("nodes of " + what)
                .isEqualTo(Set.copyOf(expected.nodes()));
        assertThat(Set.copyOf(actual.edges()))
                .describedAs("edges of " + what)
                .isEqualTo(Set.copyOf(expected.edges()));
    }
}
