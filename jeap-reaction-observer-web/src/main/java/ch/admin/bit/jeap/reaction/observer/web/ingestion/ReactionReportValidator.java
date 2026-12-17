package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.domain.MessageInterfaceFqn;
import ch.admin.bit.jeap.reaction.observer.domain.ReportEntrySkipReason;
import ch.admin.bit.jeap.reaction.observer.domain.lineage.ObservationTypeCatalog;
import ch.admin.bit.jeap.reaction.observer.domain.models.Observation;
import ch.admin.bit.jeap.reaction.observer.domain.models.ObservedReaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.Timeframe;
import ch.admin.bit.jeap.reaction.observer.web.api.ingestion.v1.DefinitionV1;
import ch.admin.bit.jeap.reaction.observer.web.api.ingestion.v1.ObservationV1;
import ch.admin.bit.jeap.reaction.observer.web.api.ingestion.v1.ReactionReportV1;
import ch.admin.bit.jeap.reaction.observer.web.api.ingestion.v1.ReportEntryV1;
import ch.admin.bit.jeap.reaction.observer.web.api.ingestion.v1.TimeframeV1;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Checks a report and maps what can be stored of it to the domain objects the event input stores as well.
 * <p>
 * Written by hand rather than with Bean Validation, because the two kinds of errors are handled differently: an
 * invalid envelope rejects the report ({@link InvalidReportException}), an invalid entry only skips the entry or the
 * part of it concerned. The definition and the count of an entry are checked separately.
 * <p>
 * The limits are those of the columns the values are stored in, and of the unique index on the interfaces, which
 * PostgreSQL limits to about 2700 bytes per entry.
 */
public class ReactionReportValidator {

    static final int SUPPORTED_SCHEMA_VERSION = 1;
    static final int MAX_NAME_LENGTH = 1024;
    static final int MAX_REACTION_ID_LENGTH = 2048;
    static final int MAX_OBSERVATION_ID_LENGTH = 4096;
    static final int MAX_TYPE_LENGTH = 1024;
    static final int MAX_FQN_LENGTH = 1024;
    static final int MAX_PROPERTY_LENGTH = 1024;
    /** Below the limit of PostgreSQL for an entry of the unique index on the type and FQN of an interface. */
    static final int MAX_INTERFACE_BYTES = 2400;

    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private final Clock clock;

    public ReactionReportValidator(Clock clock) {
        this.clock = clock;
    }

    /**
     * @throws InvalidReportException if the envelope is invalid
     */
    public ValidatedReport validate(ReactionReportV1 report) {
        checkEnvelope(report);
        String system = Reaction.normalizeSystem(report.system());
        String component = report.component();
        Timeframe timeframe = Timeframe.ofInstantsInDefaultTimezone(
                report.timeframe().start().toInstant(), report.timeframe().end().toInstant());
        ZonedDateTime receivedAt = ZonedDateTime.now(clock.withZone(ZoneId.systemDefault()));

        Map<ReportEntrySkipReason, Integer> skipped = new EnumMap<>(ReportEntrySkipReason.class);
        Map<String, Reaction> definitions = new LinkedHashMap<>();
        List<ObservedReaction> counts = new ArrayList<>();
        for (ReportEntryV1 entry : report.entries()) {
            if (entry == null || !isText(entry.reactionId(), MAX_REACTION_ID_LENGTH)) {
                skip(skipped, ReportEntrySkipReason.INVALID_COUNT);
                continue;
            }
            if (!isStorableInt(entry.reactionModelVersion(), ObservationTypeCatalog.FIRST_MODEL_VERSION)) {
                // Without a reaction model version neither the count nor the definition can be stored
                skip(skipped, ReportEntrySkipReason.VALUE_OUT_OF_RANGE);
                continue;
            }
            int modelVersion = entry.reactionModelVersion().intValue();
            if (entry.definition() != null) {
                Reaction definition = toReaction(system, component, entry.reactionId(), modelVersion,
                        entry.definition(), receivedAt);
                if (definition == null) {
                    skip(skipped, ReportEntrySkipReason.INVALID_DEFINITION);
                } else {
                    definitions.merge(entry.reactionId(), definition, ReactionReportValidator::higherModelVersion);
                }
            }
            if (isStorableInt(entry.count(), 1)) {
                counts.add(new ObservedReaction(component, entry.reactionId(), timeframe,
                        entry.count().intValue(), modelVersion, 0, 0, 0));
            } else {
                skip(skipped, ReportEntrySkipReason.VALUE_OUT_OF_RANGE);
            }
        }
        return new ValidatedReport(ValidatedReport.IDEMPOTENCE_ID_PREFIX + report.reportId().toLowerCase(Locale.ROOT),
                List.copyOf(definitions.values()), counts, skipped);
    }

    private static void checkEnvelope(ReactionReportV1 report) {
        if (report.schemaVersion() == null) {
            throw new InvalidReportException("schemaVersion is missing");
        }
        if (report.schemaVersion() != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidReportException("schemaVersion %d is not supported, the supported version is %d"
                    .formatted(report.schemaVersion(), SUPPORTED_SCHEMA_VERSION));
        }
        if (!isText(report.system(), MAX_NAME_LENGTH)) {
            throw new InvalidReportException("system is missing, blank or longer than " + MAX_NAME_LENGTH);
        }
        if (!isText(report.component(), MAX_NAME_LENGTH)) {
            throw new InvalidReportException("component is missing, blank or longer than " + MAX_NAME_LENGTH);
        }
        if (report.reportId() == null || !UUID_PATTERN.matcher(report.reportId()).matches()) {
            throw new InvalidReportException("reportId is missing or not a UUID");
        }
        TimeframeV1 timeframe = report.timeframe();
        if (timeframe == null || timeframe.start() == null || timeframe.end() == null) {
            throw new InvalidReportException("timeframe with start and end is missing");
        }
        if (timeframe.end().isBefore(timeframe.start())) {
            throw new InvalidReportException("the end of the timeframe is before its start");
        }
        if (report.entries() == null) {
            throw new InvalidReportException("entries is missing");
        }
    }

    /** The definition as a reaction, or null if it is invalid. */
    private static Reaction toReaction(String system, String component, String reactionId, int modelVersion,
                                       DefinitionV1 definition, ZonedDateTime receivedAt) {
        List<ObservationV1> actionsReported = definition.actions() == null ? List.of() : definition.actions();
        if (definition.trigger() == null && actionsReported.isEmpty()) {
            return null;
        }
        Observation trigger = null;
        if (definition.trigger() != null) {
            trigger = toObservation(definition.trigger());
            if (trigger == null) {
                return null;
            }
        }
        List<Observation> actions = new ArrayList<>();
        for (ObservationV1 reported : actionsReported) {
            Observation action = reported == null ? null : toObservation(reported);
            if (action == null) {
                return null;
            }
            actions.add(action);
        }
        ZonedDateTime identifiedAt = definition.identifiedAt() == null ? receivedAt
                : definition.identifiedAt().atZoneSameInstant(ZoneId.systemDefault());
        return new Reaction(system, component, reactionId, trigger, List.copyOf(actions), identifiedAt,
                modelVersion);
    }

    /** The observation, or null if it is invalid. */
    private static Observation toObservation(ObservationV1 observation) {
        if (!isText(observation.id(), MAX_OBSERVATION_ID_LENGTH)
            || !isText(observation.type(), MAX_TYPE_LENGTH)
            || !isText(observation.fqn(), MAX_FQN_LENGTH)) {
            return null;
        }
        Map<String, String> props = observation.props() == null ? Map.of() : observation.props();
        for (Map.Entry<String, String> property : props.entrySet()) {
            if (!isText(property.getKey(), MAX_PROPERTY_LENGTH) || property.getValue() == null
                || property.getValue().length() > MAX_PROPERTY_LENGTH) {
                return null;
            }
        }
        String storedFqn = MessageInterfaceFqn.isMessage(observation.type())
                ? MessageInterfaceFqn.encode(props.get("topic"), observation.fqn())
                : observation.fqn();
        int interfaceBytes = observation.type().getBytes(StandardCharsets.UTF_8).length
                             + storedFqn.getBytes(StandardCharsets.UTF_8).length;
        if (interfaceBytes > MAX_INTERFACE_BYTES) {
            return null;
        }
        return new Observation(observation.id(), observation.type(), observation.fqn(), Map.copyOf(props));
    }

    private static Reaction higherModelVersion(Reaction first, Reaction second) {
        return second.reactionModelVersion() > first.reactionModelVersion() ? second : first;
    }

    private static boolean isText(String value, int maxLength) {
        return value != null && !value.isBlank() && value.length() <= maxLength;
    }

    private static boolean isStorableInt(Long value, int min) {
        return value != null && value >= min && value <= Integer.MAX_VALUE;
    }

    private static void skip(Map<ReportEntrySkipReason, Integer> skipped, ReportEntrySkipReason reason) {
        skipped.merge(reason, 1, Integer::sum);
    }
}
