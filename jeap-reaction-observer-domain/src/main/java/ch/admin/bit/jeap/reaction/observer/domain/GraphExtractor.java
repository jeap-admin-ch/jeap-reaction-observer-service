package ch.admin.bit.jeap.reaction.observer.domain;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
@Slf4j
public class GraphExtractor {

    /**
     * The subgraph of the system with the given name, whatever the case it is spelled in. Two names are the same
     * system exactly where {@link #getSystemRelatedGraphs} has one key for them.
     */
    public Graph getSystemRelatedGraph(Graph graph, String systemName) {
        String systemKey = systemKeyOf(systemName);
        return getFilteredGraph(graph, reaction ->
                systemKey != null && systemKey.equals(systemKeyOf(reaction.system())));
    }

    /** What two spellings of the name of one system have in common, or null for no system. */
    private static String systemKeyOf(String systemName) {
        return systemName == null ? null : systemName.toLowerCase(Locale.ROOT);
    }

    public Graph getComponentRelatedGraph(Graph graph, String componentName) {
        return getFilteredGraph(graph, reaction -> reaction.component().equals(componentName));
    }

    public Graph getMessageRelatedGraph(Graph graph, String messageType, String variant) {
        List<Message> messages = graph.nodes().stream()
                .filter(Message.class::isInstance)
                .map(Message.class::cast)
                .filter(message -> message.messageType().equals(messageType) && Objects.equals(message.variant(), variant))
                .toList();
        return interfacesRelatedGraph(messages, EdgeIndex.of(graph));
    }

    /**
     * The subgraph of <b>every</b> system in one pass, keyed by the lower-cased system name.
     * <p>
     * Equivalent to calling {@link #getSystemRelatedGraph} for each system, and that equivalence is what
     * {@code GraphExtractorTest} asserts - but at the cost of one pass over the nodes and one over the edges
     * instead of one of each per system. It is what makes fingerprinting every subgraph of a landscape on
     * every refresh affordable.
     * <p>
     * <b>Lower-cased keys</b>, because {@link #getSystemRelatedGraph} matches a system ignoring case: two
     * spellings of one system are one subgraph there and have to be one entry here.
     */
    public Map<String, Graph> getSystemRelatedGraphs(Graph graph) {
        return getFilteredGraphs(graph, reaction -> systemKeyOf(reaction.system()));
    }

    /**
     * The subgraph of <b>every</b> component in one pass, keyed by the component name.
     * <p>
     * The counterpart of {@link #getSystemRelatedGraphs}; the key is exact, because
     * {@link #getComponentRelatedGraph} matches a component name exactly.
     */
    public Map<String, Graph> getComponentRelatedGraphs(Graph graph) {
        return getFilteredGraphs(graph, Reaction::component);
    }

    /**
     * The subgraph of <b>every</b> message type and variant in one pass, including all their topic-specific nodes.
     * <p>
     * Equivalent to calling {@link #getMessageRelatedGraph} for each of them, again asserted by the tests. The
     * neighbourhood of one message is small; what this avoids is walking every edge of the graph four times
     * for each of them.
     * <p>
     * Meant for a graph of messages only, which is what the API v1 serves (see {@link MessageGraphFilter}).
     */
    public Map<MessageKey, Graph> getMessageRelatedGraphs(Graph graph) {
        EdgeIndex index = EdgeIndex.of(graph);
        Map<MessageKey, List<Message>> messagesByKey = new LinkedHashMap<>();
        for (Node node : graph.nodes()) {
            if (node instanceof Message message) {
                MessageKey key = new MessageKey(message.messageType(), message.variant());
                messagesByKey.computeIfAbsent(key, ignored -> new ArrayList<>()).add(message);
            }
        }
        Map<MessageKey, Graph> graphs = new LinkedHashMap<>();
        messagesByKey.forEach((key, messages) -> graphs.put(key, interfacesRelatedGraph(messages, index)));
        return graphs;
    }

    /**
     * The subgraph of one interface of any kind: every reaction that has the interface as its trigger or as one of
     * its actions, <b>whole</b> - with its trigger and all its actions, whatever kind of interface they are.
     * <p>
     * One level, as the message graphs are: a reaction that is only connected to one of the neighbouring interfaces
     * is not part of it.
     *
     * @return the subgraph, or an empty graph when the graph has no interface with this id
     */
    public Graph getInterfaceRelatedGraph(Graph graph, long interfaceId) {
        return graph.nodes().stream()
                .filter(node -> node instanceof Interface && node.id() == interfaceId)
                .map(Interface.class::cast)
                .findFirst()
                .map(iface -> interfaceRelatedGraph(iface, EdgeIndex.of(graph)))
                .orElseGet(() -> new Graph(List.of(), List.of()));
    }

    /**
     * The subgraph of <b>every</b> interface in one pass, keyed by the id of the interface.
     * <p>
     * Equivalent to calling {@link #getInterfaceRelatedGraph} for each of them, asserted by the tests.
     */
    public Map<Long, Graph> getInterfaceRelatedGraphs(Graph graph) {
        EdgeIndex index = EdgeIndex.of(graph);
        Map<Long, Graph> graphs = new LinkedHashMap<>();
        for (Node node : graph.nodes()) {
            if (node instanceof Interface iface) {
                graphs.computeIfAbsent(iface.id(), ignored -> interfaceRelatedGraph(iface, index));
            }
        }
        return graphs;
    }

    private static Graph interfaceRelatedGraph(Interface iface, EdgeIndex index) {
        return interfacesRelatedGraph(List.of(iface), index);
    }

    private static Graph interfacesRelatedGraph(List<? extends Interface> interfaces, EdgeIndex index) {
        Set<Reaction> relatedReactions = new LinkedHashSet<>();
        for (Interface iface : interfaces) {
            index.triggersBySource().getOrDefault(iface, List.of())
                    .forEach(trigger -> relatedReactions.add(trigger.target()));
            index.actionsByTarget().getOrDefault(iface, List.of())
                    .forEach(action -> relatedReactions.add(action.source()));
        }

        // The related reactions with every edge of theirs, and the interfaces at the other ends
        Set<Node> relevantNodes = new LinkedHashSet<>();
        relevantNodes.addAll(interfaces);
        relevantNodes.addAll(relatedReactions);
        List<Edge> relevantEdges = new ArrayList<>();
        for (Reaction reaction : relatedReactions) {
            for (Trigger trigger : index.triggersByTarget().getOrDefault(reaction, List.of())) {
                relevantNodes.add(trigger.source());
                relevantEdges.add(trigger);
            }
            for (Action action : index.actionsBySource().getOrDefault(reaction, List.of())) {
                relevantNodes.add(action.target());
                relevantEdges.add(action);
            }
            // Never pulls a reaction in: an edge between two reactions is part of a view only if both are
            index.predecessorsBySource().getOrDefault(reaction, List.of()).stream()
                    .filter(predecessor -> relatedReactions.contains(predecessor.target()))
                    .forEach(relevantEdges::add);
        }
        return new Graph(List.copyOf(relevantNodes), List.copyOf(relevantEdges));
    }

    /** The edges of a graph by each of their ends, so that a neighbourhood is looked up rather than searched. */
    private record EdgeIndex(Map<Interface, List<Trigger>> triggersBySource,
                             Map<Reaction, List<Trigger>> triggersByTarget,
                             Map<Interface, List<Action>> actionsByTarget,
                             Map<Reaction, List<Action>> actionsBySource,
                             Map<Reaction, List<Predecessor>> predecessorsBySource) {

        static EdgeIndex of(Graph graph) {
            EdgeIndex index = new EdgeIndex(new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(),
                    new HashMap<>());
            for (Edge edge : graph.edges()) {
                if (edge instanceof Trigger trigger) {
                    index.triggersBySource.computeIfAbsent(trigger.source(), key -> new ArrayList<>()).add(trigger);
                    index.triggersByTarget.computeIfAbsent(trigger.target(), key -> new ArrayList<>()).add(trigger);
                } else if (edge instanceof Action action) {
                    index.actionsByTarget.computeIfAbsent(action.target(), key -> new ArrayList<>()).add(action);
                    index.actionsBySource.computeIfAbsent(action.source(), key -> new ArrayList<>()).add(action);
                } else if (edge instanceof Predecessor predecessor) {
                    index.predecessorsBySource.computeIfAbsent(predecessor.source(), key -> new ArrayList<>())
                            .add(predecessor);
                }
            }
            return index;
        }
    }

    /**
     * One filtered subgraph per key a reaction belongs to. A reaction whose key is null belongs to none - the
     * way a reaction without a system is in no system's subgraph.
     */
    private Map<String, Graph> getFilteredGraphs(Graph graph, Function<Reaction, String> keyOf) {
        Map<String, List<Reaction>> reactionsByKey = new LinkedHashMap<>();
        for (Node node : graph.nodes()) {
            if (node instanceof Reaction reaction) {
                String key = keyOf.apply(reaction);
                if (key != null) {
                    reactionsByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(reaction);
                }
            }
        }

        Map<String, List<Edge>> edgesByKey = new LinkedHashMap<>();
        Map<Reaction, List<String>> keysByReaction = new HashMap<>();
        reactionsByKey.forEach((key, reactions) ->
                reactions.forEach(reaction ->
                        keysByReaction.computeIfAbsent(reaction, r -> new ArrayList<>()).add(key)));
        for (Edge edge : graph.edges()) {
            keysOf(edge, keysByReaction)
                    .forEach(key -> edgesByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(edge));
        }

        Map<String, Graph> graphs = new LinkedHashMap<>();
        reactionsByKey.forEach((key, reactions) -> {
            List<Edge> edges = edgesByKey.getOrDefault(key, List.of());
            // In the same order as getFilteredGraph
            Set<Node> nodes = new LinkedHashSet<>(reactions);
            edges.forEach(edge -> interfaceOf(edge).ifPresent(nodes::add));
            graphs.put(key, new Graph(List.copyOf(nodes), List.copyOf(edges)));
        });
        return graphs;
    }

    /**
     * The keys of the subgraphs an edge is part of: those of its reaction, and for an edge between two reactions
     * those both of them have - such an edge is part of a view only if both its reactions are.
     */
    private static List<String> keysOf(Edge edge, Map<Reaction, List<String>> keysByReaction) {
        if (edge instanceof Predecessor predecessor) {
            List<String> keysOfTarget = keysByReaction.getOrDefault(predecessor.target(), List.of());
            return keysByReaction.getOrDefault(predecessor.source(), List.of()).stream()
                    .filter(keysOfTarget::contains)
                    .toList();
        }
        Reaction reaction = reactionOf(edge);
        return reaction == null ? List.of() : keysByReaction.getOrDefault(reaction, List.of());
    }

    /** The reaction a trigger or an action belongs to: a trigger's target, an action's source. */
    private static Reaction reactionOf(Edge edge) {
        if (edge instanceof Trigger trigger) {
            return trigger.target();
        }
        if (edge instanceof Action action) {
            return action.source();
        }
        return null;
    }

    /** The interface at the other end of a trigger or an action from its reaction; an edge of another kind has none. */
    private static Optional<Interface> interfaceOf(Edge edge) {
        if (edge instanceof Trigger trigger) {
            return Optional.of(trigger.source());
        }
        if (edge instanceof Action action) {
            return Optional.of(action.target());
        }
        return Optional.empty();
    }

    /** A message graph's grouping key: its type and variant, across all Kafka topics. */
    public record MessageKey(String messageType, String variant) {
    }

    public Graph getFilteredGraph(Graph graph, Predicate<Reaction> reactionFilter) {
        // Filter all Reaction nodes based on the given predicate
        List<Reaction> relevantReactions = graph.nodes().stream()
                .filter(node -> node instanceof Reaction reaction && reactionFilter.test(reaction))
                .map(Reaction.class::cast)
                .toList();

        if (relevantReactions.isEmpty()) {
            log.warn("No reactions found for filter. Returning empty graph.");
            return new Graph(List.of(), List.of());
        }

        // Collect all Trigger and Action edges related to those Reactions, and the edges between two of them:
        // an edge between two reactions is part of a view only if both its reactions are
        Set<Reaction> relevant = new HashSet<>(relevantReactions);
        List<Edge> relevantEdges = graph.edges().stream()
                .filter(edge -> {
                    if (edge instanceof Trigger trigger) {
                        return relevant.contains(trigger.target());
                    } else if (edge instanceof Action action) {
                        return relevant.contains(action.source());
                    } else if (edge instanceof Predecessor predecessor) {
                        return relevant.contains(predecessor.source()) && relevant.contains(predecessor.target());
                    }
                    return false;
                })
                .toList();

        // The reactions, and then the interfaces connected via those edges, each in the order of the graph. The set
        // keeps that order: the hash of a node depends on the start of the JVM, so a HashSet would hand the nodes
        // of the same subgraph out in another order on each instance of the service.
        Set<Node> relevantNodes = new LinkedHashSet<>(relevantReactions);
        relevantEdges.forEach(edge -> interfaceOf(edge).ifPresent(relevantNodes::add));

        // Return the filtered subgraph
        return new Graph(List.copyOf(relevantNodes), relevantEdges);
    }
}
