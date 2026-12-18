package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.domain.MessageInterfaceFqn;
import ch.admin.bit.jeap.reaction.observer.domain.ReportEntrySkipReason;
import ch.admin.bit.jeap.reaction.observer.domain.lineage.ObservationTypeCatalog;
import ch.admin.bit.jeap.reaction.observer.domain.models.Observation;
import ch.admin.bit.jeap.reaction.observer.domain.models.ObservedReaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.Timeframe;

import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Checks a report and maps what can be stored of it to the domain objects the event input stores as well.
 * <p>
 * Written by hand rather than with Bean Validation, because the two kinds of errors are handled differently: an
 * invalid envelope rejects the report ({@link InvalidReportException}), an invalid entry only skips the entry or the
 * part of it concerned. The definition and the count of an entry are checked separately.
 * <p>
 * The limits are those of the columns the values are stored in, and of the unique indexes on the interfaces and on
 * the component and reaction id of a reaction, which PostgreSQL limits to about 2700 bytes per entry. No text may
 * contain the NUL character, which PostgreSQL cannot store in a text column: like a value past a limit, it would
 * fail the whole report instead of the entry concerned.
 */
class ReactionReportValidator {

    static final int SUPPORTED_SCHEMA_VERSION = 1;
    static final int MAX_NAME_LENGTH = 1024;
    static final int MAX_REACTION_ID_LENGTH = 2048;
    static final int MAX_OBSERVATION_ID_LENGTH = 4096;
    static final int MAX_TYPE_LENGTH = 1024;
    static final int MAX_FQN_LENGTH = 1024;
    static final int MAX_PROPERTY_LENGTH = 1024;
    /** Below the limit of PostgreSQL for an entry of the unique index on the type and FQN of an interface. */
    static final int MAX_INTERFACE_BYTES = 2400;
    /**
     * The first instant a timestamp of a report may have. Together with {@link #END_OF_TIMESTAMPS} far within what
     * PostgreSQL stores; a timestamp outside would fail the whole report, e.g. a year past 294276.
     */
    static final Instant START_OF_TIMESTAMPS = Instant.parse("1970-01-01T00:00:00Z");
    /** The first instant after the last one a timestamp of a report may have, the end of the year 9999. */
    static final Instant END_OF_TIMESTAMPS = Instant.parse("+10000-01-01T00:00:00Z");
    /**
     * Below the limit of PostgreSQL for an entry of the unique index on the component and reaction id of a reaction.
     * An entry past it would fail the whole report, so it is skipped.
     */
    static final int MAX_REACTION_KEY_BYTES = 2400;
    /** Leaves at least 1376 bytes for a reaction id within {@link #MAX_REACTION_KEY_BYTES}. */
    static final int MAX_COMPONENT_BYTES = 1024;

    static final int REPORT_ID_VERSION = 7;
    /** The variant of RFC 9562, as {@link UUID#variant()} numbers it. */
    static final int REPORT_ID_VARIANT = 2;

    /** {@link UUID#fromString} also takes shortened groups, the contract wants the canonical form. */
    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    /**
     * Writes the content of a report for its hash, independently of the order of the properties and of the keys of
     * the maps in the request, so that a repetition has the hash of its first attempt.
     */
    private static final JsonMapper CANONICAL_JSON = JsonMapper.builder()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private final Clock clock;

    ReactionReportValidator(Clock clock) {
        this.clock = clock;
    }

    /**
     * @param reportId the report id of the path of the request
     * @throws InvalidReportException if the report id or the envelope is invalid
     */
    ValidatedReport validate(String reportId, ReactionReport report) {
        UUID id = parseReportId(reportId);
        checkEnvelope(report);
        String system = Reaction.normalizeSystem(report.system());
        String component = report.component();
        int componentBytes = utf8Length(component);
        Timeframe timeframe = Timeframe.ofInstantsInDefaultTimezone(
                report.timeframe().start().toInstant(), report.timeframe().end().toInstant());
        ZonedDateTime receivedAt = ZonedDateTime.now(clock.withZone(ZoneId.systemDefault()));

        Map<ReportEntrySkipReason, Integer> skipped = new EnumMap<>(ReportEntrySkipReason.class);
        Map<String, Reaction> definitions = new LinkedHashMap<>();
        List<ObservedReaction> counts = new ArrayList<>();
        for (ReportEntry entry : report.entries()) {
            if (entry == null || !isText(entry.reactionId(), MAX_REACTION_ID_LENGTH)) {
                skip(skipped, ReportEntrySkipReason.INVALID_COUNT);
                continue;
            }
            if (componentBytes + utf8Length(entry.reactionId()) > MAX_REACTION_KEY_BYTES) {
                // Neither the definition nor the count can be stored under this reaction id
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
        return new ValidatedReport(id, component, contentHash(report), receivedAt,
                List.copyOf(definitions.values()), counts, skipped);
    }

    /**
     * The report id as a UUID version 7 (RFC 9562). Its embedded time is not checked: a reporter whose clock is
     * wrong still reports, and the time a report is counted for is its timeframe.
     */
    static UUID parseReportId(String reportId) {
        if (reportId == null || !UUID_PATTERN.matcher(reportId).matches()) {
            throw new InvalidReportException("reportId is not a UUID");
        }
        UUID id = UUID.fromString(reportId);
        if (id.version() != REPORT_ID_VERSION || id.variant() != REPORT_ID_VARIANT) {
            throw new InvalidReportException("reportId is not a UUID version 7 (RFC 9562)");
        }
        return id;
    }

    /**
     * A SHA-256 of the report as the service read it; properties it does not know are not part of it. The entries
     * are hashed in a fixed order, as their order has no meaning: a repetition that sends them in another order is
     * the same report.
     */
    static String contentHash(ReactionReport report) {
        ReactionReport envelope = new ReactionReport(report.schemaVersion(), report.system(), report.component(),
                report.timeframe(), List.of());
        List<String> entries = report.entries().stream()
                .map(CANONICAL_JSON::writeValueAsString)
                .sorted()
                .toList();
        Map<String, Object> canonical = Map.of("envelope", envelope, "entries", entries);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(CANONICAL_JSON.writeValueAsBytes(canonical));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static void checkEnvelope(ReactionReport report) {
        if (report.schemaVersion() == null) {
            throw new InvalidReportException("schemaVersion is missing");
        }
        if (report.schemaVersion() != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidReportException("schemaVersion %d is not supported, the supported version is %d"
                    .formatted(report.schemaVersion(), SUPPORTED_SCHEMA_VERSION));
        }
        if (!isText(report.system(), MAX_NAME_LENGTH)) {
            throw new InvalidReportException("system is missing, blank, longer than %d characters or contains NUL"
                    .formatted(MAX_NAME_LENGTH));
        }
        if (!isText(report.component(), MAX_NAME_LENGTH) || utf8Length(report.component()) > MAX_COMPONENT_BYTES) {
            throw new InvalidReportException(
                    "component is missing, blank, longer than %d characters or %d bytes in UTF-8 or contains NUL"
                            .formatted(MAX_NAME_LENGTH, MAX_COMPONENT_BYTES));
        }
        ReportTimeframe timeframe = report.timeframe();
        if (timeframe == null || timeframe.start() == null || timeframe.end() == null) {
            throw new InvalidReportException("timeframe with start and end is missing");
        }
        if (!isStorableTime(timeframe.start()) || !isStorableTime(timeframe.end())) {
            throw new InvalidReportException("the timeframe is not within 1970-01-01T00:00:00Z and the end of the year 9999");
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
                                       ReportDefinition definition, ZonedDateTime receivedAt) {
        List<ReportObservation> actionsReported = definition.actions() == null ? List.of() : definition.actions();
        if (definition.trigger() == null && actionsReported.isEmpty()) {
            return null;
        }
        if (definition.identifiedAt() != null && !isStorableTime(definition.identifiedAt())) {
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
        for (ReportObservation reported : actionsReported) {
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
    private static Observation toObservation(ReportObservation observation) {
        if (!isText(observation.id(), MAX_OBSERVATION_ID_LENGTH)
            || !isText(observation.type(), MAX_TYPE_LENGTH)
            || !isText(observation.fqn(), MAX_FQN_LENGTH)) {
            return null;
        }
        Map<String, String> props = observation.props() == null ? Map.of() : observation.props();
        for (Map.Entry<String, String> property : props.entrySet()) {
            if (!isText(property.getKey(), MAX_PROPERTY_LENGTH) || property.getValue() == null
                || property.getValue().length() > MAX_PROPERTY_LENGTH || containsNul(property.getValue())) {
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

    /** A value that can be stored in a text column: not blank, within the limit and without NUL. */
    private static boolean isText(String value, int maxLength) {
        return value != null && !value.isBlank() && value.length() <= maxLength && !containsNul(value);
    }

    private static boolean isStorableTime(OffsetDateTime time) {
        Instant instant = time.toInstant();
        return !instant.isBefore(START_OF_TIMESTAMPS) && instant.isBefore(END_OF_TIMESTAMPS);
    }

    private static boolean containsNul(String value) {
        return value.indexOf('\u0000') >= 0;
    }

    private static int utf8Length(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static boolean isStorableInt(Long value, int min) {
        return value != null && value >= min && value <= Integer.MAX_VALUE;
    }

    private static void skip(Map<ReportEntrySkipReason, Integer> skipped, ReportEntrySkipReason reason) {
        skipped.merge(reason, 1, Integer::sum);
    }
}
