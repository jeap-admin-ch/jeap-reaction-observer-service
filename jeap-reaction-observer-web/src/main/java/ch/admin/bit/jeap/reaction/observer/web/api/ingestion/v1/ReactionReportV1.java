package ch.admin.bit.jeap.reaction.observer.web.api.ingestion.v1;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * A reaction report: what a component observed in one closed interval, the counts of its reactions and, where it
 * still has to report them, their definitions.
 * <p>
 * Only an invalid envelope - the fields of this record - rejects the whole report. A field of an entry that breaks
 * a rule skips that entry or the part of it concerned, the others are stored.
 */
@Schema(name = "ReactionReportV1", description = """
        A reaction report: the counts of the reactions a component observed in one closed interval, each with its \
        definition where the reporter still has to report it. The report carries the same information as the events \
        reaction-identified-event and reactions-observed-event. Fields this version does not know are ignored.""")
public record ReactionReportV1(

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "1", maximum = "1", example = "1", description = """
                Version of this transport format, independent of the reaction model version and of the API \
                version. A report of a version the service does not know is rejected as a whole.""")
        Integer schemaVersion,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 1024, example = "jme", description = """
                The system of the reporting component, like publisher.system of the events. Stored in lower \
                case.""")
        String system,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 1024, example = "jme-ros-order-service",
                description = "The reporting component, like publisher.service of the events: its spring.application.name.")
        String component,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, format = "uuid",
                example = "5f0c6c1e-3c2b-4c39-9f43-0b1f1b0b6d1a", description = """
                A random UUID per closed interval, the same in every repetition of the report. The service \
                stores the counts of a report once, by this id.""")
        String reportId,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        TimeframeV1 timeframe,

        @ArraySchema(arraySchema = @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = """
                The counts of the interval. May be empty. A reaction counted under several reaction model \
                versions has an entry for each of them."""))
        List<ReportEntryV1> entries) {
}
