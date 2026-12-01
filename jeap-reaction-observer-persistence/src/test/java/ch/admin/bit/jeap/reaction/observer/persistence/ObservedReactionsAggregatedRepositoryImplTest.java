package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.*;
import ch.admin.bit.jeap.reaction.observer.domain.models.*;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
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
import java.util.stream.Collectors;

import static ch.admin.bit.jeap.reaction.observer.domain.aggregation.TimeUtils.getStartOfDay;
import static ch.admin.bit.jeap.reaction.observer.domain.aggregation.TimeUtils.getToday;
import static java.util.Collections.*;
import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PersistenceAutoConfiguration.class)
@MockitoBean(types = ReactionObserverMetrics.class)
@Slf4j
class ObservedReactionsAggregatedRepositoryImplTest extends PostgresTestContainerBase {

    private static final Map<String, String> actionProps = Map.of("actionKey1", "actionValue1", "actionKey2", "actionValue2");
    private static final String STATISTICS_COMPONENT = "statistics-component";

    @Autowired
    private JpaReactionRepository jpaReactionRepository;

    @Autowired
    private JpaObservationPropertiesRepository jpaObservationPropertiesRepository;

    @Autowired
    private ReactionRepository reactionRepository;

    @Autowired
    private ObservedReactionRepository observedReactionRepository;

    @Autowired
    private ObservedReactionsAggregatedRepository observedReactionsAggregatedRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void aggregation_statistics_single_day() {
        String reactionId = "r1";
        String component = "component1";
        String system = "system1";
        ZonedDateTime startOfDay = getStartOfDay();
        Map<String, String> triggerProps = Map.of("triggerKey1", "triggerValue1", "triggerKey2", "triggerValue2");
        Reaction reaction = new Reaction(system, component, reactionId,
                new Observation("t1", "triggerType", "triggerFqn", triggerProps),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of("actionKey1", "actionValue1", "actionKey2", "actionValue2"))),
                startOfDay);
        reactionRepository.save(reaction);

        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay, startOfDay.plusHours(1)), 3));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(1), startOfDay.plusHours(2)), 5));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(10), startOfDay.plusHours(11)), 7));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        Map<Long, Integer> medianPerReaction = mediansSince(getToday().minusDays(1L));
        assertEquals(1, medianPerReaction.size());
        assertTrue(medianPerReaction.containsValue(15));
    }

    @Test
    void aggregation_statistics_multiple_actions() {
        String reactionId = "r3";
        String component = "component1";
        String system = "system1";
        ZonedDateTime startOfDay = getStartOfDay();
        Map<String, String> triggerProps = Map.of("triggerKey1", "triggerValue1", "triggerKey2", "triggerValue2");
        Reaction reaction = new Reaction(system, component, reactionId,
                new Observation("t1", "triggerType", "triggerFqn", triggerProps),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of("actionKey1", "actionValue1", "actionKey2", "actionValue2")),
                        new Observation("a2", "actionType1", "actionFqn1", emptyMap())),
                startOfDay);
        reactionRepository.save(reaction);

        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay, startOfDay.plusHours(1)), 3));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(1), startOfDay.plusHours(2)), 5));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(10), startOfDay.plusHours(11)), 7));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        Map<Long, Integer> medianPerReaction = mediansSince(getToday().minusDays(1L));
        assertEquals(1, medianPerReaction.size());
        assertTrue(medianPerReaction.containsValue(15));
    }

    @Test
    void aggregation_statistics_multiple_reactions_same_trigger() {
        String reactionId = "r6";
        String reactionId1 = "r7";
        String reactionId2 = "r8";
        String component = "component1";
        String system = "system1";
        ZonedDateTime startOfDay = getStartOfDay();
        Reaction reaction = new Reaction(system, component, reactionId,
                new Observation("t1", "triggerType", "triggerFqn", emptyMap()),
                List.of(new Observation("a1", "actionType", "actionFqn", emptyMap())),
                startOfDay);
        Reaction reaction1 = new Reaction(system, component, reactionId1,
                new Observation("t1", "triggerType", "triggerFqn", emptyMap()),
                List.of(new Observation("a2", "actionType1", "actionFqn1", emptyMap())),
                startOfDay);
        Reaction reaction2 = new Reaction(system, component, reactionId2,
                new Observation("t1", "triggerType", "triggerFqn", emptyMap()),
                List.of(new Observation("a1", "actionType", "actionFqn", emptyMap()),
                        new Observation("a2", "actionType1", "actionFqn1", emptyMap())),
                startOfDay);
        reactionRepository.save(reaction);
        reactionRepository.save(reaction1);
        reactionRepository.save(reaction2);

        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay, startOfDay.plusHours(1)), 10));
        save(new ObservedReaction(component, reactionId1, new Timeframe(startOfDay.plusHours(1), startOfDay.plusHours(2)), 10));
        save(new ObservedReaction(component, reactionId2, new Timeframe(startOfDay.plusHours(10), startOfDay.plusHours(11)), 20));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        Map<Long, Integer> medianPerReaction = mediansSince(getToday().minusDays(1L));
        assertEquals(3, medianPerReaction.size());
        assertTrue(medianPerReaction.containsValue(10));
        assertTrue(medianPerReaction.containsValue(20));
    }

    @Test
    void aggregation_statistics_multiple_actions_both_have_properties() {
        String reactionId = "r4";
        String component = "component1";
        String system = "system1";
        ZonedDateTime startOfDay = getStartOfDay();
        Map<String, String> triggerProps = Map.of("triggerKey1", "triggerValue1", "triggerKey2", "triggerValue2");
        Map<String, String> actionProps1 = Map.of("actionKey3", "actionValue3");
        Reaction reaction = new Reaction(system, component, reactionId,
                new Observation("t1", "triggerType", "triggerFqn", triggerProps),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of("actionKey1", "actionValue1", "actionKey2", "actionValue2")),
                        new Observation("a2", "actionType1", "actionFqn1", actionProps1)),
                startOfDay);
        reactionRepository.save(reaction);

        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay, startOfDay.plusHours(1)), 3));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(1), startOfDay.plusHours(2)), 5));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(10), startOfDay.plusHours(11)), 7));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        Map<Long, Integer> medianPerReaction = mediansSince(getToday().minusDays(1L));
        assertEquals(1, medianPerReaction.size());
        assertTrue(medianPerReaction.containsValue(15));
    }

    @Test
    void aggregation_statistics_multiple_actions_none_have_properties() {
        String reactionId = "r5";
        String component = "component1";
        String system = "system1";
        ZonedDateTime startOfDay = getStartOfDay();
        Map<String, String> triggerProps = Map.of("triggerKey1", "triggerValue1", "triggerKey2", "triggerValue2");
        Reaction reaction = new Reaction(system, component, reactionId,
                new Observation("t1", "triggerType", "triggerFqn", triggerProps),
                List.of(new Observation("a1", "actionType", "actionFqn", emptyMap()),
                        new Observation("a2", "actionType1", "actionFqn1", emptyMap())),
                startOfDay);
        reactionRepository.save(reaction);

        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay, startOfDay.plusHours(1)), 3));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(1), startOfDay.plusHours(2)), 5));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(10), startOfDay.plusHours(11)), 7));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        Map<Long, Integer> medianPerReaction = mediansSince(getToday().minusDays(1L));
        assertEquals(1, medianPerReaction.size());
        assertTrue(medianPerReaction.containsValue(15));
    }

    @Test
    void aggregation_statistics_different_days() {
        String reactionId = "triggerId1#actionId1";
        String component = "component2";
        String system = "system1";
        ZonedDateTime startOfDay = getStartOfDay();
        ZonedDateTime yesterday = startOfDay.minusDays(1);
        ZonedDateTime theDayBefore = yesterday.minusDays(1);
        Reaction reaction = new Reaction(system, component, reactionId,
                new Observation("t1", "triggerType", "triggerFqn", Map.of()),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of())),
                startOfDay);
        reactionRepository.save(reaction);

        save(new ObservedReaction(component, reactionId, new Timeframe(theDayBefore, theDayBefore.plusHours(1)), 3));
        save(new ObservedReaction(component, reactionId, new Timeframe(yesterday.plusHours(1), yesterday.plusHours(2)), 5));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(10), startOfDay.plusHours(11)), 7));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.minusDays(31), startOfDay.minusDays(31).plusHours(11)), 7)); //Out of range, won't be considered


        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(startOfDay.minusDays(31).toLocalDate()); //Out of range, won't be considered
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(theDayBefore.toLocalDate());
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(yesterday.toLocalDate());
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());


        Map<Long, Integer> medianPerReaction = mediansSince(getToday().minusDays(1L));
        assertEquals(1, medianPerReaction.size());
        assertTrue(medianPerReaction.containsValue(6));
    }

    @Test
    void aggregation_statistics_two_different_actions_same_trigger() {
        String component = "component1";
        String system = "system1";
        Reaction reaction = createReaction(system, component, "triggerId2#actionId0", "t1", "triggerType", "triggerFqn", singletonList(new Observation("a1", "actionType", "actionFqn", actionProps)));
        Reaction reaction1 = createReaction(system, component, "triggerId2#actionId1", "t1", "triggerType", "triggerFqn", singletonList(new Observation("a1", "actionType1", "actionFqn1", actionProps)));
        reactionRepository.save(reaction);
        reactionRepository.save(reaction1);

        ZonedDateTime startOfDay = getStartOfDay();
        ZonedDateTime yesterday = startOfDay.minusDays(1);
        ZonedDateTime theDayBefore = yesterday.minusDays(1);

        save(new ObservedReaction(component, "triggerId2#actionId0", new Timeframe(theDayBefore, theDayBefore.plusHours(1)), 60));
        save(new ObservedReaction(component, "triggerId2#actionId0", new Timeframe(yesterday, yesterday.plusHours(1)), 10));
        save(new ObservedReaction(component, "triggerId2#actionId0", new Timeframe(startOfDay, startOfDay.plusHours(1)), 10));
        save(new ObservedReaction(component, "triggerId2#actionId1", new Timeframe(startOfDay, startOfDay.plusHours(1)), 20));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(theDayBefore.toLocalDate());
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(yesterday.toLocalDate());
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        Map<Long, Integer> medianPerReaction = mediansSince(getToday().minusDays(1L));
        assertEquals(2, medianPerReaction.size());
        assertTrue(medianPerReaction.containsValue(10));
        assertTrue(medianPerReaction.containsValue(20));
    }

    @Test
    void delete_aggregated_data() {
        // given: a reaction and several observations over different periods
        String reactionId = "reactionId4";
        String component = "component2";
        String system = "system1";
        ZonedDateTime startOfDay = getStartOfDay();
        ZonedDateTime oldestDay = startOfDay.minusDays(30);
        ZonedDateTime outOfRangeDay = startOfDay.minusDays(31);
        Reaction reaction = new Reaction(system, component, reactionId,
                new Observation("t1", "triggerType", "triggerFqn", Map.of()),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of())),
                startOfDay);
        reactionRepository.save(reaction);

        save(new ObservedReaction(component, reactionId, new Timeframe(outOfRangeDay, outOfRangeDay.plusHours(1)), 3));
        save(new ObservedReaction(component, reactionId, new Timeframe(oldestDay.plusHours(1), oldestDay.plusHours(2)), 5));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(10), startOfDay.plusHours(11)), 7));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(outOfRangeDay.toLocalDate());
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(oldestDay.toLocalDate());
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        // when
        LocalDate cutoffDate = startOfDay.minusDays(30).toLocalDate();
        observedReactionsAggregatedRepository.deleteAggregatedDataOlderThan(cutoffDate);

        // then: observed reactions older than 30 days are deleted
        List<Map<String, Object>> result = jdbcTemplate.queryForList("select date from observed_reactions_aggregated");
        result.forEach(map -> {
            java.sql.Date date = (java.sql.Date) map.get("date");
            assertThat(date.toLocalDate()).isAfterOrEqualTo(cutoffDate);
        });
    }

    @Test
    void aggregation_statistics_only_action() {
        String reactionId = "#actionId0";
        String reactionId1 = "#actionId1";
        String component = "component1";
        String system = "system1";
        ZonedDateTime startOfDay = getStartOfDay();
        Reaction reaction = createReaction(system, component, reactionId, "t1", null, null, singletonList(new Observation("a1", "actionType", "actionFqn", actionProps)));
        Reaction reaction1 = createReaction(system, component, reactionId1, "t1", null, null, singletonList(new Observation("a1", "actionType1", "actionFqn1", actionProps)));
        reactionRepository.save(reaction);
        reactionRepository.save(reaction1);


        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay, startOfDay.plusHours(1)), 3));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(1), startOfDay.plusHours(2)), 5));
        save(new ObservedReaction(component, reactionId1, new Timeframe(startOfDay.plusHours(10), startOfDay.plusHours(11)), 7));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        Map<Long, Integer> medianPerReaction = mediansSince(getToday().minusDays(1L));
        assertEquals(2, medianPerReaction.size());
        assertTrue(medianPerReaction.containsValue(8));
        assertTrue(medianPerReaction.containsValue(7));
    }

    @Test
    void aggregation_statistics_only_trigger() {
        String reactionId = "triggerId5";
        String reactionId1 = "triggerId6";
        String component = "component1";
        String system = "system1";
        ZonedDateTime startOfDay = getStartOfDay();
        Reaction reaction = createReaction(system, component, reactionId, "t1", "triggerType", "triggerFqn", emptyList());
        Reaction reaction1 = createReaction(system, component, reactionId1, "t2", "triggerType1", "triggerFqn1", emptyList());
        reactionRepository.save(reaction);
        reactionRepository.save(reaction1);


        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay, startOfDay.plusHours(1)), 3));
        save(new ObservedReaction(component, reactionId, new Timeframe(startOfDay.plusHours(1), startOfDay.plusHours(2)), 5));
        save(new ObservedReaction(component, reactionId1, new Timeframe(startOfDay.plusHours(10), startOfDay.plusHours(11)), 7));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        Map<Long, Integer> medianPerReaction = mediansSince(getToday().minusDays(1L));
        assertEquals(2, medianPerReaction.size());
        assertTrue(medianPerReaction.containsValue(8));
        assertTrue(medianPerReaction.containsValue(7));
    }

    private static Reaction createReaction(String system, String component, String reactionId, String triggerId, String triggerType, String triggerFqn, List<Observation> actions) {
        Map<String, String> triggerProps = triggerType != null ? Map.of("triggerKey1", "triggerValue1", "triggerKey2", "triggerValue2") : Map.of();
        Observation trigger = new Observation(triggerId, triggerType, triggerFqn, triggerProps);
        return new Reaction(system, component, reactionId, trigger, actions, ZonedDateTime.now());
    }

    private void save(ObservedReaction observedReaction) {
        observedReactionRepository.saveAll(randomUUID().toString(), List.of(observedReaction));
        entityManager.flush();
    }

    @Test
    void getStatisticsPerReaction_returnsCorrectMedian() {
        Reaction reaction = new Reaction("system1", "component1", "rMedian",
                new Observation("t1", "triggerType", "triggerFqn", Map.of()),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of())),
                getStartOfDay());
        reactionRepository.save(reaction);

        save(new ObservedReaction("component1", "rMedian", new Timeframe(getStartOfDay(), getStartOfDay().plusHours(1)), 7));
        save(new ObservedReaction("component1", "rMedian", new Timeframe(getStartOfDay().minusDays(1), getStartOfDay().minusDays(1).plusHours(1)), 5));
        save(new ObservedReaction("component1", "rMedian", new Timeframe(getStartOfDay().minusDays(2), getStartOfDay().minusDays(2).plusHours(1)), 3));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday().minusDays(0));
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday().minusDays(1));
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday().minusDays(2));

        Map<Long, Integer> medians = mediansSince(getToday().minusDays(3));

        // Assert
        assertEquals(1, medians.size(), "Expected one entry in the medians map");
        Integer median = medians.values().iterator().next();
        assertEquals(5, median); // Median from [3, 5, 7]
    }

    @Test
    void getStatisticsPerReaction_returnsEmptyMapWhenNoData() {
        Map<Long, ReactionStatistics> statistics =
                observedReactionsAggregatedRepository.getStatisticsPerReaction(getToday().minusDays(1));
        assertTrue(statistics.isEmpty(), "Expected empty map when no data is present");
    }

    @Test
    void getLastObservedReactionDatePerComponent() {
        String reactionId = "triggerId1#actionId1";
        String reactionId2 = "triggerId1#actionId2";
        String component2 = "component2";
        String component3 = "component3";
        String system = "system1";
        ZonedDateTime startOfDay = getStartOfDay();
        ZonedDateTime yesterday = startOfDay.minusDays(1);
        ZonedDateTime theDayBefore = yesterday.minusDays(1);
        Reaction reaction1 = new Reaction(system, component2, reactionId,
                new Observation("t1", "triggerType", "triggerFqn", Map.of()),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of())),
                startOfDay);
        reactionRepository.save(reaction1);
        Reaction reaction2 = new Reaction(system, component3, reactionId2,
                new Observation("t1", "triggerType", "triggerFqn", Map.of()),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of())),
                startOfDay);
        reactionRepository.save(reaction2);

        save(new ObservedReaction(component2, reactionId, new Timeframe(theDayBefore, theDayBefore.plusHours(1)), 3));
        save(new ObservedReaction(component2, reactionId, new Timeframe(yesterday.plusHours(1), yesterday.plusHours(2)), 5));
        save(new ObservedReaction(component2, reactionId, new Timeframe(startOfDay.plusHours(10), startOfDay.plusHours(11)), 7));
        save(new ObservedReaction(component3, reactionId2, new Timeframe(theDayBefore, theDayBefore.plusHours(1)), 7));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(theDayBefore.toLocalDate());
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(yesterday.toLocalDate());
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        Map<String, LocalDate> aggregatedData = observedReactionsAggregatedRepository.getLastObservedReactionDatePerComponent();
        assertEquals(2, aggregatedData.size());
        assertEquals(LocalDate.now(), aggregatedData.get(component2));
        assertEquals(LocalDate.now().minusDays(2), aggregatedData.get(component3));
    }

    @Test
    void getStatisticsPerReaction_hasTheReactionsReportedSince_alsoWithACountOfZero() {
        String system = "system1";
        String component = "component1";
        ZonedDateTime startOfDay = getStartOfDay();
        ZonedDateTime longAgo = startOfDay.minusDays(40);

        // recentReaction: observed today
        Reaction recentReaction = new Reaction(system, component, "recent",
                new Observation("t1", "triggerType", "triggerFqn", Map.of()),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of())), startOfDay);
        reactionRepository.save(recentReaction);
        save(new ObservedReaction(component, "recent", new Timeframe(startOfDay, startOfDay.plusHours(1)), 5));

        // zeroCountReaction: reported today but with a count of zero - must still be included
        Reaction zeroCountReaction = new Reaction(system, component, "zero",
                new Observation("t1", "triggerType", "triggerFqn", Map.of()),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of())), startOfDay);
        reactionRepository.save(zeroCountReaction);
        save(new ObservedReaction(component, "zero", new Timeframe(startOfDay, startOfDay.plusHours(1)), 0));

        // oldReaction: only observed 40 days ago, before the window
        Reaction oldReaction = new Reaction(system, component, "old",
                new Observation("t1", "triggerType", "triggerFqn", Map.of()),
                List.of(new Observation("a1", "actionType", "actionFqn", Map.of())), longAgo);
        reactionRepository.save(oldReaction);
        save(new ObservedReaction(component, "old", new Timeframe(longAgo, longAgo.plusHours(1)), 9));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());
        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(longAgo.toLocalDate());

        Long recentFk = jpaReactionRepository.findIdByComponentAndReactionId(component, "recent").orElseThrow();
        Long zeroFk = jpaReactionRepository.findIdByComponentAndReactionId(component, "zero").orElseThrow();
        Long oldFk = jpaReactionRepository.findIdByComponentAndReactionId(component, "old").orElseThrow();

        Map<Long, Integer> medians = mediansSince(getToday().minusDays(32));

        assertEquals(5, medians.get(recentFk), "recently observed reaction must be included");
        assertEquals(0, medians.get(zeroFk), "reaction reported with count 0 must still be included");
        assertFalse(medians.containsKey(oldFk), "reaction observed only before the window must be excluded");
        assertEquals(2, medians.size());
    }

    private Map<Long, Integer> mediansSince(LocalDate fromDate) {
        return observedReactionsAggregatedRepository.getStatisticsPerReaction(fromDate).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().median()));
    }

    // ---- the reaction model version of a daily count ----

    @Test
    void aggregation_givesTheDayTheHighestModelVersionAmongItsCounts() {
        long reactionFk = saveReaction("mixedDay");
        save(count("mixedDay", getStartOfDay(), 3, 1));
        save(count("mixedDay", getStartOfDay().plusHours(1), 2, 2));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        assertThat(dailyCounts(reactionFk)).containsExactly(new DailyCount(getToday(), 5, 2));
    }

    @Test
    void aggregation_ignoresTheModelVersionOfACountOfZero() {
        // The emitter with model version 2 has reported the reaction without executing it
        long reactionFk = saveReaction("zeroOfTheHigherVersion");
        save(count("zeroOfTheHigherVersion", getStartOfDay(), 5, 1));
        save(count("zeroOfTheHigherVersion", getStartOfDay().plusHours(1), 0, 2));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        assertThat(dailyCounts(reactionFk)).containsExactly(new DailyCount(getToday(), 5, 1));
    }

    @Test
    void aggregation_leavesTheModelVersionOfADayOfCountsOfZeroEmpty() {
        long reactionFk = saveReaction("zerosOnly");
        save(count("zerosOnly", getStartOfDay(), 0, 2));
        save(count("zerosOnly", getStartOfDay().plusHours(1), 0, 1));

        observedReactionsAggregatedRepository.aggregateObservedReactionsForDay(getToday());

        assertThat(dailyCounts(reactionFk)).containsExactly(new DailyCount(getToday(), 0, null));
    }

    // ---- the statistics of a reaction ----

    @Test
    void getStatisticsPerReaction_theLastDayObservedIsTheLastDayWithACountGreaterThanZero() {
        long reactionFk = saveReaction("lastObserved");
        LocalDate day5 = getToday().minusDays(5);
        LocalDate day8 = getToday().minusDays(2);
        LocalDate day9 = getToday().minusDays(1);
        insertDailyCount(reactionFk, day5, 4, 1);
        insertDailyCount(reactionFk, day8, 10, 2);
        insertDailyCount(reactionFk, day9, 0, null);

        ReactionStatistics statistics = statisticsSince(getToday().minusDays(30), reactionFk);

        // The median is over all three days, the day with a count of zero included
        assertThat(statistics).isEqualTo(new ReactionStatistics(4, day8, 2, 2, true));
        assertThat(statistics.isObserved()).isTrue();
    }

    @Test
    void getStatisticsPerReaction_ofAReactionOnlyReportedWithCountsOfZero_hasAMedianAndNothingElse() {
        long reactionFk = saveReaction("zeroCounts");
        insertDailyCount(reactionFk, getToday().minusDays(2), 0, null);
        insertDailyCount(reactionFk, getToday().minusDays(1), 0, null);

        ReactionStatistics statistics = statisticsSince(getToday().minusDays(30), reactionFk);

        assertThat(statistics).isEqualTo(new ReactionStatistics(0, null, null, null, false));
        assertThat(statistics.isObserved()).isFalse();
    }

    @Test
    void getStatisticsPerReaction_theHighestModelVersionIsOverTheWholeWindow_theLastOneOfTheLastDayObserved() {
        // Counted by model version 2 once, and by model version 1 afterwards
        long reactionFk = saveReaction("rolledBack");
        insertDailyCount(reactionFk, getToday().minusDays(3), 4, 2);
        insertDailyCount(reactionFk, getToday().minusDays(1), 6, 1);

        ReactionStatistics statistics = statisticsSince(getToday().minusDays(30), reactionFk);

        assertThat(statistics).isEqualTo(new ReactionStatistics(5, getToday().minusDays(1), 2, 1, true));
    }

    @Test
    void getStatisticsPerReaction_aCountedDayWithoutModelVersion_makesTheModelVersionsUnknown() {
        long reactionFk = saveReaction("unknownDay");
        insertDailyCount(reactionFk, getToday().minusDays(3), 4, null);
        insertDailyCount(reactionFk, getToday().minusDays(1), 6, 1);
        // A day with a count of zero never has a model version, and does not make them unknown
        long otherReactionFk = saveReaction("zeroDay");
        insertDailyCount(otherReactionFk, getToday().minusDays(3), 0, null);
        insertDailyCount(otherReactionFk, getToday().minusDays(1), 6, 1);

        assertThat(statisticsSince(getToday().minusDays(30), reactionFk))
                .isEqualTo(new ReactionStatistics(5, getToday().minusDays(1), 1, 1, false));
        assertThat(statisticsSince(getToday().minusDays(30), otherReactionFk))
                .isEqualTo(new ReactionStatistics(3, getToday().minusDays(1), 1, 1, true));
    }

    @Test
    void getStatisticsPerReaction_whenTheLastDayObservedHasNoModelVersion_thenThereIsNoLastModelVersion() {
        long reactionFk = saveReaction("unknownLastDay");
        insertDailyCount(reactionFk, getToday().minusDays(3), 4, 2);
        insertDailyCount(reactionFk, getToday().minusDays(1), 6, null);

        assertThat(statisticsSince(getToday().minusDays(30), reactionFk))
                .isEqualTo(new ReactionStatistics(5, getToday().minusDays(1), 2, null, false));
    }

    @Test
    void getStatisticsPerReaction_ofADayAggregatedMoreThanOnce_takesTheHighestModelVersionOfThatDay() {
        long reactionFk = saveReaction("aggregatedTwice");
        LocalDate lastDay = getToday().minusDays(1);
        insertDailyCount(reactionFk, getToday().minusDays(3), 4, 2);
        insertDailyCount(reactionFk, lastDay, 2, 1);
        insertDailyCount(reactionFk, lastDay, 10, 2);
        insertDailyCount(reactionFk, lastDay, 20, null);
        // A row of the last day with a count of zero is not a count of that day
        insertDailyCount(reactionFk, lastDay, 0, 3);

        ReactionStatistics statistics = statisticsSince(getToday().minusDays(30), reactionFk);

        assertThat(statistics.lastObserved()).isEqualTo(lastDay);
        // The highest one among the rows of the day with a model version and a count greater than zero
        assertThat(statistics.lastModelVersion()).isEqualTo(2);
        assertThat(statistics.modelVersionsKnown()).isFalse();
        // Every row of a day is part of the median, as it was before: 0, 2, 4, 10, 20
        assertThat(statistics.median()).isEqualTo(4);
        // The highest model version is the one over all rows of the window
        assertThat(statistics.maxModelVersion()).isEqualTo(3);
    }

    @Test
    void getStatisticsPerReaction_onlySeesTheDaysWithinTheWindow() {
        long reactionFk = saveReaction("leavingTheWindow");
        insertDailyCount(reactionFk, getToday().minusDays(31), 4, 2);
        insertDailyCount(reactionFk, getToday().minusDays(30), 6, 1);

        assertThat(statisticsSince(getToday().minusDays(31), reactionFk))
                .isEqualTo(new ReactionStatistics(5, getToday().minusDays(30), 2, 1, true));
        assertThat(statisticsSince(getToday().minusDays(30), reactionFk))
                .isEqualTo(new ReactionStatistics(6, getToday().minusDays(30), 1, 1, true));
        assertThat(observedReactionsAggregatedRepository.getStatisticsPerReaction(getToday().minusDays(29)))
                .doesNotContainKey(reactionFk);
    }

    private record DailyCount(LocalDate date, int count, Integer reactionModelVersion) {
    }

    private List<DailyCount> dailyCounts(long reactionFk) {
        return jdbcTemplate.query("""
                        select date, count, reaction_model_version from observed_reactions_aggregated
                        where reaction_fk = ? order by date""",
                (row, _) -> new DailyCount(row.getObject("date", LocalDate.class), row.getInt("count"),
                        row.getObject("reaction_model_version", Integer.class)), reactionFk);
    }

    private void insertDailyCount(long reactionFk, LocalDate date, int count, Integer reactionModelVersion) {
        jdbcTemplate.update("""
                insert into observed_reactions_aggregated (reaction_fk, component, date, count, reaction_model_version)
                values (?, ?, ?, ?, ?)""", reactionFk, STATISTICS_COMPONENT, date, count, reactionModelVersion);
    }

    private ReactionStatistics statisticsSince(LocalDate fromDate, long reactionFk) {
        return observedReactionsAggregatedRepository.getStatisticsPerReaction(fromDate).get(reactionFk);
    }

    private long saveReaction(String reactionId) {
        reactionRepository.save(new Reaction("system1", STATISTICS_COMPONENT, reactionId,
                new Observation("t1", "event", "TriggerEvent", Map.of()),
                List.of(new Observation("a1", "event", "ActionEvent", Map.of())), getStartOfDay()));
        return jpaReactionRepository.findIdByComponentAndReactionId(STATISTICS_COMPONENT, reactionId).orElseThrow();
    }

    private static ObservedReaction count(String reactionId, ZonedDateTime start, int count, int reactionModelVersion) {
        return new ObservedReaction(STATISTICS_COMPONENT, reactionId, new Timeframe(start, start.plusMinutes(5)),
                count, reactionModelVersion, 0, 0, 0);
    }
}
