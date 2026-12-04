package ch.admin.bit.jeap.reaction.observer.domain;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Action;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Edge;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Graph;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Interface;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Node;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Predecessor;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Trigger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The nodes of a graph by id and its edges by both of their ends, so that a neighbourhood is looked up rather than
 * searched. Built once per graph; immutable afterwards, and safe to share between threads.
 * <p>
 * Every list keeps the order of the graph, which is the same on every instance of the service.
 */
public final class GraphNavigator {

    private final Graph graph;
    private final Map<Long, Reaction> reactions = new LinkedHashMap<>();
    private final Map<Long, Interface> interfaces = new LinkedHashMap<>();
    private final Map<Long, Interface> triggerOf = new HashMap<>();
    private final Map<Long, List<Interface>> actionsOf = new HashMap<>();
    private final Map<Long, List<Reaction>> triggeredBy = new HashMap<>();
    private final Map<Long, List<Reaction>> emittedBy = new HashMap<>();
    private final Map<Long, List<Reaction>> predecessorsOf = new HashMap<>();
    private final Map<Long, List<Reaction>> successorsOf = new HashMap<>();

    private GraphNavigator(Graph graph) {
        this.graph = graph;
        for (Node node : graph.nodes()) {
            if (node instanceof Reaction reaction) {
                reactions.put(reaction.id(), reaction);
            } else if (node instanceof Interface iface) {
                interfaces.put(iface.id(), iface);
            }
        }
        for (Edge edge : graph.edges()) {
            if (edge instanceof Trigger trigger) {
                triggerOf.put(trigger.target().id(), trigger.source());
                add(triggeredBy, trigger.source().id(), trigger.target());
            } else if (edge instanceof Action action) {
                add(actionsOf, action.source().id(), action.target());
                add(emittedBy, action.target().id(), action.source());
            } else if (edge instanceof Predecessor predecessor) {
                add(predecessorsOf, predecessor.source().id(), predecessor.target());
                add(successorsOf, predecessor.target().id(), predecessor.source());
            }
        }
    }

    public static GraphNavigator of(Graph graph) {
        return new GraphNavigator(graph);
    }

    public Graph graph() {
        return graph;
    }

    /** All reactions, in the order of the graph. */
    public List<Reaction> reactions() {
        return List.copyOf(reactions.values());
    }

    /** All interfaces, in the order of the graph. */
    public List<Interface> interfaces() {
        return List.copyOf(interfaces.values());
    }

    public Optional<Reaction> reaction(long id) {
        return Optional.ofNullable(reactions.get(id));
    }

    public Optional<Interface> anInterface(long id) {
        return Optional.ofNullable(interfaces.get(id));
    }

    /** The trigger of a reaction, empty for a reaction without one. */
    public Optional<Interface> triggerOf(Reaction reaction) {
        return Optional.ofNullable(triggerOf.get(reaction.id()));
    }

    /** The interfaces a reaction acts on, in the order of its actions. */
    public List<Interface> actionsOf(Reaction reaction) {
        return actionsOf.getOrDefault(reaction.id(), List.of());
    }

    /** The reactions the interface triggers. */
    public List<Reaction> triggeredBy(Interface iface) {
        return triggeredBy.getOrDefault(iface.id(), List.of());
    }

    /** The reactions that have the interface as one of their actions. */
    public List<Reaction> emittedBy(Interface iface) {
        return emittedBy.getOrDefault(iface.id(), List.of());
    }

    /** The possible predecessors of a reaction: the targets of its predecessor edges. */
    public List<Reaction> predecessorsOf(Reaction reaction) {
        return predecessorsOf.getOrDefault(reaction.id(), List.of());
    }

    /** The reactions that have the given one as a possible predecessor. */
    public List<Reaction> successorsOf(Reaction reaction) {
        return successorsOf.getOrDefault(reaction.id(), List.of());
    }

    private static <T> void add(Map<Long, List<T>> map, long key, T value) {
        map.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
    }
}
