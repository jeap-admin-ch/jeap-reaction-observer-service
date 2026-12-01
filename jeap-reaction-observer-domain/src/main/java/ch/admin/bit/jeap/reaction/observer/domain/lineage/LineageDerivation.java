package ch.admin.bit.jeap.reaction.observer.domain.lineage;

import ch.admin.bit.jeap.reaction.observer.domain.lineage.Lineage.PredecessorLink;
import ch.admin.bit.jeap.reaction.observer.domain.models.ReactionStatistics;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredObservation;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredReaction;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Derives a {@link Lineage}: every reaction that takes part is looked up by its structure, and for every reaction
 * the structures an earlier reaction model version would have reported are looked up there. There is no comparison
 * of reactions in pairs.
 */
final class LineageDerivation {

    private final ObservationTypeCatalog catalog;
    private final Map<Long, ReactionStatistics> statistics;

    LineageDerivation(ObservationTypeCatalog catalog, Map<Long, ReactionStatistics> statistics) {
        this.catalog = catalog;
        this.statistics = statistics;
    }

    Lineage derive(Collection<RegisteredReaction> reactions) {
        // Who takes part, and where to find the participants with a given structure
        List<Participant> participants = participantsAmong(reactions);
        Map<Structure, List<Participant>> participantsByStructure = participants.stream()
                .collect(Collectors.groupingBy(participant -> Structure.of(participant.reaction())));

        // Every participant is looked at as a possible successor: an edge to each of its predecessors, and a
        // predecessor is superseded once one of its successors was observed on a later day
        Set<PredecessorLink> links = new HashSet<>();
        Set<Long> superseded = new HashSet<>();
        for (Participant successor : participants) {
            for (Participant predecessor : predecessorsOf(successor, participantsByStructure)) {
                links.add(new PredecessorLink(successor.id(), predecessor.id()));
                if (successor.lastObserved().isAfter(predecessor.lastObserved())) {
                    superseded.add(predecessor.id());
                }
            }
        }
        return new Lineage(links, superseded);
    }

    private List<Participant> participantsAmong(Collection<RegisteredReaction> reactions) {
        return reactions.stream()
                .filter(this::takesPart)
                .map(reaction -> new Participant(reaction, statistics.get(reaction.id())))
                .toList();
    }

    /**
     * The predecessors of a possible successor: for each of its thresholds, the participants that have the
     * structure of one of its earlier views and were only counted by model versions below the threshold.
     */
    private Set<Participant> predecessorsOf(Participant successor,
                                            Map<Structure, List<Participant>> participantsByStructure) {
        // In the order they are found in, which a predecessor found at more than one threshold does not change
        Set<Participant> predecessors = new LinkedHashSet<>();
        for (int threshold : thresholdsToProjectAt(successor)) {
            earlierViewsOf(successor.reaction(), threshold)
                    .flatMap(earlierView -> participantsByStructure.getOrDefault(earlierView, List.of()).stream())
                    .filter(candidate -> isOnlyCountedBelow(candidate, threshold))
                    .forEach(predecessors::add);
        }
        return predecessors;
    }

    /**
     * Only a reaction that was executed within the window takes part, at either end: a reaction only reported with
     * counts of zero is no evidence of an execution. And only a reaction of known types: what a type of a later
     * library means for the structure of a reaction is not known here.
     */
    private boolean takesPart(RegisteredReaction reaction) {
        ReactionStatistics reactionStatistics = statistics.get(reaction.id());
        return reactionStatistics != null
               && reactionStatistics.isObserved()
               && observationsOf(reaction).allMatch(this::isOfKnownType);
    }

    /**
     * The thresholds of a possible successor: the model versions from which on one of its types is observed, and
     * below which a model version therefore saw less of it. None for a reaction that cannot be a successor:
     * <ul>
     *     <li>a reaction without a trigger is a single action, which looks the same to every model version that
     *     sees it;</li>
     *     <li>a reaction of the types of the first model version has no earlier view;</li>
     *     <li>a reaction whose highest model version is unknown, is above the released one, or is one that cannot
     *     see all of its types: for a model version that is not confirmed to be additive the earlier views are not
     *     known, and an emitter that reports what its model version does not observe is not one to derive
     *     from.</li>
     * </ul>
     * A day of the successor without a model version does not matter, other than for a predecessor: such days are
     * only written by a service that predates the model version of a daily count, at a time without a model
     * version above the released one.
     */
    private SortedSet<Integer> thresholdsToProjectAt(Participant successor) {
        SortedSet<Integer> none = new TreeSet<>();
        if (!successor.reaction().hasTrigger()) {
            return none;
        }
        SortedSet<Integer> thresholds = observationsOf(successor.reaction())
                .map(this::sinceModelVersion)
                .filter(since -> since > ObservationTypeCatalog.FIRST_MODEL_VERSION)
                .collect(Collectors.toCollection(TreeSet::new));
        Integer maxModelVersion = successor.statistics().maxModelVersion();
        boolean countedByAModelVersionToProjectFrom = !thresholds.isEmpty()
                && maxModelVersion != null
                && maxModelVersion >= thresholds.last()
                && maxModelVersion <= catalog.releasedModelVersion();
        return countedByAModelVersionToProjectFrom ? thresholds : none;
    }

    /**
     * The structures a model version below the threshold would have reported for the reaction: what is left of it
     * without the observations of the types that are observed from the threshold on.
     * <ul>
     *     <li>With its trigger left: the one reaction of the trigger and the actions left, also when none is.</li>
     *     <li>Without its trigger: one reaction per action left, without a trigger - the library reports an action
     *     outside of a trigger as a reaction of its own. This is the one place where the service reproduces a rule
     *     of the library.</li>
     * </ul>
     * A view has at least one observation less than the reaction - the one whose type gave the threshold - so a
     * reaction is never its own earlier view, and the edges form no cycle.
     * <p>
     * Assumes that an HTTP request was the outermost trigger of its thread. The reports do not show a trigger
     * handled within another one, so this cannot be checked here.
     */
    private Stream<Structure> earlierViewsOf(RegisteredReaction reaction, int threshold) {
        Set<RegisteredObservation> actionsLeft = reaction.actions().stream()
                .filter(action -> sinceModelVersion(action) < threshold)
                .collect(Collectors.toSet());
        if (sinceModelVersion(reaction.trigger()) < threshold) {
            return Stream.of(new Structure(reaction.component(), reaction.trigger(), actionsLeft));
        }
        return actionsLeft.stream()
                .map(action -> new Structure(reaction.component(), null, Set.of(action)));
    }

    /**
     * Whether every count of the reaction within the window is known to come from a model version below the
     * threshold. A model version from the threshold on that counted the reaction reported an execution with exactly
     * this structure: the reaction then is a variant of its own and not an earlier view. A day without a model
     * version could be such a count, which the highest known model version alone would not show.
     */
    private static boolean isOnlyCountedBelow(Participant candidate, int threshold) {
        ReactionStatistics candidateStatistics = candidate.statistics();
        return candidateStatistics.modelVersionsKnown()
               && candidateStatistics.maxModelVersion() != null
               && candidateStatistics.maxModelVersion() < threshold;
    }

    private boolean isOfKnownType(RegisteredObservation observation) {
        return catalog.sinceModelVersion(observation.interfaceType()).isPresent();
    }

    /** Of an observation of a reaction that takes part, whose types are all known. */
    private int sinceModelVersion(RegisteredObservation observation) {
        return catalog.sinceModelVersion(observation.interfaceType()).orElseThrow();
    }

    private static Stream<RegisteredObservation> observationsOf(RegisteredReaction reaction) {
        return Stream.concat(Stream.ofNullable(reaction.trigger()), reaction.actions().stream());
    }

    /** A reaction that takes part, with its statistics. */
    private record Participant(RegisteredReaction reaction, ReactionStatistics statistics) {

        long id() {
            return reaction.id();
        }

        LocalDate lastObserved() {
            return statistics.lastObserved();
        }
    }

    /**
     * What two reactions have to share to be the same to an emitter: the component, the trigger - or none - and
     * the set of actions, compared exactly. Similarity and subsets do not count.
     */
    private record Structure(String component, RegisteredObservation trigger, Set<RegisteredObservation> actions) {

        static Structure of(RegisteredReaction reaction) {
            return new Structure(reaction.component(), reaction.trigger(), new HashSet<>(reaction.actions()));
        }
    }
}
