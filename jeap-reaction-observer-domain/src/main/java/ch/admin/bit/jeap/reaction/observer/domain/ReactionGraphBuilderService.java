package ch.admin.bit.jeap.reaction.observer.domain;

import ch.admin.bit.jeap.reaction.observer.domain.lineage.Lineage;
import ch.admin.bit.jeap.reaction.observer.domain.lineage.Lineage.PredecessorLink;
import ch.admin.bit.jeap.reaction.observer.domain.lineage.ObservationTypeCatalog;
import ch.admin.bit.jeap.reaction.observer.domain.models.ReactionStatistics;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredInterface;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredObservation;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredReaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Action;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Edge;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Graph;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Interface;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Node;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Predecessor;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.ReactionStatus;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Trigger;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@AllArgsConstructor
@Component
@Slf4j
public class ReactionGraphBuilderService {

    private final ReactionRepository reactionRepository;
    private final ObservedReactionsAggregatedRepository observedReactionsAggregatedRepository;
    private final InterfaceNodeFactory interfaceNodeFactory;

    /**
     * The graph of the reactions reported since the given day, with their statistics, the edges to their possible
     * predecessors and their status.
     */
    public Graph buildGraph(LocalDate fromDate) {
        // Only present reactions that were reported within the statistics period, also with a count of zero.
        // Reactions are never deleted; they are merely hidden while not reported and reappear as soon as
        // they are reported again.
        // The reactions reported are those with statistics, which are read once: every reaction of the graph has
        // its median, also when an aggregation runs meanwhile.
        //
        // The two reads below are deliberately not one transaction; none is needed. What the graph states - the
        // reactions in it, their statistics, the predecessor edges and the status - comes from the statistics,
        // which one query reads, and from the structure of the reactions, which never changes once a reaction is
        // stored. A reaction stored after the statistics were read has none and is left out. So the graph is the
        // one of the moment the statistics were read. The only value read afterwards that can change is the model
        // version of the last identification, which merely stands in for presentation (presentedModelVersionOf):
        // an identification arriving between the two reads shows as if it had arrived just before them, which it
        // could as well have.
        Map<Long, ReactionStatistics> statistics =
                observedReactionsAggregatedRepository.getStatisticsPerReaction(fromDate);
        // In the order of their ids, as the interfaces further down: the nodes of the graph are in the same order
        // whatever order the reactions are read in. The order decides where two stored interfaces are the same
        // message type and variant: the graph of that message in the API v1 is the one of the first.
        List<RegisteredReaction> reactions = reactionRepository.findAllRegistered().stream()
                .filter(reaction -> statistics.containsKey(reaction.id()))
                .sorted(Comparator.comparingLong(RegisteredReaction::id))
                .toList();

        // Derived before any reaction node is created: a node is immutable and carries its status, and nodes and
        // edges have to hold the same Reaction records - GraphExtractor matches an edge to its node by value.
        Lineage lineage = Lineage.derive(ObservationTypeCatalog.RELEASED, reactions, statistics);
        log.info("Derived the lineage of {} reactions: {} predecessor edges, {} superseded reactions",
                reactions.size(), lineage.predecessorLinks().size(), lineage.supersededReactionIds().size());

        return graphOf(reactions, statistics, lineage);
    }

    private Graph graphOf(List<RegisteredReaction> reactions, Map<Long, ReactionStatistics> statistics,
                          Lineage lineage) {
        List<Edge> edges = new ArrayList<>();
        Map<Long, Reaction> reactionNodes = new LinkedHashMap<>();
        // One node per registered interface, whichever reactions refer to it
        Map<Long, Interface> interfaceNodes = new TreeMap<>();

        for (RegisteredReaction reaction : reactions) {
            Reaction reactionNode = reactionNodeOf(reaction, statistics.get(reaction.id()), lineage);
            reactionNodes.put(reaction.id(), reactionNode);

            if (reaction.hasTrigger()) {
                // The median belongs to the reaction, so the node carries it as well as the trigger edge - a
                // reaction nothing triggered has no edge to carry it.
                Interface triggerNode = interfaceNodeOf(reaction.trigger(), interfaceNodes);
                edges.add(Trigger.builder()
                        .source(triggerNode)
                        .target(reactionNode)
                        .median(reactionNode.median())
                        .build());
            }
            for (RegisteredObservation action : reaction.actions()) {
                Interface actionNode = interfaceNodeOf(action, interfaceNodes);
                edges.add(Action.builder()
                        .source(reactionNode)
                        .target(actionNode)
                        .build());
            }
        }
        // The links are a set: in the order of the ids of their ends, the edges are in the same order on every
        // instance of the service
        lineage.predecessorLinks().stream()
                .sorted(Comparator.comparingLong(PredecessorLink::successorId)
                        .thenComparingLong(PredecessorLink::predecessorId))
                .forEach(link -> edges.add(Predecessor.builder()
                        .source(reactionNodes.get(link.successorId()))
                        .target(reactionNodes.get(link.predecessorId()))
                        .build()));

        List<Node> nodes = new ArrayList<>(reactionNodes.values());
        nodes.addAll(interfaceNodes.values());
        return new Graph(nodes, edges);
    }

    private Interface interfaceNodeOf(RegisteredObservation observation, Map<Long, Interface> interfaceNodes) {
        RegisteredInterface observed = observation.observedInterface();
        return interfaceNodes.computeIfAbsent(observed.id(),
                id -> interfaceNodeFactory.create(id, observed.type(), observed.fqn()));
    }

    private static Reaction reactionNodeOf(RegisteredReaction reaction, ReactionStatistics reactionStatistics,
                                           Lineage lineage) {
        return Reaction.builder()
                .id(reaction.id())
                .component(reaction.component())
                .system(reaction.system())
                .median(reactionStatistics.median())
                .lastObserved(reactionStatistics.lastObserved())
                .reactionModelVersion(presentedModelVersionOf(reaction, reactionStatistics))
                .status(lineage.isSuperseded(reaction.id()) ? ReactionStatus.SUPERSEDED : ReactionStatus.ACTIVE)
                .build();
    }

    /**
     * The reaction model version a reaction is presented with: the one of the last day it was observed on. Where
     * that is not known - the reaction was only reported with counts of zero, or its last day was aggregated
     * without a model version - the one of its last identification stands in, which can differ from the model
     * version that counted. It is for presentation only; no rule relies on it.
     */
    private static int presentedModelVersionOf(RegisteredReaction reaction, ReactionStatistics reactionStatistics) {
        Integer lastModelVersion = reactionStatistics.lastModelVersion();
        return lastModelVersion != null ? lastModelVersion : reaction.lastIdentifiedByModelVersion();
    }
}
