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
import java.util.UUID;

/**
 * The example reports in {@code src/test/resources/ingestion/v1/examples}, one per case of the contract of the input.
 * Reporters copy them, so they are read as they are and changed only by copies made here.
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
    public static final String WITHOUT_REPORT_ID = "envelope-without-report-id.json";
    public static final String UNKNOWN_SCHEMA_VERSION = "envelope-with-unknown-schema-version.json";
    public static final String ACROSS_MIDNIGHT = "interval-across-midnight.json";

    /** The examples whose every entry is stored. */
    public static final List<String> FULLY_VALID = List.of(FULL, TRIGGER_ONLY, ACTION_ONLY, KNOWN_WITHOUT_DEFINITION,
            UNKNOWN_WITHOUT_DEFINITION, UNKNOWN_TYPE, ACROSS_MIDNIGHT);
    /** The examples with an entry, or a part of one, that is skipped; still answered with 204. */
    public static final List<String> PARTLY_SKIPPED = List.of(INVALID_NEXT_TO_VALID, INVALID_DEFINITION_OF_KNOWN,
            VALID_DEFINITION_INVALID_COUNT);
    /** The examples answered with 400. */
    public static final List<String> REJECTED = List.of(WITHOUT_REPORT_ID, UNKNOWN_SCHEMA_VERSION);

    public static final String COMPONENT = "jme-ros-order-service";
    public static final String FULL_REACTION_ID = "event:JmeRosOrderSubmittedEvent#full";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ExampleReports() {
    }

    public static String load(String name) {
        try (InputStream in = ExampleReports.class.getResourceAsStream("/ingestion/v1/examples/" + name)) {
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

    public static String reportId(String name) {
        return tree(name).get("reportId").asString();
    }

    /** A copy of the example with another report id, so that it is stored as a report of its own. */
    public static String withNewReportId(String name) {
        ObjectNode report = (ObjectNode) tree(name);
        report.put("reportId", UUID.randomUUID().toString());
        return report.toString();
    }

    /** A copy of the example with another timeframe and report id, e.g. one within the statistics window. */
    public static String withTimeframe(String name, OffsetDateTime start, OffsetDateTime end) {
        ObjectNode report = (ObjectNode) tree(name);
        report.put("reportId", UUID.randomUUID().toString());
        ObjectNode timeframe = report.putObject("timeframe");
        timeframe.put("start", start.toString());
        timeframe.put("end", end.toString());
        return report.toString();
    }

    /** A copy of the example whose entries all have the given reaction model version. */
    public static String withModelVersion(String name, int reactionModelVersion) {
        ObjectNode report = (ObjectNode) tree(name);
        report.put("reportId", UUID.randomUUID().toString());
        report.get("entries").forEach(entry -> ((ObjectNode) entry).put("reactionModelVersion", reactionModelVersion));
        return report.toString();
    }
}
