package ch.admin.bit.jeap.reaction.observer.domain.lineage;

import ch.admin.bit.jeap.reaction.observer.domain.lineage.Lineage.PredecessorLink;
import ch.admin.bit.jeap.reaction.observer.domain.models.ReactionStatistics;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredInterface;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredObservation;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredReaction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * In the names of the tests and in the comments, {@code E -> {A1, HTTP}} is the reaction of a component to the
 * trigger E with the actions A1 and HTTP, and {@code -> A1} is the action A1 reported without a trigger.
 */
class LineageTest {

    private static final String COMPONENT = "order-service";
    private static final LocalDate DAY_0 = LocalDate.of(2026, 11, 1);

    private static final RegisteredObservation EVENT = observation("event:OrderSubmitted", 1, "event", "OrderSubmitted");
    private static final RegisteredObservation ACTION_1 =
            observation("event:OrderConfirmed&topic=x", 2, "event", "OrderConfirmed");
    private static final RegisteredObservation ACTION_2 = observation("command:ShipOrder", 3, "command", "ShipOrder");
    private static final RegisteredObservation HTTP_CALL =
            observation("http_request:payment-service POST /api/payments", 4, "http_request",
                    "payment-service POST /api/payments");
    private static final RegisteredObservation REST_REQUEST =
            observation("http_request:order-service POST /api/orders", 5, "http_request",
                    "order-service POST /api/orders");

    private final Map<Long, ReactionStatistics> statistics = new LinkedHashMap<>();
    private final Map<Long, RegisteredReaction> reactions = new LinkedHashMap<>();
    private long nextId = 100;

    // ---- which reactions are connected ----

    @Test
    void aReactionWithAnHttpAction_isTheSuccessorOfTheSameReactionWithoutIt() {
        long earlier = given(reaction(EVENT, ACTION_1), counted(10, 1));
        long later = given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(10, 2));

        assertThat(derive().predecessorLinks()).containsExactly(new PredecessorLink(later, earlier));
    }

    @Test
    void aReactionWithHttpActionsOnly_isTheSuccessorOfItsTriggerAlone() {
        long earlier = given(reaction(EVENT), counted(10, 1));
        long later = given(reaction(EVENT, HTTP_CALL), counted(10, 2));

        assertThat(derive().predecessorLinks()).containsExactly(new PredecessorLink(later, earlier));
    }

    @Test
    void aReactionTriggeredByAnHttpRequest_isTheSuccessorOfEachOfItsMessageActionsReportedWithoutATrigger() {
        long firstAction = given(reaction(null, ACTION_1), counted(10, 1));
        long secondAction = given(reaction(null, ACTION_2), counted(10, 1));
        long later = given(reaction(REST_REQUEST, ACTION_1, ACTION_2, HTTP_CALL), counted(10, 2));

        assertThat(derive().predecessorLinks()).containsExactlyInAnyOrder(
                new PredecessorLink(later, firstAction), new PredecessorLink(later, secondAction));
    }

    @Test
    void aReactionTriggeredByAnHttpRequest_isNoSuccessorOfItsMessageActionsReportedTogether() {
        // An earlier model version never reported the two actions as one reaction without a trigger
        given(reaction(null, ACTION_1, ACTION_2), counted(10, 1));
        given(reaction(REST_REQUEST, ACTION_1, ACTION_2), counted(10, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void aReactionOfHttpOnly_hasNothingAnEarlierModelVersionCouldHaveReported() {
        given(reaction(EVENT), counted(10, 1));
        given(reaction(null, ACTION_1), counted(10, 1));
        given(reaction(REST_REQUEST, HTTP_CALL), counted(10, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void aReactionWithoutATrigger_isNeverASuccessor() {
        given(reaction(null, ACTION_1), counted(10, 1));
        given(reaction(null, HTTP_CALL), counted(10, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void aReactionOfMessagesOnly_isNeverASuccessor() {
        given(reaction(EVENT), counted(10, 1));
        given(reaction(EVENT, ACTION_1), counted(10, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void reactionsThatDifferInTheNameOfAnHttpAction_areNotConnected() {
        // E.g. the called service starts to name its operations: both reactions were observed by model version 2,
        // and nothing in the reports says that the two calls are one
        RegisteredObservation callNamedByTheCaller = observation("http_request://gateway.example/payment POST /{*}", 6,
                "http_request", "//gateway.example/payment POST /{*}");
        given(reaction(EVENT, ACTION_1, callNamedByTheCaller), counted(19, 2));
        given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(20, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void reactionsThatDifferInTheHostOfAnHttpAction_areNotConnected() {
        // The target of a call the caller names moves to another host
        RegisteredObservation callToTheOldHost = observation("http_request://old.example POST /{*}", 7,
                "http_request", "//old.example POST /{*}");
        RegisteredObservation callToTheNewHost = observation("http_request://new.example POST /{*}", 8,
                "http_request", "//new.example POST /{*}");
        given(reaction(EVENT, ACTION_1, callToTheOldHost), counted(19, 2));
        given(reaction(EVENT, ACTION_1, callToTheNewHost), counted(20, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void reactionsThatAlsoDifferInWhatElseAnObservationIdCarries_areNotConnected() {
        // The same message on another topic: the same interface, but another observation id
        RegisteredObservation action1OnAnotherTopic =
                new RegisteredObservation("event:OrderConfirmed&topic=y", ACTION_1.observedInterface());
        given(reaction(EVENT, ACTION_1), counted(10, 1));
        given(reaction(EVENT, action1OnAnotherTopic, HTTP_CALL), counted(10, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void reactionsWhoseObservationsShareAnIdButNotTheInterface_areNotConnected() {
        // The emitter replaces characters in an observation id, so two variants of a message type share one id
        RegisteredObservation variantWithColon = observation("event:Order/a_b", 7, "event", "Order/a:b");
        RegisteredObservation variantWithUnderscore = observation("event:Order/a_b", 8, "event", "Order/a_b");
        given(reaction(variantWithColon, ACTION_1), counted(10, 1));
        given(reaction(variantWithUnderscore, ACTION_1, HTTP_CALL), counted(10, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void reactionsOfDifferentComponents_areNotConnected() {
        given(new RegisteredReaction(nextId++, "shop", "another-service", 1, EVENT, List.of(ACTION_1)), counted(10, 1));
        given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(10, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void everyRegisteredReactionWithTheStructureOfTheEarlierView_isAPredecessor() {
        long earlier = given(reaction(EVENT, ACTION_1), counted(10, 1));
        long sameStructure = given(reaction(EVENT, ACTION_1), counted(10, 1));
        long later = given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(10, 2));

        assertThat(derive().predecessorLinks()).containsExactlyInAnyOrder(
                new PredecessorLink(later, earlier), new PredecessorLink(later, sameStructure));
    }

    @Test
    void theTypeOfAnObservation_isComparedIgnoringCase() {
        RegisteredObservation upperCaseEvent = observation("event:OrderSubmitted", 9, "EVENT", "OrderSubmitted");
        RegisteredObservation upperCaseHttpCall = observation("http_request:call", 10, "HTTP_REQUEST", "p GET /call");
        long earlier = given(reaction(upperCaseEvent), counted(10, 1));
        long later = given(reaction(upperCaseEvent, upperCaseHttpCall), counted(10, 2));

        assertThat(derive().predecessorLinks()).containsExactly(new PredecessorLink(later, earlier));
    }

    @Test
    void aReactionWithATypeTheCatalogueDoesNotKnow_takesNoPart() {
        RegisteredObservation unknown = observation("scheduled:nightly-job", 11, "scheduled", "nightly-job");
        // neither as a predecessor ...
        given(reaction(EVENT, unknown), counted(10, 1));
        given(reaction(EVENT, unknown, HTTP_CALL), counted(10, 2));
        // ... nor as a successor
        given(reaction(null, ACTION_1), counted(10, 1));
        given(reaction(REST_REQUEST, ACTION_1, unknown), counted(10, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    // ---- which counts make a predecessor ----

    @Test
    void aReactionCountedByAModelVersionThatSeesMore_isAVariantOfItsOwnAndNoPredecessor() {
        // Counted once by model version 2 within the window, also when model version 1 counted it afterwards
        given(reaction(EVENT, ACTION_1), new ReactionStatistics(1, DAY_0.plusDays(12), 2, 1, true));
        given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(12, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void aReactionWithACountedDayOfUnknownModelVersion_isNoPredecessor() {
        // The day could have been counted by model version 2, which the highest known model version does not show
        given(reaction(EVENT, ACTION_1), new ReactionStatistics(1, DAY_0.plusDays(10), 1, 1, false));
        given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(10, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void aReactionOnlyReportedWithCountsOfZero_takesNoPart() {
        ReactionStatistics onlyCountsOfZero = new ReactionStatistics(0, null, null, null, false);
        // Counts of a day that add up to zero, one of them counted by model version 2: a day with a model
        // version, and still without a count
        ReactionStatistics countsThatAddUpToZero = new ReactionStatistics(0, null, 2, null, false);
        // neither as a predecessor ...
        given(reaction(EVENT, ACTION_1), onlyCountsOfZero);
        given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(10, 2));
        // ... nor as a successor
        given(reaction(null, ACTION_2), counted(10, 1));
        given(reaction(REST_REQUEST, ACTION_2), onlyCountsOfZero);
        given(reaction(REST_REQUEST, ACTION_2, HTTP_CALL), countsThatAddUpToZero);

        Lineage lineage = derive();

        assertThat(lineage.predecessorLinks()).isEmpty();
        assertThat(lineage.supersededReactionIds()).isEmpty();
    }

    @Test
    void aReactionWithoutStatistics_takesNoPart() {
        long earlier = given(reaction(EVENT, ACTION_1), counted(10, 1));
        statistics.remove(earlier);
        given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(11, 2));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    // ---- which counts make a successor ----

    @Test
    void aReactionCountedByAModelVersionAboveTheReleasedOne_isNoSuccessor() {
        // Model version 3 may group observations differently without a new type
        given(reaction(EVENT, ACTION_1), counted(10, 1));
        given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(10, 3));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void aReactionOnlyCountedByAModelVersionThatCannotSeeAllOfIt_isNoSuccessor() {
        // An emitter other than the library reports an HTTP action with model version 1
        given(reaction(EVENT, ACTION_1), counted(10, 1));
        given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(10, 1));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void aReactionWithoutAnyKnownModelVersion_isNoSuccessor() {
        given(reaction(EVENT, ACTION_1), counted(10, 1));
        given(reaction(EVENT, ACTION_1, HTTP_CALL), new ReactionStatistics(1, DAY_0.plusDays(10), null, null, false));

        assertThat(derive().predecessorLinks()).isEmpty();
    }

    @Test
    void aCountedDayOfUnknownModelVersion_doesNotKeepAReactionFromBeingASuccessor() {
        // Counted by model version 2 on day 5 and without a model version on day 7
        long earlier = given(reaction(EVENT, ACTION_1), counted(6, 1));
        long later = given(reaction(EVENT, ACTION_1, HTTP_CALL),
                new ReactionStatistics(1, DAY_0.plusDays(7), 2, null, false));

        Lineage lineage = derive();

        assertThat(lineage.predecessorLinks()).containsExactly(new PredecessorLink(later, earlier));
        assertThat(lineage.supersededReactionIds()).containsExactly(earlier);
    }

    // ---- a model version after the next ----

    @Test
    void withAThirdModelVersion_aReactionIsConnectedToItsEarlierViewsOfEveryModelVersionBelow() {
        ObservationTypeCatalog catalog = new ObservationTypeCatalog(
                Map.of("event", 1, "command", 1, "http_request", 2, "db", 3), 3);
        RegisteredObservation dbAccess = observation("db:orders", 12, "db", "orders");
        long first = given(reaction(EVENT, ACTION_1), counted(10, 1));
        long second = given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(10, 2));
        long third = given(reaction(EVENT, ACTION_1, HTTP_CALL, dbAccess), counted(10, 3));

        Lineage lineage = Lineage.derive(catalog, reactions.values(), statistics);

        // The second reaction was counted by model version 2: an earlier view of the third one, which a model
        // version below 3 reported, and the successor of the first one
        assertThat(lineage.predecessorLinks()).containsExactlyInAnyOrder(
                new PredecessorLink(third, second),
                new PredecessorLink(third, first),
                new PredecessorLink(second, first));
    }

    @Test
    void withAThirdModelVersion_whatCountsForAPredecessorIsTheModelVersionItsStructureWasReportedBelow() {
        ObservationTypeCatalog catalog = new ObservationTypeCatalog(
                Map.of("event", 1, "command", 1, "http_request", 2, "db", 3), 3);
        RegisteredObservation dbAccess = observation("db:orders", 12, "db", "orders");
        // Counted by model version 2: a variant of its own next to the reactions with an HTTP action, and
        // counted by model version 3: the same next to those with a database access
        long first = given(reaction(EVENT, ACTION_1), counted(10, 2));
        long second = given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(10, 3));
        long third = given(reaction(EVENT, ACTION_1, HTTP_CALL, dbAccess), counted(10, 3));
        // A trigger of model version 3: its message action without a trigger is its earlier view below 3 and
        // below 2, and is connected once
        RegisteredObservation queryTrigger = observation("db:query", 13, "db", "query");
        long actionOnly = given(reaction(null, ACTION_2), counted(10, 1));
        long triggeredByQuery = given(reaction(queryTrigger, ACTION_2, HTTP_CALL), counted(10, 3));

        Lineage lineage = Lineage.derive(catalog, reactions.values(), statistics);

        assertThat(lineage.predecessorLinks())
                .containsExactly(new PredecessorLink(triggeredByQuery, actionOnly))
                .doesNotContain(new PredecessorLink(third, second), new PredecessorLink(third, first),
                        new PredecessorLink(second, first));
    }

    // ---- which predecessors are superseded ----

    @Test
    void aPredecessorLastObservedOnTheDayOfItsSuccessor_staysActive() {
        long earlier = given(reaction(EVENT, ACTION_1), counted(10, 1));
        long later = given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(10, 2));

        Lineage lineage = derive();

        assertThat(lineage.predecessorLinks()).containsExactly(new PredecessorLink(later, earlier));
        assertThat(lineage.supersededReactionIds()).isEmpty();
        assertThat(lineage.isSuperseded(earlier)).isFalse();
    }

    @Test
    void aPredecessorLastObservedBeforeItsSuccessor_isSuperseded() {
        long earlier = given(reaction(EVENT, ACTION_1), counted(10, 1));
        long later = given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(11, 2));

        Lineage lineage = derive();

        assertThat(lineage.supersededReactionIds()).containsExactly(earlier);
        assertThat(lineage.isSuperseded(earlier)).isTrue();
        assertThat(lineage.isSuperseded(later)).isFalse();
    }

    @Test
    void aPredecessorObservedAgainAfterItsSuccessor_staysActive_asDoesTheSuccessor() {
        // A rollback: the earlier form is counted again
        long earlier = given(reaction(EVENT, ACTION_1), counted(12, 1));
        long later = given(reaction(EVENT, ACTION_1, HTTP_CALL), counted(11, 2));

        Lineage lineage = derive();

        assertThat(lineage.predecessorLinks()).containsExactly(new PredecessorLink(later, earlier));
        assertThat(lineage.supersededReactionIds()).isEmpty();
    }

    /** Whichever of the two successors comes first: one that was observed later is enough. */
    @ParameterizedTest
    @CsvSource({"9, 11", "11, 9"})
    void aPredecessorOfTwoSuccessors_isSupersededOnceOneOfThemWasObservedLater(int lastDayOfTheFirst,
                                                                               int lastDayOfTheSecond) {
        long actionOnly = given(reaction(null, ACTION_1), counted(10, 1));
        long first = given(reaction(REST_REQUEST, ACTION_1), counted(lastDayOfTheFirst, 2));
        long second = given(reaction(REST_REQUEST, ACTION_1, ACTION_2), counted(lastDayOfTheSecond, 2));

        Lineage lineage = derive();

        assertThat(lineage.predecessorLinks()).containsExactlyInAnyOrder(
                new PredecessorLink(first, actionOnly), new PredecessorLink(second, actionOnly));
        assertThat(lineage.supersededReactionIds()).containsExactly(actionOnly);
    }

    @Test
    void withoutReactions_thereIsNoLineage() {
        Lineage lineage = derive();

        assertThat(lineage.predecessorLinks()).isEmpty();
        assertThat(lineage.supersededReactionIds()).isEmpty();
    }

    // ---- the catalogue ----

    @Test
    void theReleasedCatalogue_knowsMessagesFromModelVersion1AndHttpRequestsFromModelVersion2() {
        ObservationTypeCatalog catalog = ObservationTypeCatalog.RELEASED;

        assertThat(catalog.sinceModelVersion("event")).hasValue(1);
        assertThat(catalog.sinceModelVersion("command")).hasValue(1);
        assertThat(catalog.sinceModelVersion("http_request")).hasValue(2);
        assertThat(catalog.sinceModelVersion("Http_Request")).hasValue(2);
        assertThat(catalog.sinceModelVersion("scheduled")).isEmpty();
        assertThat(catalog.sinceModelVersion(null)).isEmpty();
        assertThat(catalog.releasedModelVersion()).isEqualTo(2);
    }

    @Test
    void aCatalogue_ignoresTheCaseOfTheTypesItIsBuiltWith() {
        ObservationTypeCatalog catalog = new ObservationTypeCatalog(Map.of("Event", 1, "DB_Query", 3), 3);

        assertThat(catalog.sinceModelVersion("event")).hasValue(1);
        assertThat(catalog.sinceModelVersion("db_query")).hasValue(3);
        assertThat(catalog.sinceModelVersion("DB_QUERY")).hasValue(3);
    }

    private Lineage derive() {
        return Lineage.derive(ObservationTypeCatalog.RELEASED, reactions.values(), statistics);
    }

    /** @return the id of the reaction */
    private long given(RegisteredReaction reaction, ReactionStatistics reactionStatistics) {
        reactions.put(reaction.id(), reaction);
        statistics.put(reaction.id(), reactionStatistics);
        return reaction.id();
    }

    private RegisteredReaction reaction(RegisteredObservation trigger, RegisteredObservation... actions) {
        return new RegisteredReaction(nextId++, "shop", COMPONENT, 1, trigger, List.of(actions));
    }

    /** Counted on one or more days up to the given one, every one of them by the given model version. */
    private static ReactionStatistics counted(int lastObservedOnDay, int modelVersion) {
        return new ReactionStatistics(1, DAY_0.plusDays(lastObservedOnDay), modelVersion, modelVersion, true);
    }

    private static RegisteredObservation observation(String observationId, long interfaceId, String type, String fqn) {
        return new RegisteredObservation(observationId, new RegisteredInterface(interfaceId, type, fqn));
    }
}
