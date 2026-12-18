package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.domain.ReportEntrySkipReason;
import ch.admin.bit.jeap.reaction.observer.domain.models.Reaction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportValidator.MAX_COMPONENT_BYTES;
import static ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportValidator.MAX_FQN_LENGTH;
import static ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportValidator.MAX_INTERFACE_BYTES;
import static ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportValidator.MAX_NAME_LENGTH;
import static ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportValidator.MAX_OBSERVATION_ID_LENGTH;
import static ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportValidator.MAX_PROPERTY_LENGTH;
import static ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportValidator.MAX_REACTION_ID_LENGTH;
import static ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportValidator.MAX_REACTION_KEY_BYTES;
import static ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportValidator.MAX_TYPE_LENGTH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules of the contract that the validator checks, each at its bound and one past it. */
class ReactionReportValidatorTest {

    private static final String REPORT_ID = "019ab3c4-5d6e-7f80-9a1b-2c3d4e5f6071";
    private static final String COMPONENT = "jme-ros-order-service";
    private static final String REACTION_ID = "event:JmeRosOrderSubmittedEvent#full";
    private static final long MAX = Integer.MAX_VALUE;
    private static final String NUL = "\u0000";
    /** Two bytes in UTF-8. */
    private static final String TWO_BYTES = "é";

    private final ReactionReportValidator validator =
            new ReactionReportValidator(Clock.fixed(Instant.parse("2026-11-20T09:15:00Z"), ZoneOffset.UTC));

    // --- report id

    @Test
    void reportId_aCanonicalUuidVersion7_isTheIdOfTheReport() {
        ValidatedReport validated = validator.validate(REPORT_ID, report(entry(REACTION_ID, 1L, 2L, null)));

        assertThat(validated.reportId()).isEqualTo(UUID.fromString(REPORT_ID));
        assertThat(validated.idempotenceId()).isEqualTo("http_" + REPORT_ID);
    }

    @Test
    void reportId_inUpperCase_isStoredInLowerCase() {
        ValidatedReport validated = validator.validate(REPORT_ID.toUpperCase(), report());

        assertThat(validated.idempotenceId()).isEqualTo("http_" + REPORT_ID);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "not-a-uuid",
            // shortened groups, which UUID.fromString takes
            "1-2-3-4-5",
            // without hyphens, with braces, with surrounding blanks
            "019ab3c45d6e7f809a1b2c3d4e5f6071", "{019ab3c4-5d6e-7f80-9a1b-2c3d4e5f6071}",
            " 019ab3c4-5d6e-7f80-9a1b-2c3d4e5f6071",
            // version 4 and version 6
            "5f0c6c1e-3c2b-4c39-9f43-0b1f1b0b6d1a", "019ab3c4-5d6e-6f80-9a1b-2c3d4e5f6071",
            // version 7 of the variants NCS, Microsoft and reserved
            "019ab3c4-5d6e-7f80-1a1b-2c3d4e5f6071", "019ab3c4-5d6e-7f80-ca1b-2c3d4e5f6071",
            "019ab3c4-5d6e-7f80-ea1b-2c3d4e5f6071"})
    void reportId_otherThanACanonicalUuidVersion7_rejectsTheReport(String reportId) {
        assertThatThrownBy(() -> validator.validate(reportId, report()))
                .isInstanceOf(InvalidReportException.class)
                .hasMessageContaining("reportId");
    }

    @Test
    void reportId_ofTheVariantOfRfc9562_withEveryValueOfItsBits_isAccepted() {
        for (String variant : List.of("8", "9", "a", "b", "A", "B")) {
            String reportId = "019ab3c4-5d6e-7f80-" + variant + "a1b-2c3d4e5f6071";
            assertThat(validator.validate(reportId, report()).reportId().version()).isEqualTo(7);
        }
    }

    // --- envelope

    @Test
    void envelope_namesAtTheirLimit_areAccepted() {
        ValidatedReport validated = validator.validate(REPORT_ID, new ReactionReport(1, "s".repeat(MAX_NAME_LENGTH),
                "c".repeat(MAX_NAME_LENGTH), timeframe(), List.of()));

        assertThat(validated.component()).hasSize(MAX_NAME_LENGTH);
    }

    @Test
    void envelope_namesPastTheirLimit_rejectTheReport() {
        assertRejected(new ReactionReport(1, "s".repeat(MAX_NAME_LENGTH + 1), COMPONENT, timeframe(), List.of()),
                "system");
        assertRejected(new ReactionReport(1, "jme", "c".repeat(MAX_NAME_LENGTH + 1), timeframe(), List.of()),
                "component");
    }

    @Test
    void envelope_componentOfMoreBytesThanAllowed_rejectsTheReport() {
        // 512 characters, 1024 bytes
        validator.validate(REPORT_ID, new ReactionReport(1, "jme", TWO_BYTES.repeat(MAX_COMPONENT_BYTES / 2),
                timeframe(), List.of()));
        // 513 characters, 1026 bytes: a component that leaves too little room for reaction ids
        assertRejected(new ReactionReport(1, "jme", TWO_BYTES.repeat(MAX_COMPONENT_BYTES / 2 + 1), timeframe(),
                List.of()), "component");
    }

    @Test
    void envelope_missingOrBlankValues_rejectTheReport() {
        assertRejected(new ReactionReport(null, "jme", COMPONENT, timeframe(), List.of()), "schemaVersion");
        assertRejected(new ReactionReport(2, "jme", COMPONENT, timeframe(), List.of()), "schemaVersion");
        assertRejected(new ReactionReport(1, null, COMPONENT, timeframe(), List.of()), "system");
        assertRejected(new ReactionReport(1, " ", COMPONENT, timeframe(), List.of()), "system");
        assertRejected(new ReactionReport(1, "jme", null, timeframe(), List.of()), "component");
        assertRejected(new ReactionReport(1, "jme", "", timeframe(), List.of()), "component");
        assertRejected(new ReactionReport(1, "jme", COMPONENT, null, List.of()), "timeframe");
        assertRejected(new ReactionReport(1, "jme", COMPONENT, new ReportTimeframe(start(), null), List.of()),
                "timeframe");
        assertRejected(new ReactionReport(1, "jme", COMPONENT, timeframe(), null), "entries");
    }

    @Test
    void envelope_timeframeEndingBeforeItsStart_rejectsTheReport() {
        assertRejected(new ReactionReport(1, "jme", COMPONENT,
                new ReportTimeframe(start(), start().minusSeconds(1)), List.of()), "timeframe");
        // An empty interval is valid
        validator.validate(REPORT_ID, new ReactionReport(1, "jme", COMPONENT, new ReportTimeframe(start(), start()),
                List.of()));
    }

    @Test
    void envelope_timeframeWithinTheRangeOfTimestamps_isAccepted_andOutsideItRejectsTheReport() {
        OffsetDateTime first = OffsetDateTime.parse("1970-01-01T00:00:00Z");
        OffsetDateTime last = OffsetDateTime.parse("9999-12-31T23:59:59.999999999Z");
        validator.validate(REPORT_ID, new ReactionReport(1, "jme", COMPONENT, new ReportTimeframe(first, last),
                List.of()));
        // The same instants with another offset
        validator.validate(REPORT_ID, new ReactionReport(1, "jme", COMPONENT, new ReportTimeframe(
                first.withOffsetSameInstant(ZoneOffset.ofHours(-5)), last.withOffsetSameInstant(ZoneOffset.ofHours(14))),
                List.of()));

        assertRejected(new ReactionReport(1, "jme", COMPONENT,
                new ReportTimeframe(first.minusNanos(1), start()), List.of()), "timeframe");
        assertRejected(new ReactionReport(1, "jme", COMPONENT,
                new ReportTimeframe(start(), last.plusNanos(1)), List.of()), "timeframe");
        // Past what PostgreSQL stores: the year 300000
        assertRejected(new ReactionReport(1, "jme", COMPONENT,
                new ReportTimeframe(OffsetDateTime.parse("+300000-01-01T00:00:00Z"),
                        OffsetDateTime.parse("+300000-01-01T00:05:00Z")), List.of()), "timeframe");
    }

    @Test
    void envelope_systemIsStoredInLowerCase() {
        ValidatedReport validated = validator.validate(REPORT_ID, new ReactionReport(1, "JME", COMPONENT, timeframe(),
                List.of(entry(REACTION_ID, 1L, 2L, definition(trigger())))));

        assertThat(validated.definitions()).extracting(Reaction::system).containsExactly("jme");
    }

    // --- reaction id

    @Test
    void reactionId_atItsLimit_isStored_andPastItTheEntryIsSkipped() {
        ValidatedReport validated = validator.validate(REPORT_ID, report(
                entry("r".repeat(MAX_REACTION_ID_LENGTH), 1L, 2L, definition(trigger())),
                entry("r".repeat(MAX_REACTION_ID_LENGTH + 1), 1L, 2L, definition(trigger()))));

        assertThat(validated.counts()).hasSize(1);
        assertThat(validated.definitions()).hasSize(1);
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.INVALID_COUNT, 1));
    }

    @Test
    void reactionId_withTheComponent_atTheLimitOfTheUniqueIndex_isStored_andPastItTheEntryIsSkipped() {
        String component = "c".repeat(MAX_COMPONENT_BYTES);
        int room = MAX_REACTION_KEY_BYTES - MAX_COMPONENT_BYTES;
        ValidatedReport validated = validator.validate(REPORT_ID, new ReactionReport(1, "jme", component, timeframe(),
                List.of(entry("r".repeat(room), 1L, 2L, definition(trigger())),
                        entry("r".repeat(room + 1), 1L, 2L, definition(trigger())))));

        assertThat(validated.counts()).extracting(count -> count.reactionId().length()).containsExactly(room);
        assertThat(validated.definitions()).extracting(definition -> definition.reactionId().length())
                .containsExactly(room);
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.INVALID_COUNT, 1));
    }

    @Test
    void reactionId_ofMultiByteCharacters_isCountedInBytesForTheUniqueIndex() {
        int room = MAX_REACTION_KEY_BYTES - COMPONENT.length();
        // Below the limit of 2048 characters, but past the limit of the index in bytes
        String reactionId = TWO_BYTES.repeat(room / 2 + 1);
        assertThat(reactionId).hasSizeLessThan(MAX_REACTION_ID_LENGTH);

        ValidatedReport validated = validator.validate(REPORT_ID, report(entry(reactionId, 1L, 2L, definition(trigger()))));

        assertThat(validated.counts()).isEmpty();
        assertThat(validated.definitions()).isEmpty();
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.INVALID_COUNT, 1));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void reactionId_missingOrBlank_skipsTheEntry(String reactionId) {
        ValidatedReport validated = validator.validate(REPORT_ID, report(entry(reactionId, 1L, 2L, definition(trigger()))));

        assertThat(validated.counts()).isEmpty();
        assertThat(validated.definitions()).isEmpty();
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.INVALID_COUNT, 1));
    }

    @Test
    void entry_null_isSkipped() {
        List<ReportEntry> entries = new ArrayList<>();
        entries.add(null);
        entries.add(entry(REACTION_ID, 1L, 2L, null));

        ValidatedReport validated = validator.validate(REPORT_ID, report(entries.toArray(ReportEntry[]::new)));

        assertThat(validated.counts()).hasSize(1);
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.INVALID_COUNT, 1));
    }

    // --- count and reaction model version

    @Test
    void count_from1ToIntegerMax_isStored_andOtherwiseOnlyTheCountIsSkipped() {
        ValidatedReport validated = validator.validate(REPORT_ID, report(
                entry("r0", 0L, 2L, definition(trigger())),
                entry("r1", 1L, 2L, definition(trigger())),
                entry("rMax", MAX, 2L, definition(trigger())),
                entry("rPastMax", MAX + 1, 2L, definition(trigger())),
                entry("rNull", null, 2L, definition(trigger()))));

        assertThat(validated.counts()).extracting(count -> count.reactionId() + "=" + count.count())
                .containsExactly("r1=1", "rMax=" + MAX);
        // The definitions are stored also where the count is skipped
        assertThat(validated.definitions()).hasSize(5);
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.VALUE_OUT_OF_RANGE, 3));
    }

    @Test
    void reactionModelVersion_from1ToIntegerMax_isStored_andOtherwiseTheEntryIsSkipped() {
        ValidatedReport validated = validator.validate(REPORT_ID, report(
                entry("r0", 1L, 0L, definition(trigger())),
                entry("r1", 1L, 1L, definition(trigger())),
                entry("rMax", 1L, MAX, definition(trigger())),
                entry("rPastMax", 1L, MAX + 1, definition(trigger())),
                entry("rNull", 1L, null, definition(trigger()))));

        assertThat(validated.counts()).extracting(count -> count.reactionId() + "@" + count.reactionModelVersion())
                .containsExactly("r1@1", "rMax@" + MAX);
        assertThat(validated.definitions()).extracting(Reaction::reactionId).containsExactly("r1", "rMax");
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.VALUE_OUT_OF_RANGE, 3));
    }

    // --- NUL, which PostgreSQL cannot store in a text column

    @Test
    void nul_inTheSystemOrComponent_rejectsTheReport() {
        assertRejected(new ReactionReport(1, "jme" + NUL, COMPONENT, timeframe(), List.of()), "system");
        assertRejected(new ReactionReport(1, "jme", COMPONENT + NUL, timeframe(), List.of()), "component");
    }

    @Test
    void nul_inTheReactionId_skipsTheEntry() {
        ValidatedReport validated = validator.validate(REPORT_ID, report(
                entry(REACTION_ID + NUL, 1L, 2L, definition(trigger())),
                entry(REACTION_ID, 1L, 2L, definition(trigger()))));

        assertThat(validated.counts()).extracting(count -> count.reactionId()).containsExactly(REACTION_ID);
        assertThat(validated.definitions()).hasSize(1);
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.INVALID_COUNT, 1));
    }

    @Test
    void nul_inAnObservation_skipsTheDefinition() {
        assertSkipped(observation("id" + NUL, "event", "Fqn", Map.of()));
        assertSkipped(observation("id", "event" + NUL, "Fqn", Map.of()));
        assertSkipped(observation("id", "event", "Fqn" + NUL, Map.of()));
        assertSkipped(observation("id", "event", "Fqn", Map.of("k" + NUL, "v")));
        assertSkipped(observation("id", "event", "Fqn", Map.of("k", "v" + NUL)));
        assertSkipped(observation("id", "event", "Fqn", Map.of("k", NUL)));
    }

    // --- definitions

    @Test
    void definition_ofTwoEntriesOfOneReaction_isTheOneOfTheHigherReactionModelVersion() {
        for (List<Long> versions : List.of(List.of(2L, 3L), List.of(3L, 2L))) {
            ValidatedReport validated = validator.validate(REPORT_ID, report(
                    entry(REACTION_ID, 1L, versions.get(0), definition(trigger())),
                    entry(REACTION_ID, 1L, versions.get(1), definition(trigger()))));

            assertThat(validated.definitions()).extracting(Reaction::reactionModelVersion).containsExactly(3);
            assertThat(validated.counts()).hasSize(2);
        }
    }

    @Test
    void definition_withoutTriggerAndActions_isSkipped_andTheCountStored() {
        ValidatedReport validated = validator.validate(REPORT_ID, report(
                entry(REACTION_ID, 1L, 2L, new ReportDefinition(null, null, List.of())),
                entry("other", 1L, 2L, new ReportDefinition(null, null, null))));

        assertThat(validated.definitions()).isEmpty();
        assertThat(validated.counts()).hasSize(2);
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.INVALID_DEFINITION, 2));
    }

    @Test
    void definition_identifiedOutsideTheRangeOfTimestamps_isSkipped_andTheCountStored() {
        ValidatedReport validated = validator.validate(REPORT_ID, report(
                entry("rPast", 1L, 2L, new ReportDefinition(OffsetDateTime.parse("+300000-01-01T00:00:00Z"),
                        trigger(), List.of())),
                entry("rBefore", 1L, 2L, new ReportDefinition(OffsetDateTime.parse("1969-12-31T23:59:59Z"),
                        trigger(), List.of())),
                entry("rFirst", 1L, 2L, new ReportDefinition(OffsetDateTime.parse("1970-01-01T00:00:00Z"),
                        trigger(), List.of()))));

        assertThat(validated.definitions()).extracting(Reaction::reactionId).containsExactly("rFirst");
        assertThat(validated.counts()).hasSize(3);
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.INVALID_DEFINITION, 2));
    }

    @Test
    void definition_withoutIdentifiedAt_isIdentifiedAtTheReceipt() {
        ValidatedReport validated = validator.validate(REPORT_ID, report(entry(REACTION_ID, 1L, 2L, definition(trigger()))));

        assertThat(validated.definitions().getFirst().identifiedAt().toInstant())
                .isEqualTo(Instant.parse("2026-11-20T09:15:00Z"));
    }

    @Test
    void observation_lengthsAtTheirLimit_areStored_andPastThemTheDefinitionIsSkipped() {
        assertStored(observation("i".repeat(MAX_OBSERVATION_ID_LENGTH), "event", "Fqn", Map.of()));
        assertSkipped(observation("i".repeat(MAX_OBSERVATION_ID_LENGTH + 1), "event", "Fqn", Map.of()));
        assertStored(observation("id", "t".repeat(MAX_TYPE_LENGTH), "Fqn", Map.of()));
        assertSkipped(observation("id", "t".repeat(MAX_TYPE_LENGTH + 1), "Fqn", Map.of()));
        assertStored(observation("id", "event", "f".repeat(MAX_FQN_LENGTH), Map.of()));
        assertSkipped(observation("id", "event", "f".repeat(MAX_FQN_LENGTH + 1), Map.of()));
        assertStored(observation("id", "event", "Fqn", Map.of("k".repeat(MAX_PROPERTY_LENGTH), "v")));
        assertSkipped(observation("id", "event", "Fqn", Map.of("k".repeat(MAX_PROPERTY_LENGTH + 1), "v")));
        assertStored(observation("id", "event", "Fqn", Map.of("k", "v".repeat(MAX_PROPERTY_LENGTH))));
        assertSkipped(observation("id", "event", "Fqn", Map.of("k", "v".repeat(MAX_PROPERTY_LENGTH + 1))));
    }

    @Test
    void observation_typeAndFqnTogether_atTheLimitOfTheUniqueIndex_isStored_andPastItTheDefinitionIsSkipped() {
        String type = "t".repeat(MAX_TYPE_LENGTH);
        int room = MAX_INTERFACE_BYTES - MAX_TYPE_LENGTH;
        // Within the limit of 1024 characters of an FQN, but in bytes at and past the limit of the index
        assertStored(observation("id", type, TWO_BYTES.repeat(room / 2), Map.of()));
        assertSkipped(observation("id", type, TWO_BYTES.repeat(room / 2) + "x", Map.of()));
    }

    @Test
    void observation_ofAMessage_isCountedWithItsTopicForTheUniqueIndex() {
        // The FQN of a message is stored as "<topic>:<fqn>", with ":" in the topic percent-encoded to "%3A": a topic
        // within the limit of a property can still take the stored FQN past the limit of the index
        String fqn = "f".repeat(MAX_FQN_LENGTH);
        int fixed = "event".length() + ":".length() + fqn.length();
        int colons = (MAX_INTERFACE_BYTES - fixed) / 3;
        assertThat(fixed + 3 * colons).isEqualTo(MAX_INTERFACE_BYTES - 2);
        assertStored(observation("id", "event", fqn, Map.of("topic", ":".repeat(colons))));
        assertSkipped(observation("id", "event", fqn, Map.of("topic", ":".repeat(colons + 1))));
    }

    @Test
    void observation_missingOrBlankValues_skipTheDefinition() {
        assertSkipped(observation(null, "event", "Fqn", Map.of()));
        assertSkipped(observation(" ", "event", "Fqn", Map.of()));
        assertSkipped(observation("id", null, "Fqn", Map.of()));
        assertSkipped(observation("id", "", "Fqn", Map.of()));
        assertSkipped(observation("id", "event", null, Map.of()));
        assertSkipped(observation("id", "event", " ", Map.of()));
        Map<String, String> nullValue = new LinkedHashMap<>();
        nullValue.put("k", null);
        assertSkipped(observation("id", "event", "Fqn", nullValue));
        assertSkipped(observation("id", "event", "Fqn", Map.of(" ", "v")));
        // An empty value and no properties at all are valid
        assertStored(observation("id", "event", "Fqn", Map.of("k", "")));
        assertStored(observation("id", "event", "Fqn", null));
    }

    @Test
    void action_null_skipsTheDefinition() {
        List<ReportObservation> actions = new ArrayList<>();
        actions.add(null);

        ValidatedReport validated = validator.validate(REPORT_ID, report(
                entry(REACTION_ID, 1L, 2L, new ReportDefinition(null, trigger(), actions))));

        assertThat(validated.definitions()).isEmpty();
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.INVALID_DEFINITION, 1));
    }

    // --- content hash

    @Test
    void contentHash_isIndependentOfTheOrderOfTheFieldsAndOfUnknownFields() {
        JsonMapper json = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        String report = """
                {"schemaVersion": 1, "system": "jme", "component": "c",
                 "timeframe": {"start": "2026-11-20T10:05:00+01:00", "end": "2026-11-20T10:10:00+01:00"},
                 "entries": [{"reactionId": "r", "count": 3, "reactionModelVersion": 2,
                   "definition": {"trigger": {"id": "e", "type": "event", "fqn": "E",
                     "props": {"topic": "t", "a": "b"}}}}]}""";
        String reordered = """
                {"entries": [{"definition": {"trigger": {"props": {"a": "b", "topic": "t"}, "fqn": "E",
                     "type": "event", "id": "e"}}, "reactionModelVersion": 2, "count": 3, "reactionId": "r"}],
                 "unknown": {"anything": true},
                 "timeframe": {"end": "2026-11-20T10:10:00+01:00", "start": "2026-11-20T10:05:00+01:00"},
                 "component": "c", "system": "jme", "schemaVersion": 1}""";
        String otherCount = report.replace("\"count\": 3", "\"count\": 4");

        String hash = ReactionReportValidator.contentHash(json.readValue(report, ReactionReport.class));

        assertThat(hash).hasSize(64).isEqualTo(ReactionReportValidator.contentHash(
                json.readValue(reordered, ReactionReport.class)));
        assertThat(hash).isNotEqualTo(ReactionReportValidator.contentHash(
                json.readValue(otherCount, ReactionReport.class)));
        assertThat(validator.validate(REPORT_ID, json.readValue(report, ReactionReport.class)).contentHash())
                .isEqualTo(hash);
    }

    @Test
    void contentHash_isIndependentOfTheOrderOfTheEntries() {
        ReportEntry first = entry("r1", 1L, 2L, definition(trigger()));
        ReportEntry second = entry("r2", 5L, 2L, null);

        String hash = ReactionReportValidator.contentHash(report(first, second));

        assertThat(ReactionReportValidator.contentHash(report(second, first))).isEqualTo(hash);
        assertThat(ReactionReportValidator.contentHash(report(first))).isNotEqualTo(hash);
        assertThat(ReactionReportValidator.contentHash(report(first, first, second))).isNotEqualTo(hash);
    }

    // --- helpers

    private void assertStored(ReportObservation trigger) {
        ValidatedReport validated = validator.validate(REPORT_ID, report(entry(REACTION_ID, 1L, 2L, definition(trigger))));
        assertThat(validated.definitions()).describedAs("%s", trigger).hasSize(1);
        assertThat(validated.skipped()).isEmpty();
    }

    private void assertSkipped(ReportObservation trigger) {
        ValidatedReport validated = validator.validate(REPORT_ID, report(entry(REACTION_ID, 1L, 2L, definition(trigger))));
        assertThat(validated.definitions()).describedAs("%s", trigger).isEmpty();
        // The count of the entry is still stored
        assertThat(validated.counts()).hasSize(1);
        assertThat(validated.skipped()).containsExactly(Map.entry(ReportEntrySkipReason.INVALID_DEFINITION, 1));
    }

    private void assertRejected(ReactionReport report, String field) {
        assertThatThrownBy(() -> validator.validate(REPORT_ID, report))
                .isInstanceOf(InvalidReportException.class)
                .hasMessageContaining(field);
    }

    private static ReactionReport report(ReportEntry... entries) {
        return new ReactionReport(1, "jme", COMPONENT, timeframe(), Arrays.asList(entries));
    }

    private static ReportEntry entry(String reactionId, Long count, Long modelVersion, ReportDefinition definition) {
        return new ReportEntry(reactionId, count, modelVersion, definition);
    }

    private static ReportDefinition definition(ReportObservation trigger) {
        return new ReportDefinition(null, trigger, List.of());
    }

    private static ReportObservation trigger() {
        return observation("event:JmeRosOrderSubmittedEvent", "event", "JmeRosOrderSubmittedEvent",
                Map.of("topic", "jme-ros-order-submitted"));
    }

    private static ReportObservation observation(String id, String type, String fqn, Map<String, String> props) {
        return new ReportObservation(id, type, fqn, props);
    }

    private static ReportTimeframe timeframe() {
        return new ReportTimeframe(start(), start().plusMinutes(5));
    }

    private static OffsetDateTime start() {
        return OffsetDateTime.parse("2026-11-20T10:05:00+01:00");
    }
}
