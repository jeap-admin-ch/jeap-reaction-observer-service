package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.InterfaceNodeFactory;
import ch.admin.bit.jeap.reaction.observer.domain.ObservedReactionsAggregatedRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionGraphBuilderService;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.models.Observation;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Graph;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Predecessor;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.ReactionStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static ch.admin.bit.jeap.reaction.observer.domain.models.graph.ReactionStatus.ACTIVE;
import static ch.admin.bit.jeap.reaction.observer.domain.models.graph.ReactionStatus.SUPERSEDED;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * How the graph of a component develops from day to day while it moves to reaction model version 2: built from the
 * stored reactions and their daily counts, as a refresh builds it.
 * <p>
 * A graph is built "after day n": the days up to n are aggregated, and the statistics window is the 30 days up to n.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PersistenceAutoConfiguration.class)
class ReactionGraphOverDaysTest extends PostgresTestContainerBase {

    private static final String COMPONENT = "order-service";
    private static final LocalDate DAY_0 = LocalDate.of(2026, 3, 1);
    private static final int WINDOW_IN_DAYS = 30;

    private static final Observation SUBMITTED = new Observation("event:OrderSubmitted", "event", "OrderSubmitted",
            Map.of());
    private static final Observation CONFIRMED = new Observation("event:OrderConfirmed", "event", "OrderConfirmed",
            Map.of());
    private static final Observation PAYMENT_CALL = new Observation("http_request:payment-service POST /api/payments",
            "http_request", "payment-service POST /api/payments", Map.of());

    @Autowired
    private ReactionRepository reactionRepository;
    @Autowired
    private ObservedReactionsAggregatedRepository observedReactionsAggregatedRepository;
    @Autowired
    private JpaReactionRepository jpaReactionRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @MockitoBean
    private ReactionObserverMetrics metrics;

    private ReactionGraphBuilderService graphBuilder;
    /** The reaction as model version 1 reports it, and with the HTTP call model version 2 sees as well. */
    private long withoutCall;
    private long withCall;

    @BeforeEach
    void setUp() {
        graphBuilder = new ReactionGraphBuilderService(reactionRepository, observedReactionsAggregatedRepository,
                new InterfaceNodeFactory(metrics));
        withoutCall = saveReaction("without-call", 1, SUBMITTED, CONFIRMED);
        withCall = saveReaction("with-call", 2, SUBMITTED, CONFIRMED, PAYMENT_CALL);
    }

    @Test
    void anUpgradedComponent_itsEarlierReactionIsConnectedOnTheDayOfTheUpgrade_andSupersededFromTheNextDayOn() {
        counted(withoutCall, 9, 1);
        assertThat(statusAfterDay(9, withoutCall)).contains(ACTIVE);
        assertThat(reactionsAfterDay(9)).doesNotContainKey(withCall);

        // The day of the upgrade: old and new instances count
        counted(withoutCall, 10, 1);
        counted(withCall, 10, 2);
        assertThat(predecessorsAfterDay(10)).containsExactly(Map.entry(withCall, withoutCall));
        assertThat(statusAfterDay(10, withoutCall)).contains(ACTIVE);
        assertThat(lastObservedAfterDay(10, withoutCall)).isEqualTo(DAY_0.plusDays(10));

        counted(withCall, 11, 2);
        assertThat(predecessorsAfterDay(11)).containsExactly(Map.entry(withCall, withoutCall));
        assertThat(statusAfterDay(11, withoutCall)).contains(SUPERSEDED);
        assertThat(statusAfterDay(11, withCall)).contains(ACTIVE);
        assertThat(lastObservedAfterDay(11, withoutCall)).isEqualTo(DAY_0.plusDays(10));
        assertThat(lastObservedAfterDay(11, withCall)).isEqualTo(DAY_0.plusDays(11));

        // Its last count leaves the window: the earlier reaction is no longer in the graph
        assertThat(statusAfterDay(39, withoutCall)).contains(SUPERSEDED);
        counted(withCall, 40, 2);
        assertThat(reactionsAfterDay(40)).containsOnlyKeys(withCall);
        assertThat(predecessorsAfterDay(40)).isEmpty();
    }

    @Test
    void whileOldAndNewInstancesCountOnDifferentDays_theStatusOfTheEarlierReactionFollowsTheDays() {
        // An old instance counts on the days 10 and 12, a new one every day
        counted(withoutCall, 10, 1);
        counted(withCall, 10, 2);
        assertThat(statusAfterDay(10, withoutCall)).contains(ACTIVE);

        counted(withCall, 11, 2);
        assertThat(statusAfterDay(11, withoutCall)).contains(SUPERSEDED);

        counted(withoutCall, 12, 1);
        counted(withCall, 12, 2);
        assertThat(statusAfterDay(12, withoutCall)).contains(ACTIVE);

        counted(withCall, 13, 2);
        assertThat(statusAfterDay(13, withoutCall)).contains(SUPERSEDED);
    }

    @Test
    void aVariantThatHasNoCall_looksLikeTheEarlierReactionUntilModelVersion2CountsIt() {
        // An order paid with a voucher does not call the payment service: it is the reaction without the call
        counted(withoutCall, 10, 1);
        counted(withCall, 10, 2);
        assertThat(statusAfterDay(10, withoutCall)).contains(ACTIVE);

        for (int day = 11; day <= 24; day++) {
            counted(withCall, day, 2);
            assertThat(statusAfterDay(day, withoutCall)).contains(SUPERSEDED);
        }

        // The first order with a voucher after the upgrade, counted by model version 2
        counted(withCall, 25, 2);
        counted(withoutCall, 25, 2);
        assertThat(predecessorsAfterDay(25)).isEmpty();
        assertThat(statusAfterDay(25, withoutCall)).contains(ACTIVE);

        // Not counted on the next day: a variant of its own stays one for as long as the count is in the window
        counted(withCall, 26, 2);
        assertThat(predecessorsAfterDay(26)).isEmpty();
        assertThat(statusAfterDay(26, withoutCall)).contains(ACTIVE);
        assertThat(reactionModelVersionAfterDay(26, withoutCall)).isEqualTo(2);
    }

    @Test
    void aReactionCountedByModelVersion2_andByModelVersion1Afterwards_isNoPredecessor_andPresentedWithVersion1() {
        // E.g. a remaining old instance counts the variant after a new one did
        counted(withoutCall, 10, 2);
        counted(withCall, 10, 2);
        counted(withoutCall, 11, 1);
        counted(withCall, 12, 2);

        assertThat(predecessorsAfterDay(12)).isEmpty();
        assertThat(statusAfterDay(12, withoutCall)).contains(ACTIVE);
        assertThat(reactionModelVersionAfterDay(12, withoutCall)).isEqualTo(1);
    }

    @Test
    void whenTheCountOfModelVersion2LeavesTheWindow_theReactionBecomesAPredecessorWithoutNewData() {
        counted(withoutCall, 1, 2);
        counted(withoutCall, 2, 1);
        counted(withCall, 3, 2);

        assertThat(predecessorsAfterDay(30)).isEmpty();
        assertThat(statusAfterDay(30, withoutCall)).contains(ACTIVE);

        // The window starts on day 2
        assertThat(predecessorsAfterDay(31)).containsExactly(Map.entry(withCall, withoutCall));
        assertThat(statusAfterDay(31, withoutCall)).contains(SUPERSEDED);

        // The window starts on day 3
        assertThat(reactionsAfterDay(32)).containsOnlyKeys(withCall);
        assertThat(predecessorsAfterDay(32)).isEmpty();
    }

    @Test
    void aDayAggregatedWithoutModelVersion_keepsAReactionFromBeingAPredecessor_butNotFromBeingASuccessor() {
        counted(withCall, 5, 2);
        counted(withoutCall, 6, 1);
        counted(withCall, 7, null);
        assertThat(predecessorsAfterDay(7)).containsExactly(Map.entry(withCall, withoutCall));
        assertThat(statusAfterDay(7, withoutCall)).contains(SUPERSEDED);
        // The model version of the last identification stands in for the unknown one of the last day
        assertThat(reactionModelVersionAfterDay(7, withCall)).isEqualTo(2);

        counted(withoutCall, 8, null);
        assertThat(predecessorsAfterDay(8)).isEmpty();
        assertThat(statusAfterDay(8, withoutCall)).contains(ACTIVE);
    }

    @Test
    void aReactionOnlyReportedWithCountsOfZero_isInTheGraph_activeAndWithoutALastDay() {
        counted(withCall, 10, 2);
        jdbcTemplate.update("""
                insert into observed_reactions_aggregated (reaction_fk, component, date, count, reaction_model_version)
                values (?, ?, ?, 0, null)""", withoutCall, COMPONENT, DAY_0.plusDays(9));

        assertThat(reactionsAfterDay(10)).containsOnlyKeys(withCall, withoutCall);
        assertThat(statusAfterDay(10, withoutCall)).contains(ACTIVE);
        assertThat(lastObservedAfterDay(10, withoutCall)).isNull();
        assertThat(reactionModelVersionAfterDay(10, withoutCall)).isEqualTo(1);
        assertThat(predecessorsAfterDay(10)).isEmpty();
    }

    /** The reaction was counted on the day by the model version, or by an unknown one. */
    private void counted(long reactionFk, int day, Integer reactionModelVersion) {
        jdbcTemplate.update("""
                insert into observed_reactions_aggregated (reaction_fk, component, date, count, reaction_model_version)
                values (?, ?, ?, 7, ?)""", reactionFk, COMPONENT, DAY_0.plusDays(day), reactionModelVersion);
    }

    private Graph graphAfterDay(int day) {
        return graphBuilder.buildGraph(DAY_0.plusDays(day + 1L - WINDOW_IN_DAYS));
    }

    private Map<Long, Reaction> reactionsAfterDay(int day) {
        return graphAfterDay(day).nodes().stream()
                .filter(Reaction.class::isInstance)
                .map(Reaction.class::cast)
                // The database is shared with the other tests of the module
                .filter(reaction -> COMPONENT.equals(reaction.component()))
                .collect(Collectors.toMap(Reaction::id, reaction -> reaction));
    }

    private Optional<ReactionStatus> statusAfterDay(int day, long reactionId) {
        return Optional.ofNullable(reactionsAfterDay(day).get(reactionId))
                .map(Reaction::status);
    }

    private LocalDate lastObservedAfterDay(int day, long reactionId) {
        return reactionsAfterDay(day).get(reactionId).lastObserved();
    }

    private int reactionModelVersionAfterDay(int day, long reactionId) {
        return reactionsAfterDay(day).get(reactionId).reactionModelVersion();
    }

    /** The predecessor edges as pairs of the ids of the successor and the predecessor. */
    private List<Map.Entry<Long, Long>> predecessorsAfterDay(int day) {
        return graphAfterDay(day).edges().stream()
                .filter(Predecessor.class::isInstance)
                .map(Predecessor.class::cast)
                .filter(edge -> COMPONENT.equals(edge.source().component()))
                .map(edge -> Map.entry(edge.source().id(), edge.target().id()))
                .toList();
    }

    private long saveReaction(String reactionId, int reactionModelVersion, Observation trigger,
                              Observation... actions) {
        reactionRepository.save(new ch.admin.bit.jeap.reaction.observer.domain.models.Reaction("shop", COMPONENT,
                reactionId, trigger, List.of(actions), ZonedDateTime.now(), reactionModelVersion));
        return jpaReactionRepository.findIdByComponentAndReactionId(COMPONENT, reactionId).orElseThrow();
    }
}
