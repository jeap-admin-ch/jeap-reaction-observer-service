package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.mcp.McpToolException;
import ch.admin.bit.jeap.reaction.observer.domain.GraphNavigator;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.DailyReactionCount;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.DayRange;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.ReactionFilter;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.ReactionFrequencyRepository;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.RecentReactionCount;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Interface;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.Aggregation;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.Caveat;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.Change;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.ChangeContext;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.ChangeKind;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.FrequencyEntry;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.Frequencies;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.GroupBy;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.CountQueries.RecentEntry;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import static ch.admin.bit.jeap.reaction.observer.mcp.tools.ToolErrorCodes.WINDOW_NOT_AVAILABLE;

/**
 * MCP tools answering how often reactions occurred on the stage: the daily counts of the statistics window, the raw
 * counts of today, and the reactions that stopped or started around a day. They read the database within a
 * read-only transaction with a timeout ({@link ReadTransactions}). Every one of them takes the stage as a required
 * parameter, so that a number is never read as the one of another stage. Authorized like the other tools, see
 * {@link McpToolAccess}.
 */
@Component
@McpToolAccess
public class ReactionCountMcpTools {

    public static final String GET_REACTION_FREQUENCIES = "get_reaction_frequencies";
    public static final String GET_RECENT_COUNTS = "get_recent_counts";
    public static final String FIND_CHANGES = "find_changes";

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 200;
    static final int RECENT_DEFAULT_LIMIT = 20;
    static final int RECENT_MAX_LIMIT = 100;
    static final Duration MAX_RECENT_WINDOW = Duration.ofHours(48);

    private static final String STAGE_DESCRIPTION = """
            The stage the question is about, e.g. PROD. Required: every stage has its own reaction observer, and \
            this server answers for its own stage only (source.stage, get_observer_status).""";
    private static final String SYSTEM_DESCRIPTION = """
            Only reactions of this system, as named in the architecture repository, matched ignoring case; several \
            systems comma-separated (at most 50).""";
    private static final String COMPONENT_DESCRIPTION = """
            Only reactions of this component, matched exactly; several components comma-separated (at most 50).""";
    private static final String REACTION_DESCRIPTION = """
            Only this reaction, e.g. R201; several reactions comma-separated, e.g. R201,R305 (at most 50).""";
    private static final String INTERFACE_DESCRIPTION = """
            Only reactions triggered by or acting on this interface: its id (I14), its FQN as reported or the name \
            of a message type, which stands for all its variants. A message sent on several Kafka topics is one \
            interface per topic; its FQN and its message type stand for all of them.""";
    private static final String INTERFACE_TYPE_DESCRIPTION = """
            The observation type of interfaceRef, e.g. event, command or http_request, when the name is ambiguous. \
            Only together with interfaceRef.""";
    private static final String GROUP_BY_DESCRIPTION = """
            REACTION (default), COMPONENT or SYSTEM: sum the counts of the reactions of a component or a system \
            per day before aggregating. Systems are grouped ignoring case.""";
    private static final String RECENT_GROUP_BY_DESCRIPTION = """
            REACTION (default), COMPONENT or SYSTEM: sum the counts of the reactions of a component or a system \
            per bucket. Systems are grouped ignoring case.""";
    private static final String OFFSET_DESCRIPTION = "Number of entries to skip. Default 0.";
    private static final String PAGING = """
             The result is paginated: total is the number of all entries; while nextOffset is set, call again with \
            offset=nextOffset to get the next page.""";
    private static final String COUNT_FACTS = """
             A count is how often a reaction was executed, as reported by the instances of its component; a day \
            is a day in source.timeZone. Counts are observations of this stage, which may be incomplete: a \
            component that does not report is not counted.""";

    private final GraphView graphView;
    private final SubjectResolver resolver;
    private final SourceProvider sources;
    private final ReactionFrequencyRepository repository;
    private final ReadTransactions transactions;
    private final McpStage stage;
    private final ToolClock clock;
    private final RawCountWindow rawCountWindow;

    ReactionCountMcpTools(GraphView graphView, SubjectResolver resolver, SourceProvider sources,
                          ReactionFrequencyRepository repository, ReadTransactions transactions, McpStage stage,
                          ToolClock clock, RawCountWindow rawCountWindow) {
        this.graphView = graphView;
        this.resolver = resolver;
        this.sources = sources;
        this.repository = repository;
        this.transactions = transactions;
        this.stage = stage;
        this.clock = clock;
        this.rawCountWindow = rawCountWindow;
    }

    /** The reactions a count tool was asked about, as resolved. */
    public record CountFilter(String system, String component, String reaction, List<InterfaceRef> interfaces) {
    }

    public record FrequencyQuery(String stage, LocalDate from, LocalDate to, String aggregation, String groupBy,
                                 CountFilter filter) {
    }

    public record FrequencyResult(Source source, FrequencyQuery query, List<LocalDate> missingDays,
                                  List<Caveat> caveats, long total, List<FrequencyEntry> entries, Long nextOffset) {
    }

    public record RecentQuery(String stage, OffsetDateTime from, OffsetDateTime to, String bucket, String groupBy,
                              CountFilter filter) {
    }

    public record RecentResult(Source source, RecentQuery query, long total, List<RecentEntry> entries,
                               Long nextOffset) {
    }

    public record ChangeQuery(String stage, LocalDate since, List<String> kinds, int minPriorDays,
                              CountFilter filter) {
    }

    public record ChangesResult(Source source, ChangeQuery query, long total, List<Change> changes,
                                Long nextOffset) {
    }

    @McpTool(name = GET_REACTION_FREQUENCIES, title = "Get reaction frequencies",
            description = """
                    Returns how often reactions occurred per day between from and to (both inclusive): the SUM, \
                    the MEDIAN or the MAX of the daily counts, or the DAILY counts themselves, per reaction, \
                    component or system. The window has to lie within the days with daily counts \
                    (source.aggregatedDays, about the last 30 days up to yesterday; get_observer_status tells \
                    them); today's counts are in get_recent_counts. Every entry tells on how many days it was \
                    COUNTED (above zero), REPORTED_ZERO (the component reported, the reaction did not occur) and \
                    NOT_REPORTED (no count on a day other reactions were counted): a day without a count is not a \
                    day with zero executions. The MEDIAN is taken over the reported days. missingDays are days \
                    in the window without any daily count, e.g. because the aggregation did not run. caveats \
                    warn of days aggregated twice and of reactions whose reaction model version changed, which \
                    splits one behaviour into several reactions. Entries are ordered by value, highest first.\
                    """ + COUNT_FACTS + PAGING,
            annotations = @McpTool.McpAnnotations(title = "Get reaction frequencies", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    @SuppressWarnings("java:S107")
    public FrequencyResult getReactionFrequencies(
            @McpToolParam(description = STAGE_DESCRIPTION) String stage,
            @McpToolParam(description = "First day of the window, e.g. 2026-11-01.") String from,
            @McpToolParam(description = "Last day of the window, inclusive, e.g. 2026-11-30.") String to,
            @McpToolParam(description = "SUM, MEDIAN, MAX or DAILY.") String aggregation,
            @McpToolParam(required = false, description = GROUP_BY_DESCRIPTION) String groupBy,
            @McpToolParam(required = false, description = SYSTEM_DESCRIPTION) String system,
            @McpToolParam(required = false, description = COMPONENT_DESCRIPTION) String component,
            @McpToolParam(required = false, description = REACTION_DESCRIPTION) String reaction,
            @McpToolParam(required = false, description = INTERFACE_DESCRIPTION) String interfaceRef,
            @McpToolParam(required = false, description = INTERFACE_TYPE_DESCRIPTION) String interfaceType,
            @McpToolParam(required = false, description = OFFSET_DESCRIPTION) Integer offset,
            @McpToolParam(required = false, description = "Maximum number of entries to return, 1 to " + MAX_LIMIT
                    + ". Default " + DEFAULT_LIMIT + ".") Integer limit) {
        String stageName = checkedStage(stage);
        LocalDate fromDay = ToolParameters.date("from", from);
        LocalDate toDay = ToolParameters.date("to", to);
        if (toDay.isBefore(fromDay)) {
            throw ToolParameters.invalid("Parameter 'to' must not be before 'from'.");
        }
        Aggregation how = ToolParameters.choice("aggregation", aggregation, Aggregation.class, null);
        GroupBy by = ToolParameters.choice("groupBy", groupBy, GroupBy.class, GroupBy.REACTION);
        long first = ToolParameters.offset(offset);
        int max = ToolParameters.limit(limit, DEFAULT_LIMIT, MAX_LIMIT);

        GraphView.Indexed current = graphView.current();
        GraphNavigator navigator = current.navigator();

        record Read(Filter filter, Optional<DayRange> aggregatedDays, Set<LocalDate> dates,
                    List<DailyReactionCount> counts) {
        }
        Read read = transactions.read(() -> {
            Filter filter = filter(navigator, system, component, reaction, interfaceRef, interfaceType);
            Optional<DayRange> aggregatedDays = clock.daysOver(repository.aggregatedDays());
            requireWithin(aggregatedDays, fromDay, toDay);
            return new Read(filter, aggregatedDays, repository.aggregatedDates(fromDay, toDay),
                    repository.dailyCounts(fromDay, toDay, filter.repositoryFilter()));
        });
        Frequencies frequencies = CountQueries.frequencies(navigator, read.counts(), new TreeSet<>(read.dates()),
                fromDay, toDay, how, by);
        List<FrequencyEntry> page = ResultPage.slice(frequencies.entries(), first, max);
        return new FrequencyResult(sources.of(current.graph(), read.aggregatedDays().orElse(null), null),
                new FrequencyQuery(stageName, fromDay, toDay, how.name(), by.name(), read.filter().echo()),
                frequencies.missingDays(), frequencies.caveats(), frequencies.entries().size(), page,
                ResultPage.nextOffset(page.size(), frequencies.entries().size(), first));
    }

    @McpTool(name = GET_RECENT_COUNTS, title = "Get recent counts",
            description = """
                    Returns the raw counts of reactions since from, which are not aggregated into daily counts \
                    yet: today's, and yesterday's until the housekeeping of the night (source.rawCountsFrom tells \
                    from when they are complete). Counts are summed into buckets of 5m, 15m or 1h, aligned to from, per \
                    reaction, component or system. A bucket has the count, the number of reports (one per \
                    instance and reporting interval, so a bucket with reports and a count of zero is a real zero) \
                    and the executions with an action the component could not identify. A bucket without any \
                    report is left out. partial is true for a bucket that is not complete yet. lastReportAt and \
                    lastCountedAt tell when the component last reported and when the reaction was last counted. \
                    At least one of system, component, reaction and interfaceRef is required. Entries are \
                    ordered by total, highest first.""" + COUNT_FACTS + PAGING,
            annotations = @McpTool.McpAnnotations(title = "Get recent counts", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    @SuppressWarnings("java:S107")
    public RecentResult getRecentCounts(
            @McpToolParam(description = STAGE_DESCRIPTION) String stage,
            @McpToolParam(description = """
                    Start of the window, a timestamp with offset, e.g. 2026-12-04T08:00:00+01:00.""") String from,
            @McpToolParam(required = false, description = "End of the window, exclusive. Default now.") String to,
            @McpToolParam(required = false, description = "Bucket size: 5m, 15m (default) or 1h.") String bucket,
            @McpToolParam(required = false, description = RECENT_GROUP_BY_DESCRIPTION) String groupBy,
            @McpToolParam(required = false, description = SYSTEM_DESCRIPTION) String system,
            @McpToolParam(required = false, description = COMPONENT_DESCRIPTION) String component,
            @McpToolParam(required = false, description = REACTION_DESCRIPTION) String reaction,
            @McpToolParam(required = false, description = INTERFACE_DESCRIPTION) String interfaceRef,
            @McpToolParam(required = false, description = INTERFACE_TYPE_DESCRIPTION) String interfaceType,
            @McpToolParam(required = false, description = OFFSET_DESCRIPTION) Integer offset,
            @McpToolParam(required = false, description = "Maximum number of entries to return, 1 to "
                    + RECENT_MAX_LIMIT + ". Default " + RECENT_DEFAULT_LIMIT + ".") Integer limit) {
        String stageName = checkedStage(stage);
        OffsetDateTime fromTime = ToolParameters.timestamp("from", ToolParameters.required("from", from));
        OffsetDateTime toTime = ToolParameters.timestamp("to", to);
        Instant now = clock.now();
        Instant start = fromTime.toInstant();
        Instant end = toTime == null ? now : toTime.toInstant();
        if (!end.isAfter(start)) {
            throw ToolParameters.invalid("Parameter 'to' must be after 'from'.");
        }
        if (Duration.between(start, end).compareTo(MAX_RECENT_WINDOW) > 0) {
            throw ToolParameters.invalid("The window must not be longer than 48 hours; use "
                    + GET_REACTION_FREQUENCIES + " for the days before.");
        }
        Duration size = bucket(bucket);
        GroupBy by = ToolParameters.choice("groupBy", groupBy, GroupBy.class, GroupBy.REACTION);
        long first = ToolParameters.offset(offset);
        int max = ToolParameters.limit(limit, RECENT_DEFAULT_LIMIT, RECENT_MAX_LIMIT);

        GraphView.Indexed current = graphView.current();
        GraphNavigator navigator = current.navigator();

        record Read(Filter filter, Instant rawCountsFrom, Optional<DayRange> aggregatedDays,
                    List<RecentReactionCount> counts) {
        }
        Read read = transactions.read(() -> {
            Filter filter = filter(navigator, system, component, reaction, interfaceRef, interfaceType);
            if (filter.isEmpty()) {
                throw ToolParameters.invalid("Pass at least one of 'system', 'component', 'reaction' and "
                        + "'interfaceRef'.");
            }
            Instant kept = rawCountWindow.completeFrom(repository.firstRawCountDay());
            if (start.isBefore(kept)) {
                throw new McpToolException(WINDOW_NOT_AVAILABLE, ("Raw counts are complete from %s only. Use %s "
                        + "for the days before.").formatted(clock.at(kept), GET_REACTION_FREQUENCIES));
            }
            return new Read(filter, kept, clock.daysOver(repository.aggregatedDays()),
                    repository.recentCounts(start, end, size, filter.repositoryFilter()));
        });
        List<RecentEntry> entries = CountQueries.recent(navigator, read.counts(), by, size, end, now, clock::at);
        List<RecentEntry> page = ResultPage.slice(entries, first, max);
        OffsetDateTime rawFrom = clock.at(read.rawCountsFrom());
        return new RecentResult(sources.of(current.graph(), read.aggregatedDays().orElse(null), rawFrom),
                new RecentQuery(stageName, clock.at(start), clock.at(end), label(size), by.name(),
                        read.filter().echo()),
                entries.size(), page, ResultPage.nextOffset(page.size(), entries.size(), first));
    }

    @McpTool(name = FIND_CHANGES, title = "Find changes",
            description = """
                    Finds the reactions whose occurrence changed around the day since, from the daily counts: \
                    STOPPED (counted on at least minPriorDays days before since and no longer from since on, \
                    although its usual gap between two counted days has passed), REPLACED (stopped like that, but \
                    presumably replaced by a successor of a later reaction model version, listed in successors), \
                    NEW (first counted on or after since and identified on or after since) and RESUMED (first \
                    counted within the window on or after since, but identified before). \
                    componentStillReporting false on a stopped reaction means that the whole component reported \
                    nothing since then: it may have been stopped, removed from the stage or have stopped \
                    reporting. possibleRenameOf links a NEW reaction to a STOPPED one of the same component with \
                    the same trigger that ended when it started, e.g. after its actions changed. since has to lie \
                    after the first and on or before the last day with daily counts (source.aggregatedDays). A \
                    change is a hint where to look, not proof of a fault: a reaction can also stop because its \
                    trigger stopped. Entries are ordered by kind, then by medianBefore, highest first.\
                    """ + COUNT_FACTS + PAGING,
            annotations = @McpTool.McpAnnotations(title = "Find changes", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    @SuppressWarnings("java:S107")
    public ChangesResult findChanges(
            @McpToolParam(description = STAGE_DESCRIPTION) String stage,
            @McpToolParam(description = "The day of the change, e.g. the day of a deployment: 2026-11-20.")
            String since,
            @McpToolParam(required = false, description = """
                    The kinds of changes, comma-separated: STOPPED, REPLACED, NEW, RESUMED. Default all.""")
            String kinds,
            @McpToolParam(required = false, description = SYSTEM_DESCRIPTION) String system,
            @McpToolParam(required = false, description = COMPONENT_DESCRIPTION) String component,
            @McpToolParam(required = false, description = """
                    The number of counted days before since a reaction needs to count as STOPPED, 1 to 20. \
                    Default 3.""") Integer minPriorDays,
            @McpToolParam(required = false, description = OFFSET_DESCRIPTION) Integer offset,
            @McpToolParam(required = false, description = "Maximum number of entries to return, 1 to " + MAX_LIMIT
                    + ". Default " + DEFAULT_LIMIT + ".") Integer limit) {
        String stageName = checkedStage(stage);
        LocalDate sinceDay = ToolParameters.date("since", since);
        String kindList = ToolParameters.optional("kinds", kinds);
        Set<ChangeKind> kindSet = kindList == null ? EnumSet.allOf(ChangeKind.class)
                : CountQueries.kinds(Arrays.stream(kindList.split(",")).map(String::strip)
                .filter(name -> !name.isEmpty()).toList());
        if (kindSet.isEmpty()) {
            throw ToolParameters.invalid("Parameter 'kinds' must name at least one kind.");
        }
        int priorDays = ToolParameters.range("minPriorDays", minPriorDays, 3, 1, 20);
        long first = ToolParameters.offset(offset);
        int max = ToolParameters.limit(limit, DEFAULT_LIMIT, MAX_LIMIT);

        GraphView.Indexed current = graphView.current();
        GraphNavigator navigator = current.navigator();
        Instant startOfSince = sinceDay.atStartOfDay(clock.zone()).toInstant();

        record Read(Filter filter, DayRange aggregatedDays, List<DailyReactionCount> counts,
                    Set<String> reportingSince, Map<Long, Instant> identifiedAt) {
        }
        Read read = transactions.read(() -> {
            Filter filter = filter(navigator, system, component, null, null, null);
            Optional<DayRange> aggregated = clock.daysOver(repository.aggregatedDays());
            DayRange days = aggregated.filter(range -> sinceDay.isAfter(range.from()) && !sinceDay.isAfter(range.to()))
                    .orElseThrow(() -> new McpToolException(WINDOW_NOT_AVAILABLE, ("'since' must lie after the "
                            + "first and on or before the last day with daily counts, %s.")
                            .formatted(describe(aggregated))));
            List<DailyReactionCount> counts = repository.dailyCounts(days.from(), days.to(),
                    filter.repositoryFilter());
            Set<Long> starting = CountQueries.firstCountedSince(counts, sinceDay);
            return new Read(filter, days, counts, repository.componentsReportedOnOrAfter(sinceDay),
                    starting.isEmpty() ? Map.of() : repository.identifiedAt(starting));
        });
        ChangeContext context = new ChangeContext(sinceDay, read.aggregatedDays().to(), priorDays, kindSet,
                read.reportingSince(), read.identifiedAt(), clock::at, startOfSince);
        List<Change> changes = CountQueries.changes(navigator, read.counts(), context);
        List<Change> page = ResultPage.slice(changes, first, max);
        return new ChangesResult(sources.of(current.graph(), read.aggregatedDays(), null),
                new ChangeQuery(stageName, sinceDay, kindSet.stream().map(Enum::name).toList(), priorDays,
                        read.filter().echo()),
                changes.size(), page, ResultPage.nextOffset(page.size(), changes.size(), first));
    }

    // ---------------------------------------------------------------------------------------------------------------

    private String checkedStage(String value) {
        String name = ToolParameters.required("stage", value);
        stage.check(name);
        return stage.name();
    }

    private static void requireWithin(Optional<DayRange> aggregatedDays, LocalDate from, LocalDate to) {
        if (aggregatedDays.isEmpty() || !aggregatedDays.get().contains(from) || !aggregatedDays.get().contains(to)) {
            throw new McpToolException(WINDOW_NOT_AVAILABLE, ("The window %s to %s is not within the days with "
                    + "daily counts, %s. Today's counts are in %s.")
                    .formatted(from, to, describe(aggregatedDays), GET_RECENT_COUNTS));
        }
    }

    private static String describe(Optional<DayRange> days) {
        return days.map(range -> range.from() + " to " + range.to()).orElse("of which there are none yet");
    }

    static Duration bucket(String value) {
        String text = ToolParameters.optional("bucket", value);
        if (text == null) {
            return Duration.ofMinutes(15);
        }
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "5m" -> Duration.ofMinutes(5);
            case "15m" -> Duration.ofMinutes(15);
            case "1h", "60m" -> Duration.ofHours(1);
            default -> throw ToolParameters.invalid("Parameter 'bucket' must be one of 5m, 15m and 1h.");
        };
    }

    private static String label(Duration bucket) {
        return bucket.toHours() >= 1 ? bucket.toHours() + "h" : bucket.toMinutes() + "m";
    }

    private record Filter(ReactionFilter repositoryFilter, CountFilter echo) {
        boolean isEmpty() {
            return echo.system() == null && echo.component() == null && echo.reaction() == null
                    && echo.interfaces() == null;
        }
    }

    // Call it within the read transaction of the tool: an unknown system or component is looked up in the database,
    // which then counts against the same query timeout as the counts.
    private Filter filter(GraphNavigator navigator, String system, String component, String reaction,
                          String interfaceRef, String interfaceType) {
        List<String> systems = ToolParameters.list("system", system);
        List<String> components = ToolParameters.list("component", component);
        List<String> reactionRefs = ToolParameters.list("reaction", reaction);
        String ifaceRef = ToolParameters.optional("interfaceRef", interfaceRef);
        String type = ToolParameters.optional("interfaceType", interfaceType);
        SubjectResolver.requireInterfaceRefFor(type, ifaceRef);
        if (systems != null) {
            resolver.requireKnownSystems(navigator, systems);
        }
        if (components != null) {
            resolver.requireKnownComponents(navigator, components);
        }
        List<Long> reactionIds = reactionRefs == null ? null : reactionRefs.stream()
                .map(ref -> Ids.parseReaction(ref).orElseThrow(() -> ToolParameters.invalid(
                        "Parameter 'reaction' must name reaction ids like R201, comma-separated; '%s' is none."
                                .formatted(ref))))
                .distinct().toList();
        List<Interface> interfaces = ifaceRef == null ? null : resolver.interfaces(navigator, ifaceRef, type);
        return new Filter(new ReactionFilter(systems, components, reactionIds,
                CountQueries.interfaceIds(interfaces)),
                new CountFilter(SubjectResolver.joined(systems), SubjectResolver.joined(components),
                        reactionIds == null ? null : SubjectResolver.joined(reactionIds.stream().map(Ids::reaction)
                                .toList()),
                        interfaces == null ? null : interfaces.stream().map(InterfaceRef::of).toList()));
    }
}
