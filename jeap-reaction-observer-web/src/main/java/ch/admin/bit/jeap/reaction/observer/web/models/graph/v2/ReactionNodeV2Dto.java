package ch.admin.bit.jeap.reaction.observer.web.models.graph.v2;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.time.LocalDate;

/**
 * A reaction node of the API v2.
 */
@Schema(description = "A reaction: what a component does when one interface triggers it")
@Getter
@SuperBuilder(toBuilder = true)
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ReactionNodeV2Dto extends NodeV2Dto {

    @Schema(description = "The component reacting")
    private final String component;
    @Schema(description = "The system of the component")
    private final String system;
    @Schema(description = "Median of the daily observation counts within the statistics window, also those of "
                          + "zero. Always a number, from 0: a reaction is in a graph only if it was reported within "
                          + "the window, also with a count of zero.",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private final Integer median;
    @Schema(description = "ACTIVE or SUPERSEDED. SUPERSEDED means presumably superseded: the reaction has a "
                          + "PREDECESSOR edge pointing to it from a reaction that was last observed on a later day "
                          + "than itself. A presumption, not a proof that the reaction no longer occurs. Not a "
                          + "closed set: treat an unknown value as unknown.",
            example = "ACTIVE")
    private final String status;
    @Schema(description = "Reaction model version of the last day the reaction was observed on (lastObserved), the "
                          + "highest should there be several. Where that is not known, the one of the last "
                          + "identification of the reaction. For presentation: it says what was observed, e.g. 1 "
                          + "says that HTTP requests were not observed, not that there were none.",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private final int reactionModelVersion;
    @Schema(description = "The last day within the statistics window on which the reaction was counted with a "
                          + "count greater than zero: the day on which the reporting interval of that count began, "
                          + "in the time zone of the service. null when the reaction was only reported with counts "
                          + "of zero within the window.",
            type = "string", format = "date", nullable = true, requiredMode = Schema.RequiredMode.REQUIRED,
            example = "2026-11-30")
    private final LocalDate lastObserved;

    @Override
    public String getNodeType() {
        return REACTION;
    }

    public static ReactionNodeV2Dto from(Reaction reaction) {
        return builder()
                .id(NodeV2Id.ofReaction(reaction.id()))
                .component(reaction.component())
                .system(reaction.system())
                .median(reaction.median())
                .status(reaction.status().name())
                .reactionModelVersion(reaction.reactionModelVersion())
                .lastObserved(reaction.lastObserved())
                .build();
    }
}
