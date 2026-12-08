package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.DailyReactionCount;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.IdentifiedComponent;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.ReactionFilter;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.ReactionFrequencyRepository;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.RecentReactionCount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PersistenceAutoConfiguration.class)
@MockitoBean(types = ReactionObserverMetrics.class)
class ReactionFrequencyRepositoryImplTest extends PostgresTestContainerBase {

    private static final String COMPONENT = "frequency-component";
    private static final long TRIGGER = 9_100_001L;
    private static final long ACTION = 9_100_011L;
    private static final long R1 = 9_200_001L;
    private static final long R2 = 9_200_011L;
    private static final LocalDate DAY1 = LocalDate.of(2001, 3, 10);
    private static final LocalDate DAY2 = DAY1.plusDays(1);
    private static final OffsetDateTime TEN = OffsetDateTime.of(2001, 3, 12, 10, 0, 0, 0, ZoneOffset.UTC);

    @Autowired
    private ReactionFrequencyRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO interface (id, type, fqn) VALUES (?, 'event', 'frequency.TriggerEvent')", TRIGGER);
        jdbc.update("INSERT INTO interface (id, type, fqn) VALUES (?, 'event', 'frequency.ActionEvent')", ACTION);
        reaction(R1, "frequency-system", TRIGGER, TEN.minusDays(30));
        reaction(R2, "other-system", null, TEN.minusDays(1));
        jdbc.update("INSERT INTO action (id, reaction_id, interface_id) VALUES (?, ?, ?)", 9_300_001L, R1, ACTION);

        aggregated(R1, DAY1, 5, 1);
        aggregated(R1, DAY1, 3, 1); // aggregated a second time
        aggregated(R1, DAY2, 0, null);
        aggregated(R2, DAY2, 7, 2);

        raw(R1, TEN, 2, 0);
        raw(R1, TEN.plusMinutes(5), 0, 0);
        raw(R1, TEN.plusMinutes(20), 4, 1);
        raw(R2, TEN.plusMinutes(20), 1, 0);
    }

    @Test
    void dailyCounts_takesTheHighestCountOfADayAggregatedTwice() {
        List<DailyReactionCount> counts = repository.dailyCounts(DAY1, DAY2,
                new ReactionFilter(null, List.of(COMPONENT), null, null));

        assertThat(counts).containsExactly(
                new DailyReactionCount(R1, COMPONENT, "frequency-system", DAY1, 5, 1, 2),
                new DailyReactionCount(R1, COMPONENT, "frequency-system", DAY2, 0, null, 1),
                new DailyReactionCount(R2, COMPONENT, "other-system", DAY2, 7, 2, 1));
    }

    @Test
    void dailyCounts_filtersBySystemsIgnoringCase() {
        assertThat(repository.dailyCounts(DAY1, DAY2,
                new ReactionFilter(List.of("FREQUENCY-System"), null, null, null)))
                .extracting(DailyReactionCount::reactionId).containsOnly(R1);
        assertThat(repository.dailyCounts(DAY1, DAY2,
                new ReactionFilter(List.of("FREQUENCY-System", "Other-System"), null, null, null)))
                .extracting(DailyReactionCount::reactionId).containsOnly(R1, R2);
    }

    @Test
    void dailyCounts_filtersByReaction() {
        assertThat(repository.dailyCounts(DAY1, DAY2, new ReactionFilter(null, null, List.of(R2), null)))
                .extracting(DailyReactionCount::reactionId).containsExactly(R2);
    }

    @Test
    void dailyCounts_filtersByTriggerAndByAction() {
        assertThat(repository.dailyCounts(DAY1, DAY2, new ReactionFilter(null, null, null, List.of(TRIGGER))))
                .extracting(DailyReactionCount::reactionId).containsOnly(R1);
        assertThat(repository.dailyCounts(DAY1, DAY2, new ReactionFilter(null, null, null, List.of(ACTION))))
                .extracting(DailyReactionCount::reactionId).containsOnly(R1);
    }

    @Test
    void days() {
        assertThat(repository.aggregatedDays()).hasValueSatisfying(range -> {
            assertThat(range.contains(DAY1)).isTrue();
            assertThat(range.contains(DAY2)).isTrue();
        });
        assertThat(repository.aggregatedDates(DAY1, DAY2)).containsExactlyInAnyOrder(DAY1, DAY2);
        assertThat(repository.componentsReportedOnOrAfter(DAY2)).contains(COMPONENT);
        assertThat(repository.firstRawCountDay()).hasValueSatisfying(day ->
                assertThat(day).isBeforeOrEqualTo(TEN.toLocalDate()));
    }

    @Test
    void identification() {
        assertThat(repository.identifiedAt(List.of(R1, R2)))
                .containsEntry(R1, TEN.minusDays(30).toInstant())
                .containsEntry(R2, TEN.minusDays(1).toInstant());
        assertThat(repository.identifiedAt(List.of())).isEmpty();
        assertThat(repository.identifiedComponents()).contains(new IdentifiedComponent(COMPONENT, "other-system", 2));
    }

    @Test
    void recentCounts_sumsTheReportsOfABucket() {
        Instant from = TEN.toInstant();
        List<RecentReactionCount> counts = repository.recentCounts(from, from.plus(Duration.ofHours(1)),
                Duration.ofMinutes(15), new ReactionFilter(null, List.of(COMPONENT), List.of(R1), null));

        assertThat(counts).containsExactly(
                new RecentReactionCount(R1, COMPONENT, "frequency-system", from, 2, 2, 0,
                        TEN.plusMinutes(10).toInstant(), TEN.plusMinutes(5).toInstant()),
                new RecentReactionCount(R1, COMPONENT, "frequency-system", TEN.plusMinutes(15).toInstant(), 4, 1,
                        1, TEN.plusMinutes(25).toInstant(), TEN.plusMinutes(25).toInstant()));
    }

    @Test
    void recentCounts_alignsBucketsToTheStartOfTheWindow() {
        Instant from = TEN.plusMinutes(5).toInstant();
        List<RecentReactionCount> counts = repository.recentCounts(from, from.plus(Duration.ofHours(1)),
                Duration.ofHours(1), new ReactionFilter(null, List.of(COMPONENT), null, null));

        assertThat(counts).extracting(RecentReactionCount::reactionId, RecentReactionCount::bucketStart,
                        RecentReactionCount::count)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(R1, from, 4L),
                        org.assertj.core.groups.Tuple.tuple(R2, from, 1L));
    }

    private void reaction(long id, String system, Long trigger, OffsetDateTime identifiedAt) {
        jdbc.update("INSERT INTO reaction (id, component, reaction_id, system, interface_id, identified_at) "
                + "VALUES (?, ?, ?, ?, ?, ?)", id, COMPONENT, "reaction-" + id, system, trigger, identifiedAt);
    }

    private void aggregated(long reaction, LocalDate day, int count, Integer modelVersion) {
        jdbc.update("INSERT INTO observed_reactions_aggregated (reaction_fk, component, date, count, "
                + "reaction_model_version) VALUES (?, ?, ?, ?, ?)", reaction, COMPONENT, day, count, modelVersion);
    }

    private void raw(long reaction, OffsetDateTime start, int count, int withUnidentifiedActions) {
        jdbc.update("INSERT INTO observed_reaction (id, reaction_fk, idempotence_id, timeframe_start, timeframe_end, "
                        + "observation_date, count, observations_with_unidentified_actions) "
                        + "VALUES (nextval('observed_reaction_sequence'), ?, ?, ?, ?, ?, ?, ?)",
                reaction, "idempotence-" + reaction + "-" + start, start, start.plusMinutes(5), start.toLocalDate(),
                count, withUnidentifiedActions);
    }
}
