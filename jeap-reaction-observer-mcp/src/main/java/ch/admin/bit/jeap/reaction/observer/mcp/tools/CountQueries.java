package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.GraphNavigator;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.DailyReactionCount;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.RecentReactionCount;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Interface;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.ReactionStatus;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.ToLongFunction;

/**
 * The answers of the count tools, computed from the counts read from the database and the graph. Free of MCP, Spring
 * and the database, so that they can be tested with counts built in the test.
 */
public final class CountQueries {

    private CountQueries() {
    }

    public enum Aggregation {SUM, MEDIAN, MAX, DAILY}

    public enum GroupBy {REACTION, COMPONENT, SYSTEM}

    public enum DayState {
        /** Counted with a count above zero. */
        COUNTED,
        /** Reported, but with a count of zero: the component ran and the reaction did not occur. */
        REPORTED_ZERO,
        /** Not reported on a day other reactions were aggregated on: the component did not report it at all. */
        NOT_REPORTED
    }

    public enum ChangeKind {STOPPED, REPLACED, NEW, RESUMED}

    /** A hint that a number may not mean what it seems to. */
    public record Caveat(String code, String message, List<LocalDate> dates) {
    }

    static final String DUPLICATE_AGGREGATION = "DUPLICATE_AGGREGATION";
    static final String MODEL_VERSION_CHANGED = "MODEL_VERSION_CHANGED";

    // The key of a group: null when grouped by system, for the reactions of components that report no system
    private static final Comparator<String> KEYS = Comparator.nullsLast(Comparator.naturalOrder());

    // ---------------------------------------------------------------------------------------------------------------
    // get_reaction_frequencies
    // ---------------------------------------------------------------------------------------------------------------

    public record DayCount(LocalDate date, String state, long count, Integer modelVersion) {
    }

    /**
     * The frequency of a reaction, of the reactions of a component or of a system within the window.
     *
     * @param key              the reaction id, the component or the system
     * @param reaction         the reaction, when grouped by reaction
     * @param reactions        the number of reactions in the group
     * @param value            the sum, the median or the maximum of the daily counts; with DAILY the sum
     * @param daysCounted      days with a count above zero
     * @param daysReportedZero days reported with a count of zero
     * @param daysNotReported  days other reactions were aggregated on, but not these
     * @param days             the daily counts, only with DAILY
     */
    public record FrequencyEntry(String key, ReactionRef reaction, String component, String system, int reactions,
                                 double value, int daysCounted, int daysReportedZero, int daysNotReported,
                                 List<DayCount> days) {
    }

    public record Frequencies(List<FrequencyEntry> entries, List<LocalDate> missingDays, List<Caveat> caveats) {
    }

    static Frequencies frequencies(GraphNavigator navigator, List<DailyReactionCount> counts,
                                   SortedSet<LocalDate> aggregatedDates, LocalDate from, LocalDate to,
                                   Aggregation aggregation, GroupBy groupBy) {
        Map<String, List<DailyReactionCount>> groups = new LinkedHashMap<>();
        for (DailyReactionCount count : counts) {
            groups.computeIfAbsent(groupKey(groupBy, count.reactionId(), count.component(), count.system()),
                    key -> new ArrayList<>()).add(count);
        }
        List<FrequencyEntry> entries = new ArrayList<>();
        for (Map.Entry<String, List<DailyReactionCount>> group : groups.entrySet()) {
            entries.add(frequency(navigator, group.getKey(), group.getValue(), aggregatedDates, aggregation,
                    groupBy));
        }
        entries.sort(Comparator.comparingDouble(FrequencyEntry::value).reversed()
                .thenComparing(FrequencyEntry::key, KEYS));

        List<LocalDate> missingDays = from.datesUntil(to.plusDays(1))
                .filter(day -> !aggregatedDates.contains(day))
                .toList();
        return new Frequencies(entries, missingDays, caveats(counts));
    }

    private static FrequencyEntry frequency(GraphNavigator navigator, String key, List<DailyReactionCount> counts,
                                            SortedSet<LocalDate> aggregatedDates, Aggregation aggregation,
                                            GroupBy groupBy) {
        TreeMap<LocalDate, List<DailyReactionCount>> byDay = new TreeMap<>();
        counts.forEach(count -> byDay.computeIfAbsent(count.date(), day -> new ArrayList<>()).add(count));
        List<DayCount> days = new ArrayList<>();
        List<Long> reported = new ArrayList<>();
        int counted = 0;
        int zero = 0;
        int notReported = 0;
        for (LocalDate day : aggregatedDates) {
            List<DailyReactionCount> ofDay = byDay.get(day);
            if (ofDay == null) {
                notReported++;
                days.add(new DayCount(day, DayState.NOT_REPORTED.name(), 0, null));
                continue;
            }
            long sum = ofDay.stream().mapToLong(DailyReactionCount::count).sum();
            Integer modelVersion = ofDay.stream().map(DailyReactionCount::modelVersion).filter(Objects::nonNull)
                    .max(Integer::compare).orElse(null);
            reported.add(sum);
            if (sum > 0) {
                counted++;
            } else {
                zero++;
            }
            days.add(new DayCount(day, (sum > 0 ? DayState.COUNTED : DayState.REPORTED_ZERO).name(), sum,
                    modelVersion));
        }
        double value = switch (aggregation) {
            case SUM, DAILY -> reported.stream().mapToLong(Long::longValue).sum();
            case MAX -> reported.stream().mapToLong(Long::longValue).max().orElse(0);
            case MEDIAN -> median(reported);
        };
        DailyReactionCount any = counts.getFirst();
        Set<Long> reactionIds = new HashSet<>();
        counts.forEach(count -> reactionIds.add(count.reactionId()));
        ReactionRef reaction = groupBy == GroupBy.REACTION ? reactionRef(navigator, any) : null;
        String component = groupBy == GroupBy.SYSTEM ? null : any.component();
        String system = groupBy == GroupBy.SYSTEM
                ? systemSpelling(counts, DailyReactionCount::reactionId, DailyReactionCount::system) : any.system();
        return new FrequencyEntry(groupBy == GroupBy.SYSTEM ? system : key, reaction, component, system,
                reactionIds.size(), value, counted, zero, notReported, aggregation == Aggregation.DAILY ? days : null);
    }

    /**
     * The key of the group of a count. Systems are grouped ignoring case, as the system parameter matches them:
     * otherwise a system that some of its components report in capitals would be split into two groups.
     */
    private static String groupKey(GroupBy groupBy, long reactionId, String component, String system) {
        return switch (groupBy) {
            case REACTION -> Ids.reaction(reactionId);
            case COMPONENT -> component;
            case SYSTEM -> system == null ? null : system.toLowerCase(Locale.ROOT);
        };
    }

    /** The spelling of the system of a group that most of its reactions report, the first in natural order on a tie. */
    private static <T> String systemSpelling(List<T> counts, ToLongFunction<T> reactionId, Function<T, String> system) {
        Map<String, Set<Long>> reactionsBySpelling = new TreeMap<>();
        for (T count : counts) {
            String spelling = system.apply(count);
            if (spelling != null) {
                reactionsBySpelling.computeIfAbsent(spelling, s -> new HashSet<>()).add(reactionId.applyAsLong(count));
            }
        }
        String preferred = null;
        int most = 0;
        for (Map.Entry<String, Set<Long>> spelling : reactionsBySpelling.entrySet()) {
            if (spelling.getValue().size() > most) {
                preferred = spelling.getKey();
                most = spelling.getValue().size();
            }
        }
        return preferred;
    }

    private static List<Caveat> caveats(List<DailyReactionCount> counts) {
        List<Caveat> caveats = new ArrayList<>();
        SortedSet<LocalDate> duplicated = new TreeSet<>();
        counts.stream().filter(count -> count.rows() > 1).forEach(count -> duplicated.add(count.date()));
        if (!duplicated.isEmpty()) {
            caveats.add(new Caveat(DUPLICATE_AGGREGATION, "These days were aggregated more than once. The highest "
                    + "count of each day is used, which can undercount a day whose raw counts were partly removed "
                    + "between the aggregations.", List.copyOf(duplicated)));
        }
        Map<Long, TreeMap<LocalDate, Integer>> versions = new LinkedHashMap<>();
        counts.stream().filter(count -> count.modelVersion() != null && count.count() > 0).forEach(count ->
                versions.computeIfAbsent(count.reactionId(), id -> new TreeMap<>())
                        .put(count.date(), count.modelVersion()));
        SortedSet<LocalDate> changedOn = new TreeSet<>();
        for (TreeMap<LocalDate, Integer> ofReaction : versions.values()) {
            Integer previous = null;
            for (Map.Entry<LocalDate, Integer> day : ofReaction.entrySet()) {
                if (previous != null && !previous.equals(day.getValue())) {
                    changedOn.add(day.getKey());
                }
                previous = day.getValue();
            }
        }
        if (!changedOn.isEmpty()) {
            caveats.add(new Caveat(MODEL_VERSION_CHANGED, "The reaction model version of a reaction changed within "
                    + "the window, on these days. A reaction observed by another model version can be counted as a "
                    + "separate reaction (see the predecessors in get_reaction_graph), so the counts of one "
                    + "behaviour may be split.", List.copyOf(changedOn)));
        }
        return caveats;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // get_recent_counts
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * The raw counts of a bucket.
     *
     * @param partial true when the bucket is not complete yet: it ends after the end of the window or after now, or
     *                not every report for it may have arrived
     */
    public record Bucket(OffsetDateTime start, long count, long reports, long withUnidentifiedActions,
                         boolean partial) {
    }

    /**
     * @param lastReportAt  the end of the latest reporting interval within the window
     * @param lastCountedAt the end of the latest reporting interval with a count above zero within the window
     */
    public record RecentEntry(String key, ReactionRef reaction, String component, String system, int reactions,
                              long total, OffsetDateTime lastReportAt, OffsetDateTime lastCountedAt,
                              List<Bucket> buckets) {
    }

    static List<RecentEntry> recent(GraphNavigator navigator, List<RecentReactionCount> counts, GroupBy groupBy,
                                    Duration bucket, Instant to, Instant now, Function<Instant, OffsetDateTime> at) {
        Map<String, List<RecentReactionCount>> groups = new LinkedHashMap<>();
        for (RecentReactionCount count : counts) {
            groups.computeIfAbsent(groupKey(groupBy, count.reactionId(), count.component(), count.system()),
                    k -> new ArrayList<>()).add(count);
        }
        // Reports arrive after the end of their interval, so the latest interval can still be missing reports.
        Instant complete = counts.stream().map(RecentReactionCount::lastReportEnd).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(now);
        List<RecentEntry> entries = new ArrayList<>();
        for (Map.Entry<String, List<RecentReactionCount>> group : groups.entrySet()) {
            TreeMap<Instant, long[]> byBucket = new TreeMap<>();
            Set<Long> reactionIds = new HashSet<>();
            Instant lastReport = null;
            Instant lastCounted = null;
            for (RecentReactionCount count : group.getValue()) {
                reactionIds.add(count.reactionId());
                long[] sums = byBucket.computeIfAbsent(count.bucketStart(), start -> new long[3]);
                sums[0] += count.count();
                sums[1] += count.reports();
                sums[2] += count.withUnidentifiedActions();
                lastReport = latest(lastReport, count.lastReportEnd());
                lastCounted = latest(lastCounted, count.lastCountedEnd());
            }
            List<Bucket> buckets = new ArrayList<>();
            long total = 0;
            for (Map.Entry<Instant, long[]> entry : byBucket.entrySet()) {
                Instant end = entry.getKey().plus(bucket);
                boolean partial = end.isAfter(to) || end.isAfter(now) || end.isAfter(complete);
                long[] sums = entry.getValue();
                total += sums[0];
                buckets.add(new Bucket(at.apply(entry.getKey()), sums[0], sums[1], sums[2], partial));
            }
            RecentReactionCount any = group.getValue().getFirst();
            ReactionRef reaction = groupBy == GroupBy.REACTION
                    ? reactionRef(navigator, any.reactionId(), any.component(), any.system()) : null;
            String system = groupBy == GroupBy.SYSTEM
                    ? systemSpelling(group.getValue(), RecentReactionCount::reactionId, RecentReactionCount::system)
                    : any.system();
            entries.add(new RecentEntry(groupBy == GroupBy.SYSTEM ? system : group.getKey(), reaction,
                    groupBy == GroupBy.SYSTEM ? null : any.component(), system, reactionIds.size(), total,
                    at.apply(lastReport), at.apply(lastCounted), buckets));
        }
        entries.sort(Comparator.comparingLong(RecentEntry::total).reversed().thenComparing(RecentEntry::key, KEYS));
        return entries;
    }

    private static Instant latest(Instant a, Instant b) {
        if (a == null) {
            return b;
        }
        return b == null || a.isAfter(b) ? a : b;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // find_changes
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * A reaction whose occurrence changed around the given day.
     *
     * @param kind                    STOPPED, REPLACED, NEW or RESUMED
     * @param trigger                 the trigger of the reaction, if it has one in the graph
     * @param firstCounted            the first day with a count above zero within the window
     * @param lastCounted             the last day with a count above zero within the window
     * @param daysCountedBefore       the number of days with a count above zero before {@code since}
     * @param medianBefore            the median of the reported daily counts before {@code since}
     * @param usualGapDays            the longest gap between two counted days before {@code since}: how long the
     *                                reaction can be silent without having stopped
     * @param componentStillReporting for STOPPED and REPLACED: whether its component reported anything on or after
     *                                {@code since}. If not, the component itself may have stopped or stopped
     *                                reporting rather than the reaction.
     * @param identifiedAt            when the reaction was first identified
     * @param successors              for REPLACED: the reactions that presumably replace it
     * @param possibleRenameOf        for NEW: STOPPED reactions of the same component with the same trigger that
     *                                were last counted up to a day before this one was first counted
     */
    public record Change(String kind, ReactionRef reaction, InterfaceRef trigger, LocalDate firstCounted,
                         LocalDate lastCounted, int daysCountedBefore, Double medianBefore, Integer usualGapDays,
                         Boolean componentStillReporting, OffsetDateTime identifiedAt, List<ReactionLink> successors,
                         List<String> possibleRenameOf) {
    }

    /** What {@link #changes} needs to know about the reactions besides their counts. */
    record ChangeContext(LocalDate since, LocalDate lastAggregatedDay, int minPriorDays, Set<ChangeKind> kinds,
                         Set<String> componentsReportingSince, Map<Long, Instant> identifiedAt,
                         Function<Instant, OffsetDateTime> at, Instant startOfSince) {
    }

    /** The reactions that can be NEW or RESUMED, whose identification time {@link #changes} needs. */
    static Set<Long> firstCountedSince(List<DailyReactionCount> counts, LocalDate since) {
        Map<Long, LocalDate> first = new LinkedHashMap<>();
        counts.stream().filter(count -> count.count() > 0)
                .forEach(count -> first.merge(count.reactionId(), count.date(),
                        (a, b) -> a.isBefore(b) ? a : b));
        Set<Long> ids = new HashSet<>();
        first.forEach((id, day) -> {
            if (!day.isBefore(since)) {
                ids.add(id);
            }
        });
        return ids;
    }

    static List<Change> changes(GraphNavigator navigator, List<DailyReactionCount> counts, ChangeContext context) {
        Map<Long, List<DailyReactionCount>> byReaction = new LinkedHashMap<>();
        counts.forEach(count -> byReaction.computeIfAbsent(count.reactionId(), id -> new ArrayList<>()).add(count));

        List<Change> stopped = new ArrayList<>();
        List<Change> started = new ArrayList<>();
        for (List<DailyReactionCount> ofReaction : byReaction.values()) {
            classify(navigator, ofReaction, context).ifPresent(change -> {
                if (ChangeKind.valueOf(change.kind()) == ChangeKind.STOPPED
                        || ChangeKind.valueOf(change.kind()) == ChangeKind.REPLACED) {
                    stopped.add(change);
                } else {
                    started.add(change);
                }
            });
        }

        List<Change> result = new ArrayList<>();
        for (Change change : stopped) {
            if (context.kinds().contains(ChangeKind.valueOf(change.kind()))) {
                result.add(change);
            }
        }
        for (Change change : started) {
            ChangeKind kind = ChangeKind.valueOf(change.kind());
            if (!context.kinds().contains(kind)) {
                continue;
            }
            if (kind == ChangeKind.NEW) {
                change = withRenames(change, stopped);
            }
            result.add(change);
        }
        result.sort(Comparator.comparing((Change change) -> ChangeKind.valueOf(change.kind()))
                .thenComparing(Comparator.comparing((Change change) -> change.medianBefore() == null
                        ? 0.0 : change.medianBefore()).reversed())
                .thenComparing(change -> change.reaction().id()));
        return result;
    }

    private static Optional<Change> classify(GraphNavigator navigator, List<DailyReactionCount> counts,
                                             ChangeContext context) {
        LocalDate since = context.since();
        SortedSet<LocalDate> countedDays = new TreeSet<>();
        List<Long> reportedBefore = new ArrayList<>();
        for (DailyReactionCount count : counts) {
            if (count.count() > 0) {
                countedDays.add(count.date());
            }
            if (count.date().isBefore(since)) {
                reportedBefore.add(count.count());
            }
        }
        if (countedDays.isEmpty()) {
            return Optional.empty();
        }
        SortedSet<LocalDate> before = countedDays.headSet(since);
        boolean countedSince = !countedDays.tailSet(since).isEmpty();
        DailyReactionCount any = counts.getFirst();
        Optional<Reaction> inGraph = navigator.reaction(any.reactionId());
        ReactionRef reaction = inGraph.map(ReactionRef::of)
                .orElseGet(() -> ReactionRef.known(any.reactionId(), any.component(), any.system()));
        InterfaceRef trigger = inGraph.flatMap(navigator::triggerOf).map(InterfaceRef::of).orElse(null);
        Double medianBefore = reportedBefore.isEmpty() ? null : median(reportedBefore);

        if (!countedSince) {
            if (before.size() < context.minPriorDays()) {
                return Optional.empty();
            }
            int usualGap = usualGap(before);
            LocalDate last = before.last();
            boolean stoppedAroundSince = !last.isBefore(since.minusDays(usualGap))
                    && ChronoUnit.DAYS.between(last, context.lastAggregatedDay()) > usualGap;
            if (!stoppedAroundSince) {
                return Optional.empty();
            }
            boolean superseded = inGraph.map(r -> r.status() == ReactionStatus.SUPERSEDED).orElse(false);
            List<ReactionLink> successors = superseded
                    ? inGraph.map(r -> navigator.successorsOf(r).stream().map(ReactionLink::of).toList())
                    .orElse(List.of())
                    : null;
            return Optional.of(new Change((superseded ? ChangeKind.REPLACED : ChangeKind.STOPPED).name(), reaction,
                    trigger, countedDays.first(), last, before.size(), medianBefore, usualGap,
                    context.componentsReportingSince().contains(any.component()), null, successors, null));
        }
        if (!before.isEmpty()) {
            return Optional.empty();
        }
        Instant identified = context.identifiedAt().get(any.reactionId());
        ChangeKind kind = identified != null && identified.isBefore(context.startOfSince())
                ? ChangeKind.RESUMED : ChangeKind.NEW;
        return Optional.of(new Change(kind.name(), reaction, trigger, countedDays.first(), countedDays.last(), 0,
                medianBefore, null, null, context.at().apply(identified), null, null));
    }

    private static Change withRenames(Change change, List<Change> stopped) {
        List<String> renames = stopped.stream()
                .filter(old -> ChangeKind.valueOf(old.kind()) == ChangeKind.STOPPED)
                .filter(old -> Objects.equals(old.reaction().component(), change.reaction().component()))
                .filter(old -> old.trigger() != null && change.trigger() != null
                        && old.trigger().id().equals(change.trigger().id()))
                .filter(old -> {
                    long days = ChronoUnit.DAYS.between(old.lastCounted(), change.firstCounted());
                    return days >= 0 && days <= 1;
                })
                .map(old -> old.reaction().id())
                .toList();
        return new Change(change.kind(), change.reaction(), change.trigger(), change.firstCounted(),
                change.lastCounted(), change.daysCountedBefore(), change.medianBefore(), change.usualGapDays(),
                change.componentStillReporting(), change.identifiedAt(), change.successors(),
                renames.isEmpty() ? null : renames);
    }

    /** The longest gap in days between two consecutive counted days, at least 1. */
    static int usualGap(SortedSet<LocalDate> countedDays) {
        long gap = 1;
        LocalDate previous = null;
        for (LocalDate day : countedDays) {
            if (previous != null) {
                gap = Math.max(gap, ChronoUnit.DAYS.between(previous, day));
            }
            previous = day;
        }
        return (int) gap;
    }

    static Set<ChangeKind> kinds(Collection<String> names) {
        Set<ChangeKind> kinds = EnumSet.noneOf(ChangeKind.class);
        for (String name : names) {
            kinds.add(ToolParameters.choice("kinds", name, ChangeKind.class, null));
        }
        return kinds;
    }

    // ---------------------------------------------------------------------------------------------------------------

    static double median(List<Long> values) {
        if (values.isEmpty()) {
            return 0;
        }
        List<Long> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(middle) : (sorted.get(middle - 1) + sorted.get(middle)) / 2.0;
    }

    private static ReactionRef reactionRef(GraphNavigator navigator, DailyReactionCount count) {
        return reactionRef(navigator, count.reactionId(), count.component(), count.system());
    }

    private static ReactionRef reactionRef(GraphNavigator navigator, long id, String component, String system) {
        return navigator.reaction(id).map(ReactionRef::of)
                .orElseGet(() -> ReactionRef.known(id, component, system));
    }

    /** The interface ids of a count filter. */
    static List<Long> interfaceIds(List<Interface> interfaces) {
        return interfaces == null ? null : interfaces.stream().map(Interface::id).toList();
    }
}
