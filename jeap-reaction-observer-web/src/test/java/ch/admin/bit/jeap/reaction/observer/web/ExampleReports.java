package ch.admin.bit.jeap.reaction.observer.web;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The example reports in {@code src/test/resources/reaction-reports/examples}, one per case of the contract of the input.
 * Reporters copy them, so they are read as they are and changed only by copies made here.
 * <p>
 * A report carries no id: the id is in the path, a UUID version 7 the reporter generates per closed interval.
 */
public final class ExampleReports {

    public static final String FULL = "full-reaction-with-definition.json";
    public static final String TRIGGER_ONLY = "trigger-only-with-definition.json";
    public static final String ACTION_ONLY = "action-only-with-definition.json";
    public static final String KNOWN_WITHOUT_DEFINITION = "count-of-known-reaction-without-definition.json";
    public static final String UNKNOWN_WITHOUT_DEFINITION = "count-of-unknown-reaction-without-definition.json";
    public static final String UNKNOWN_TYPE = "unknown-observation-type-model-version-3.json";
    public static final String INVALID_NEXT_TO_VALID = "invalid-entry-next-to-valid-entry.json";
    public static final String INVALID_DEFINITION_OF_KNOWN = "invalid-definition-of-known-reaction.json";
    public static final String VALID_DEFINITION_INVALID_COUNT = "valid-definition-with-invalid-count.json";
    public static final String WITHOUT_TIMEFRAME = "envelope-without-timeframe.json";
    public static final String UNKNOWN_SCHEMA_VERSION = "envelope-with-unknown-schema-version.json";
    public static final String ACROSS_MIDNIGHT = "interval-across-midnight.json";

    /** The examples whose every entry is stored. */
    public static final List<String> FULLY_VALID = List.of(FULL, TRIGGER_ONLY, ACTION_ONLY, KNOWN_WITHOUT_DEFINITION,
            UNKNOWN_WITHOUT_DEFINITION, UNKNOWN_TYPE, ACROSS_MIDNIGHT);
    /** The examples with an entry, or a part of one, that is skipped; still answered with 204. */
    public static final List<String> PARTLY_SKIPPED = List.of(INVALID_NEXT_TO_VALID, INVALID_DEFINITION_OF_KNOWN,
            VALID_DEFINITION_INVALID_COUNT);
    /** The examples answered with 400. */
    public static final List<String> REJECTED = List.of(WITHOUT_TIMEFRAME, UNKNOWN_SCHEMA_VERSION);

    public static final String COMPONENT = "jme-ros-order-service";
    public static final String FULL_REACTION_ID = "event:JmeRosOrderSubmittedEvent#full";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** The report id of each example, the same for every report of the example in a test run. */
    private static final Map<String, String> REPORT_IDS = new ConcurrentHashMap<>();

    private ExampleReports() {
    }

    public static String load(String name) {
        try (InputStream in = ExampleReports.class.getResourceAsStream("/reaction-reports/examples/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("No example report " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static JsonNode tree(String name) {
        return JSON.readTree(load(name));
    }

    /** The report id the example is reported with, the same in every repetition. */
    public static String reportId(String name) {
        return REPORT_IDS.computeIfAbsent(name, ignored -> newReportId());
    }

    /**
     * A new report id as a reporter generates it: a UUID version 7 (RFC 9562), the milliseconds since the epoch
     * followed by random bits.
     */
    public static String newReportId() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        long mostSignificant = (System.currentTimeMillis() << 16) | 0x7000L | (random.nextLong() & 0x0FFFL);
        long leastSignificant = (random.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
        return new UUID(mostSignificant, leastSignificant).toString();
    }

    /** A copy of the example with another timeframe, e.g. one within the statistics window. */
    public static String withTimeframe(String name, OffsetDateTime start, OffsetDateTime end) {
        ObjectNode report = (ObjectNode) tree(name);
        ObjectNode timeframe = report.putObject("timeframe");
        timeframe.put("start", start.toString());
        timeframe.put("end", end.toString());
        return report.toString();
    }

    /** A copy of the example whose entries all have the given reaction model version. */
    public static String withModelVersion(String name, int reactionModelVersion) {
        ObjectNode report = (ObjectNode) tree(name);
        report.get("entries").forEach(entry -> ((ObjectNode) entry).put("reactionModelVersion", reactionModelVersion));
        return report.toString();
    }
}
