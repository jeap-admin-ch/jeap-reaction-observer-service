package ch.admin.bit.jeap.reaction.observer.domain.lineage;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.HttpOperation;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Message;

import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.stream.Collectors;

/**
 * Says from which reaction model version on the reaction observer library observes each observation type, and up to
 * which reaction model version this is confirmed. It answers what an earlier model version could not see of a
 * reaction, which is what {@link Lineage} derives predecessors from.
 * <p>
 * <b>Maintained by hand, on purpose.</b> A type may only be added, and the released model version only be raised,
 * for a reaction model version that is <b>additive</b>:
 * <ol>
 *     <li>it only makes new types visible, and the ids of the observations visible before stay the same,</li>
 *     <li>it groups observations into reactions as before - in particular, an action without a trigger still is a
 *     reaction of its own,</li>
 *     <li>its new actions do not push actions visible before out of a limit of the library.</li>
 * </ol>
 * Deriving the catalogue from the data ("first seen with version n") would take every future model version for
 * additive unchecked. Until someone has confirmed a model version here, no predecessor is derived for reactions it
 * counted.
 *
 * @param sinceModelVersionByType the reaction model version each known observation type is observed from, by the
 *                                type in lower case
 * @param releasedModelVersion    the highest reaction model version the catalogue is confirmed for
 */
public record ObservationTypeCatalog(Map<String, Integer> sinceModelVersionByType, int releasedModelVersion) {

    /** The reaction model version every emitter has at least: nothing was observed before it. */
    public static final int FIRST_MODEL_VERSION = 1;

    /** The catalogue the service works with. */
    public static final ObservationTypeCatalog RELEASED = new ObservationTypeCatalog(Map.of(
            Message.OBSERVATION_TYPE_EVENT, 1,
            Message.OBSERVATION_TYPE_COMMAND, 1,
            HttpOperation.OBSERVATION_TYPE, 2), 2);

    public ObservationTypeCatalog {
        sinceModelVersionByType = sinceModelVersionByType.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(type -> type.getKey().toLowerCase(Locale.ROOT),
                        Map.Entry::getValue));
    }

    /**
     * The reaction model version the type is observed from, ignoring the case of the type as the graph does, or
     * empty for a type the catalogue does not know.
     */
    public OptionalInt sinceModelVersion(String observationType) {
        Integer since = observationType == null
                ? null
                : sinceModelVersionByType.get(observationType.toLowerCase(Locale.ROOT));
        return since == null ? OptionalInt.empty() : OptionalInt.of(since);
    }
}
