package ch.admin.bit.jeap.reaction.observer.web.ingestionapi;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * How often a reaction was observed in the interval, and optionally its definition.
 * <p>
 * The numbers are read as {@code long}, so that a value out of the range the service stores skips the entry
 * instead of failing the whole report.
 */
@Schema(name = "ReportEntry", description = """
        How often a reaction was observed in the interval, under one reaction model version. An entry that breaks a \
        rule is skipped, the other entries of the report are stored. The definition and the count are checked \
        separately: a count of a known reaction is stored even if its definition is invalid, and a valid definition \
        is stored even if its count is invalid.""")
public record ReportEntry(

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "event:JmeRosOrderSubmittedEvent#3f2a", description = """
                The id of the reaction as the reporter computed it, with the same meaning as in the events. At most \
                2048 characters, and together with the component at most 2400 bytes in UTF-8, else the entry is \
                skipped. A count of a reaction the service does not know and \
                that has no definition in the report is skipped.""")
        String reactionId,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "42", description = """
                How often the reaction was observed in the interval: from 1 to 2147483647, else the count is \
                skipped.""")
        Long count,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "2", description = """
                The reaction model version the reaction was observed under. Every version from 1 to 2147483647 is \
                accepted, also one the service does not know yet; with another value, the entry is skipped.""")
        Long reactionModelVersion,

        @Schema(description = """
                The definition of the reaction, if the reporter has not reported it yet or reports it again. A \
                known reaction keeps its structure and identification timestamp; only its reaction model version \
                is updated.""")
        ReportDefinition definition) {
}
