package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.GraphNavigator;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.DailyReactionCount;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.RecentReactionCount;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.Aggregation;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.Change;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.ChangeContext;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.ChangeKind;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.DayCount;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.Frequencies;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.GroupBy;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.RecentEntry;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Graph;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Message;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.SemanticType;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Trigger;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class CountQueriesTest {

    private static final LocalDate D1 = LocalDate.of(2026, 11, 1);
    private static final Function<Instant, OffsetDateTime> UTC = instant -> instant == null ? null
            : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);

    private final GraphNavigator navigator = TestGraph.navigator();

    @Test
    void frequencies_tellReportedZerosFromDaysWithoutReport() {
        List<DailyReactionCount> counts = List.of(
                count(11, "order-service", D1, 4, 2),
                count(11, "order-service", D1.plusDays(1), 0, 1));
        TreeSet<LocalDate> aggregated = new TreeSet<>(List.of(D1, D1.plusDays(1), D1.plusDays(2)));

        Frequencies frequencies = CountQueries.frequencies(navigator, counts, aggregated, D1, D1.plusDays(3),
                Aggregation.DAILY, GroupBy.REACTION);

        assertThat(frequencies.missingDays()).containsExactly(D1.plusDays(3));
        assertThat(frequencies.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.key()).isEqualTo("R11");
            assertThat(entry.reaction().status()).isEqualTo("ACTIVE");
            assertThat(entry.value()).isEqualTo(4.0);
            assertThat(entry.daysCounted()).isEqualTo(1);
            assertThat(entry.daysReportedZero()).isEqualTo(1);
            assertThat(entry.daysNotReported()).isEqualTo(1);
            assertThat(entry.days()).extracting(DayCount::state)
                    .containsExactly("COUNTED", "REPORTED_ZERO", "NOT_REPORTED");
        });
        assertThat(frequencies.caveats()).extracting(CountQueries.Caveat::code)
                .containsExactly(CountQueries.DUPLICATE_AGGREGATION);
    }

    @Test
    void frequencies_medianOverReportedDays() {
        List<DailyReactionCount> counts = List.of(
                count(11, "order-service", D1, 4, 1),
                count(11, "order-service", D1.plusDays(1), 0, 1));
        TreeSet<LocalDate> aggregated = new TreeSet<>(List.of(D1, D1.plusDays(1), D1.plusDays(2)));

        Frequencies frequencies = CountQueries.frequencies(navigator, counts, aggregated, D1, D1.plusDays(2),
                Aggregation.MEDIAN, GroupBy.REACTION);

        assertThat(frequencies.entries().getFirst().value()).isEqualTo(2.0);
        assertThat(frequencies.entries().getFirst().days()).isNull();
        assertThat(frequencies.caveats()).isEmpty();
    }

    @Test
    void frequencies_groupByComponentSumsTheReactionsPerDay() {
        List<DailyReactionCount> counts = List.of(
                count(12, "billing-service", D1, 4, 1),
                count(14, "billing-service", D1, 6, 1),
                count(11, "order-service", D1, 3, 1));

        Frequencies frequencies = CountQueries.frequencies(navigator, counts, new TreeSet<>(List.of(D1)), D1, D1,
                Aggregation.MAX, GroupBy.COMPONENT);

        assertThat(frequencies.entries()).extracting(e -> e.key() + "=" + e.value() + "/" + e.reactions())
                .containsExactly("billing-service=10.0/2", "order-service=3.0/1");
    }

    @Test
    void frequencies_groupBySystemKeepsReactionsWithoutSystem() {
        List<DailyReactionCount> counts = List.of(
                new DailyReactionCount(12, "billing-service", null, D1, 4, 1, 1),
                new DailyReactionCount(11, "order-service", "orders", D1, 4, 1, 1));

        Frequencies frequencies = CountQueries.frequencies(navigator, counts, new TreeSet<>(List.of(D1)), D1, D1,
                Aggregation.SUM, GroupBy.SYSTEM);

        assertThat(frequencies.entries()).extracting(CountQueries.FrequencyEntry::key).containsExactly("orders", null);
    }

    @Test
    void recent_groupBySystemKeepsReactionsWithoutSystem() {
        Instant start = Instant.parse("2026-12-04T08:00:00Z");
        Instant end = start.plus(Duration.ofMinutes(5));
        List<RecentReactionCount> counts = List.of(
                new RecentReactionCount(12, "billing-service", null, start, 2, 1, 0, end, end),
                new RecentReactionCount(11, "order-service", "orders", start, 2, 1, 0, end, end));

        List<RecentEntry> entries = CountQueries.recent(navigator, counts, GroupBy.SYSTEM, Duration.ofMinutes(15),
                start.plus(Duration.ofHours(1)), start.plus(Duration.ofHours(1)), UTC);

        assertThat(entries).extracting(RecentEntry::key).containsExactly("orders", null);
    }

    @Test
    void frequencies_groupBySystemIgnoresCaseAndShowsTheSpellingOfMostReactions() {
        List<DailyReactionCount> counts = List.of(
                new DailyReactionCount(11, "a-service", "wvs", D1, 4, 1, 1),
                new DailyReactionCount(12, "a-service", "wvs", D1, 2, 1, 1),
                new DailyReactionCount(13, "b-service", "WVS", D1, 1, 1, 1));

        Frequencies frequencies = CountQueries.frequencies(navigator, counts, new TreeSet<>(List.of(D1)), D1, D1,
                Aggregation.SUM, GroupBy.SYSTEM);

        assertThat(frequencies.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.key()).isEqualTo("wvs");
            assertThat(entry.system()).isEqualTo("wvs");
            assertThat(entry.reactions()).isEqualTo(3);
            assertThat(entry.value()).isEqualTo(7.0);
        });
    }

    @Test
    void recent_groupBySystemIgnoresCase() {
        Instant start = Instant.parse("2026-12-04T08:00:00Z");
        Instant end = start.plus(Duration.ofMinutes(5));
        List<RecentReactionCount> counts = List.of(
                new RecentReactionCount(11, "a-service", "WVS", start, 2, 1, 0, end, end),
                new RecentReactionCount(12, "b-service", "wvs", start, 3, 1, 0, end, end));

        List<RecentEntry> entries = CountQueries.recent(navigator, counts, GroupBy.SYSTEM, Duration.ofMinutes(15),
                start.plus(Duration.ofHours(1)), start.plus(Duration.ofHours(1)), UTC);

        // One reaction each: the tie goes to the first spelling in natural order, capitals first
        assertThat(entries).singleElement().satisfies(entry -> {
            assertThat(entry.key()).isEqualTo("WVS");
            assertThat(entry.total()).isEqualTo(5);
            assertThat(entry.reactions()).isEqualTo(2);
        });
    }

    @Test
    void frequencies_warnOfAChangedModelVersion() {
        List<DailyReactionCount> counts = List.of(
                new DailyReactionCount(11, "order-service", "orders", D1, 4, 1, 1),
                new DailyReactionCount(11, "order-service", "orders", D1.plusDays(1), 4, 2, 1));

        Frequencies frequencies = CountQueries.frequencies(navigator, counts,
                new TreeSet<>(List.of(D1, D1.plusDays(1))), D1, D1.plusDays(1), Aggregation.SUM, GroupBy.REACTION);

        assertThat(frequencies.caveats()).singleElement().satisfies(caveat -> {
            assertThat(caveat.code()).isEqualTo(CountQueries.MODEL_VERSION_CHANGED);
            assertThat(caveat.dates()).containsExactly(D1.plusDays(1));
        });
    }

    @Test
    void recent_marksIncompleteBuckets() {
        Instant start = Instant.parse("2026-12-04T08:00:00Z");
        Duration bucket = Duration.ofMinutes(15);
        List<RecentReactionCount> counts = List.of(
                new RecentReactionCount(11, "order-service", "orders", start, 5, 3, 0,
                        start.plus(Duration.ofMinutes(15)), start.plus(Duration.ofMinutes(10))),
                new RecentReactionCount(11, "order-service", "orders", start.plus(bucket), 0, 1, 0,
                        start.plus(Duration.ofMinutes(20)), null));

        List<RecentEntry> entries = CountQueries.recent(navigator, counts, GroupBy.REACTION, bucket,
                start.plus(Duration.ofMinutes(22)), start.plus(Duration.ofMinutes(22)), UTC);

        assertThat(entries).singleElement().satisfies(entry -> {
            assertThat(entry.total()).isEqualTo(5);
            assertThat(entry.lastReportAt()).isEqualTo(UTC.apply(start.plus(Duration.ofMinutes(20))));
            assertThat(entry.lastCountedAt()).isEqualTo(UTC.apply(start.plus(Duration.ofMinutes(10))));
            assertThat(entry.buckets()).extracting(CountQueries.Bucket::partial).containsExactly(false, true);
            assertThat(entry.buckets()).extracting(CountQueries.Bucket::reports).containsExactly(3L, 1L);
        });
    }

    @Test
    void changes_findStoppedNewAndResumedReactions() {
        // R21 and R22 have the same trigger in component c: R21 stopped on the day R22 started.
        Message trigger = new Message(30, "ch.example.Ping", null, SemanticType.EVENT);
        Reaction r21 = Reaction.builder().id(21).component("c").system("s").build();
        Reaction r22 = Reaction.builder().id(22).component("c").system("s").build();
        GraphNavigator changed = GraphNavigator.of(new Graph(List.of(trigger, r21, r22),
                List.of(new Trigger(trigger, r21, null), new Trigger(trigger, r22, null))));
        LocalDate since = D1.plusDays(9);
        List<DailyReactionCount> counts = new ArrayList<>();
        for (int day = 0; day < 9; day++) {
            counts.add(new DailyReactionCount(21, "c", "s", D1.plusDays(day), 10, 1, 1));
        }
        for (int day = 9; day < 14; day++) {
            counts.add(new DailyReactionCount(21, "c", "s", D1.plusDays(day), 0, null, 1));
            counts.add(new DailyReactionCount(22, "c", "s", D1.plusDays(day), 10, 2, 1));
        }
        counts.add(new DailyReactionCount(23, "c", "s", D1.plusDays(11), 2, 1, 1));
        // silent for up to 6 days before: its last count is not overdue yet
        counts.add(new DailyReactionCount(24, "c", "s", D1, 1, 1, 1));
        counts.add(new DailyReactionCount(24, "c", "s", D1.plusDays(1), 1, 1, 1));
        counts.add(new DailyReactionCount(24, "c", "s", D1.plusDays(7), 1, 1, 1));
        Instant startOfSince = since.atStartOfDay(ZoneOffset.UTC).toInstant();
        Map<Long, Instant> identifiedAt = Map.of(22L, startOfSince.plusSeconds(60),
                23L, startOfSince.minus(Duration.ofDays(60)));

        assertThat(CountQueries.firstCountedSince(counts, since)).containsExactlyInAnyOrder(22L, 23L);

        List<Change> changes = CountQueries.changes(changed, counts, new ChangeContext(since, D1.plusDays(13), 3,
                EnumSet.allOf(ChangeKind.class), Set.of("c"), identifiedAt, UTC, startOfSince));

        assertThat(changes).extracting(change -> change.kind() + ":" + change.reaction().id())
                .containsExactly("STOPPED:R21", "NEW:R22", "RESUMED:R23");
        Change stopped = changes.get(0);
        assertThat(stopped.lastCounted()).isEqualTo(D1.plusDays(8));
        assertThat(stopped.daysCountedBefore()).isEqualTo(9);
        assertThat(stopped.medianBefore()).isEqualTo(10.0);
        assertThat(stopped.usualGapDays()).isEqualTo(1);
        assertThat(stopped.componentStillReporting()).isTrue();
        assertThat(changes.get(1).possibleRenameOf()).containsExactly("R21");
        assertThat(changes.get(1).identifiedAt()).isEqualTo(UTC.apply(startOfSince.plusSeconds(60)));
        assertThat(changes.get(2).possibleRenameOf()).isNull();
    }

    @Test
    void changes_reportReplacedReactionsWithTheirSuccessors() {
        LocalDate since = D1.plusDays(5);
        List<DailyReactionCount> counts = new ArrayList<>();
        for (int day = 0; day < 5; day++) {
            counts.add(new DailyReactionCount(14, "billing-service", "billing", D1.plusDays(day), 3, 1, 1));
        }
        counts.add(new DailyReactionCount(14, "billing-service", "billing", D1.plusDays(8), 0, null, 1));

        List<Change> changes = CountQueries.changes(navigator, counts, new ChangeContext(since, D1.plusDays(8), 3,
                EnumSet.of(ChangeKind.REPLACED), Set.of(), Map.of(), UTC, Instant.EPOCH));

        assertThat(changes).singleElement().satisfies(change -> {
            assertThat(change.kind()).isEqualTo("REPLACED");
            assertThat(change.successors()).containsExactly(new ReactionLink("R12", "ACTIVE"));
            assertThat(change.componentStillReporting()).isFalse();
            assertThat(change.trigger().id()).isEqualTo("I2");
        });
    }

    @Test
    void usualGap() {
        assertThat(CountQueries.usualGap(new TreeSet<>(List.of(D1)))).isEqualTo(1);
        assertThat(CountQueries.usualGap(new TreeSet<>(List.of(D1, D1.plusDays(2), D1.plusDays(7))))).isEqualTo(5);
    }

    @Test
    void median() {
        assertThat(CountQueries.median(List.of(5L, 1L, 3L))).isEqualTo(3.0);
        assertThat(CountQueries.median(List.of(4L, 1L))).isEqualTo(2.5);
        assertThat(CountQueries.median(List.of())).isZero();
    }

    private static DailyReactionCount count(long reaction, String component, LocalDate day, long count, int rows) {
        return new DailyReactionCount(reaction, component, "x", day, count, count > 0 ? 1 : null, rows);
    }
}
