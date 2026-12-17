package ch.admin.bit.jeap.reaction.observer.micrometer;

import ch.admin.bit.jeap.reaction.observer.domain.InterfaceNodeFactory;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import ch.admin.bit.jeap.reaction.observer.domain.ReportEntrySkipReason;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import java.util.Locale;
import java.util.EnumMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The metrics of the observer as Micrometer counters.
 */
public class MicrometerReactionObserverMetrics implements ReactionObserverMetrics {

    static final String UNKNOWN_REACTION_COUNTS = "reaction_observer_service_unknown_reaction_counts";
    static final String UNPARSABLE_INTERFACES = "reaction_observer_service_unparsable_interfaces";
    static final String SKIPPED_REPORT_ENTRIES = "reaction_observer_service_skipped_report_entries";

    private final Counter unknownReactionCounts;
    private final Map<String, Counter> unparsableInterfaceCounters;
    private final Map<ReportEntrySkipReason, Counter> skippedReportEntryCounters;

    public MicrometerReactionObserverMetrics(MeterRegistry meterRegistry) {
        // Registered up front, so that the counter is exported as 0 before the first count is skipped
        this.unknownReactionCounts = Counter.builder(UNKNOWN_REACTION_COUNTS)
                .description("Observed reaction counts skipped because their reaction has not been identified")
                .register(meterRegistry);
        // Also registered up front: a series created by its first increment would make increase() and rate() read
        // that increment as 0, and each interface is counted only once per instance. One counter for every type the
        // factory has a parser for, so that it is never called with a type that has none.
        this.unparsableInterfaceCounters = InterfaceNodeFactory.PARSED_TYPES.stream()
                .collect(Collectors.toUnmodifiableMap(type -> type,
                        type -> registerUnparsableInterfaceCounter(meterRegistry, type)));
        this.skippedReportEntryCounters = new EnumMap<>(ReportEntrySkipReason.class);
        for (ReportEntrySkipReason reason : ReportEntrySkipReason.values()) {
            skippedReportEntryCounters.put(reason, Counter.builder(SKIPPED_REPORT_ENTRIES)
                    .description("Parts of entries of reaction reports received over HTTP that were skipped")
                    .tag("reason", reason.tag())
                    .register(meterRegistry));
        }
    }

    @Override
    public void reportEntriesSkipped(ReportEntrySkipReason reason, int skipped) {
        if (skipped > 0) {
            skippedReportEntryCounters.get(reason).increment(skipped);
        }
    }

    @Override
    public void unknownReactionCountsSkipped(int skipped) {
        if (skipped > 0) {
            unknownReactionCounts.increment(skipped);
        }
    }

    @Override
    public void unparsableInterface(String type) {
        Counter counter = unparsableInterfaceCounters.get(type.toLowerCase(Locale.ROOT));
        if (counter == null) {
            throw new IllegalArgumentException("Not a known observation type: " + type);
        }
        counter.increment();
    }

    private static Counter registerUnparsableInterfaceCounter(MeterRegistry meterRegistry, String type) {
        return Counter.builder(UNPARSABLE_INTERFACES)
                .description("Interfaces of a known observation type whose FQN could not be parsed")
                .tag("type", type)
                .register(meterRegistry);
    }
}
