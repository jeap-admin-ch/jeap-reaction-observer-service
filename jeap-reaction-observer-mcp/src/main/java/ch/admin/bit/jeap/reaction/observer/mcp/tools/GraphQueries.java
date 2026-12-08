package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.GraphNavigator;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.IdentifiedComponent;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.HttpOperation;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Interface;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Message;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.ReactionStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * The answers of the graph tools, computed from a graph navigator. Free of MCP and Spring, so that they can be tested
 * on a graph built in the test.
 */
public final class GraphQueries {

    /** At most this many nodes (interfaces and reactions) are walked by {@link #causes} and {@link #effects}. */
    static final int MAX_WALKED_NODES = 300;

    static final String NO_PRODUCER_OBSERVED = "NO_PRODUCER_OBSERVED";
    static final String ACTION_ONLY_REACTION = "ACTION_ONLY_REACTION";
    static final String NO_CONSUMER_OBSERVED = "NO_CONSUMER_OBSERVED";
    static final String DEPTH_LIMIT = "DEPTH_LIMIT";

    private GraphQueries() {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // get_reaction_graph
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * A reaction of a subgraph with its edges. The trigger and the actions are interface ids, listed in the
     * {@code interfaces} of the result.
     */
    public record GraphReaction(ReactionRef reaction, String trigger, List<String> actions, List<ReactionLink> predecessors,
                         List<ReactionLink> successors) {
    }

    public record Subgraph(long total, int hiddenSuperseded, List<GraphReaction> reactions, List<InterfaceRef> interfaces,
                    Long nextOffset) {
    }

    static Subgraph subgraph(GraphNavigator navigator, Set<Reaction> reactions, boolean includeSuperseded,
                             long offset, int limit) {
        List<Reaction> shown = reactions.stream().filter(visible(includeSuperseded)).toList();
        int hidden = reactions.size() - shown.size();
        List<Reaction> page = ResultPage.slice(shown, offset, limit);
        Map<Long, Interface> interfaces = new LinkedHashMap<>();
        List<GraphReaction> entries = new ArrayList<>();
        for (Reaction reaction : page) {
            String trigger = navigator.triggerOf(reaction).map(iface -> {
                interfaces.putIfAbsent(iface.id(), iface);
                return Ids.anInterface(iface.id());
            }).orElse(null);
            List<String> actions = new ArrayList<>();
            for (Interface action : navigator.actionsOf(reaction)) {
                interfaces.putIfAbsent(action.id(), action);
                actions.add(Ids.anInterface(action.id()));
            }
            entries.add(new GraphReaction(ReactionRef.of(reaction), trigger, actions,
                    links(navigator.predecessorsOf(reaction)), links(navigator.successorsOf(reaction))));
        }
        return new Subgraph(shown.size(), hidden, entries, refs(interfaces.values()),
                ResultPage.nextOffset(page.size(), shown.size(), offset));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // find_interfaces
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * An interface found, with how it is used in the graph.
     *
     * @param emittedBy           the number of active reactions that have it as an action
     * @param triggers            the number of active reactions it triggers
     * @param emittingComponents  the components of those emitting reactions
     * @param consumingComponents the components of those triggered reactions
     * @param callerNamed         true for an HTTP operation the caller named, because the called service did not
     *                            report it; its provider is where the call went, not a component name
     */
    public record InterfaceUsage(InterfaceRef anInterface, int emittedBy, int triggers, List<String> emittingComponents,
                          List<String> consumingComponents, boolean callerNamed) {
    }

    public record InterfaceMatches(long total, List<InterfaceUsage> interfaces, Long nextOffset) {
    }

    static InterfaceMatches interfaces(GraphNavigator navigator, String query, String interfaceType,
                                       Predicate<Reaction> ofSubject, long offset, int limit) {
        String needle = query == null ? null : query.toLowerCase(Locale.ROOT);
        List<Interface> found = navigator.interfaces().stream()
                .filter(iface -> interfaceType == null || interfaceType.equalsIgnoreCase(iface.type()))
                .filter(iface -> needle == null || matches(iface, needle))
                .filter(iface -> ofSubject == null || usedBy(navigator, iface, ofSubject))
                .sorted(Comparator.comparing(Interface::fqn, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(GraphQueries::topicOf, Comparator.nullsFirst(String.CASE_INSENSITIVE_ORDER))
                        .thenComparingLong(Interface::id))
                .toList();
        List<InterfaceUsage> page = ResultPage.slice(found, offset, limit).stream()
                .map(iface -> usage(navigator, iface))
                .toList();
        return new InterfaceMatches(found.size(), page, ResultPage.nextOffset(page.size(), found.size(), offset));
    }

    private static boolean matches(Interface iface, String needle) {
        if (contains(iface.fqn(), needle)) {
            return true;
        }
        return iface instanceof Message message
                && (contains(message.messageType(), needle) || contains(message.topic(), needle));
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }

    private static String topicOf(Interface iface) {
        return iface instanceof Message message ? message.topic() : null;
    }

    // Like the usage, only by reactions that are not superseded: otherwise an interface would be listed for a subject
    // with none of its reactions
    private static boolean usedBy(GraphNavigator navigator, Interface iface, Predicate<Reaction> ofSubject) {
        Predicate<Reaction> shown = visible(false).and(ofSubject);
        return navigator.triggeredBy(iface).stream().anyMatch(shown)
                || navigator.emittedBy(iface).stream().anyMatch(shown);
    }

    private static InterfaceUsage usage(GraphNavigator navigator, Interface iface) {
        List<Reaction> emitters = navigator.emittedBy(iface).stream().filter(visible(false)).toList();
        List<Reaction> consumers = navigator.triggeredBy(iface).stream().filter(visible(false)).toList();
        boolean callerNamed = iface instanceof HttpOperation operation && operation.provider() != null
                && operation.provider().startsWith("//");
        return new InterfaceUsage(InterfaceRef.of(iface), emitters.size(), consumers.size(), components(emitters),
                components(consumers), callerNamed);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // find_causes
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * A reaction that has the interface of a step as an action.
     *
     * @param triggeredBy the id of its trigger, which is the interface of the next step; null for a dead end
     * @param deadEnd     why the walk stops at this reaction, or null
     */
    public record Emitter(ReactionRef reaction, String triggeredBy, String deadEnd) {
    }

    /**
     * An interface on the way back from the subject, and the reactions that emit it.
     *
     * @param depth   1 for the trigger of the subject, 2 for the triggers of the reactions that emit it, ...
     * @param deadEnd NO_PRODUCER_OBSERVED when no reaction in the graph emits it, or null
     */
    public record CauseStep(int depth, String anInterface, List<Emitter> emittedBy, String deadEnd) {
    }

    /**
     * @param deadEnd ACTION_ONLY_REACTION when the subject is a reaction without a trigger, so nothing caused it
     *                that the graph knows of
     */
    public record Causes(List<CauseStep> steps, List<InterfaceRef> interfaces, String deadEnd, boolean truncated) {
    }

    static Causes causes(GraphNavigator navigator, List<Interface> start, int depth, boolean includeSuperseded) {
        Walk walk = new Walk();
        List<CauseStep> steps = new ArrayList<>();
        List<Interface> level = new ArrayList<>();
        for (Interface iface : start) {
            if (walk.visit(iface)) {
                level.add(iface);
            }
        }
        for (int current = 1; current <= depth && !level.isEmpty(); current++) {
            List<Interface> next = new ArrayList<>();
            for (Interface iface : level) {
                if (walk.full()) {
                    walk.truncated = true;
                    break;
                }
                List<Reaction> emitters = navigator.emittedBy(iface).stream()
                        .filter(visible(includeSuperseded)).toList();
                List<Emitter> entries = new ArrayList<>();
                for (Reaction emitter : emitters) {
                    if (walk.full()) {
                        walk.truncated = true;
                        break;
                    }
                    if (!walk.visit(emitter)) {
                        continue;
                    }
                    Interface trigger = navigator.triggerOf(emitter).orElse(null);
                    String deadEnd = null;
                    if (trigger == null) {
                        deadEnd = ACTION_ONLY_REACTION;
                    } else if (current == depth) {
                        deadEnd = DEPTH_LIMIT;
                        walk.note(trigger);
                    } else if (walk.visit(trigger)) {
                        next.add(trigger);
                    }
                    entries.add(new Emitter(ReactionRef.of(emitter),
                            trigger == null ? null : Ids.anInterface(trigger.id()), deadEnd));
                }
                steps.add(new CauseStep(current, Ids.anInterface(iface.id()), entries,
                        emitters.isEmpty() ? NO_PRODUCER_OBSERVED : null));
            }
            level = next;
        }
        return new Causes(steps, refs(walk.interfaces.values()), null, walk.truncated);
    }

    static Causes causesOf(GraphNavigator navigator, Reaction reaction, int depth, boolean includeSuperseded) {
        return navigator.triggerOf(reaction)
                .map(trigger -> causes(navigator, List.of(trigger), depth, includeSuperseded))
                .orElseGet(() -> new Causes(List.of(), List.of(), ACTION_ONLY_REACTION, false));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // find_reactions
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * A reaction reached from the subject.
     *
     * @param depth       1 for the reactions the subject triggers, 2 for those their actions trigger, ...
     * @param triggeredBy the id of the interface that triggers it
     * @param actions     the ids of its actions
     */
    public record EffectStep(int depth, String triggeredBy, ReactionRef reaction, List<String> actions) {
    }

    /**
     * An interface the walk stops at.
     *
     * @param reason NO_CONSUMER_OBSERVED when no reaction in the graph is triggered by it, DEPTH_LIMIT when the walk
     *               would have gone on
     */
    public record DeadEnd(int depth, String anInterface, String reason) {
    }

    public record Effects(List<EffectStep> steps, List<DeadEnd> deadEnds, List<InterfaceRef> interfaces,
                   boolean truncated) {
    }

    static Effects effects(GraphNavigator navigator, List<Interface> start, int depth, boolean includeSuperseded) {
        Walk walk = new Walk();
        List<EffectStep> steps = new ArrayList<>();
        List<DeadEnd> deadEnds = new ArrayList<>();
        List<Interface> level = new ArrayList<>();
        for (Interface iface : start) {
            if (walk.visit(iface)) {
                level.add(iface);
            }
        }
        for (int current = 1; !level.isEmpty(); current++) {
            List<Interface> next = new ArrayList<>();
            for (Interface iface : level) {
                List<Reaction> consumers = navigator.triggeredBy(iface).stream()
                        .filter(visible(includeSuperseded)).toList();
                if (consumers.isEmpty()) {
                    deadEnds.add(new DeadEnd(current, Ids.anInterface(iface.id()), NO_CONSUMER_OBSERVED));
                    continue;
                }
                if (current > depth) {
                    deadEnds.add(new DeadEnd(current, Ids.anInterface(iface.id()), DEPTH_LIMIT));
                    continue;
                }
                for (Reaction consumer : consumers) {
                    if (walk.full()) {
                        walk.truncated = true;
                        break;
                    }
                    if (!walk.visit(consumer)) {
                        continue;
                    }
                    List<String> actions = new ArrayList<>();
                    for (Interface action : navigator.actionsOf(consumer)) {
                        actions.add(Ids.anInterface(action.id()));
                        if (walk.visit(action)) {
                            next.add(action);
                        }
                    }
                    steps.add(new EffectStep(current, Ids.anInterface(iface.id()), ReactionRef.of(consumer),
                            actions));
                }
            }
            level = next;
        }
        return new Effects(steps, deadEnds, refs(walk.interfaces.values()), walk.truncated);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // get_observer_status
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * What the observer knows about a component.
     *
     * @param reactionsIdentified the number of reactions ever identified for it
     * @param reactionsInGraph    the number of them that were reported within the statistics window
     * @param lastObserved        the last day one of its reactions was counted above zero within the window
     * @param inGraph             whether the component has a reaction in the graph
     */
    public record ComponentStatus(String name, String system, long reactionsIdentified, int reactionsInGraph,
                           LocalDate lastObserved, boolean inGraph) {
    }

    static List<ComponentStatus> componentStatus(GraphNavigator navigator, List<IdentifiedComponent> identified,
                                                 Predicate<Reaction> ofSubject) {
        Map<String, List<Reaction>> inGraph = new HashMap<>();
        for (Reaction reaction : navigator.reactions()) {
            inGraph.computeIfAbsent(reaction.component(), c -> new ArrayList<>()).add(reaction);
        }
        List<ComponentStatus> result = new ArrayList<>();
        for (IdentifiedComponent component : identified) {
            Reaction probe = Reaction.builder().id(0).component(component.name()).system(component.system()).build();
            if (ofSubject != null && !ofSubject.test(probe)) {
                continue;
            }
            List<Reaction> reactions = inGraph.getOrDefault(component.name(), List.of());
            LocalDate lastObserved = reactions.stream().map(Reaction::lastObserved).filter(Objects::nonNull)
                    .max(Comparator.naturalOrder()).orElse(null);
            result.add(new ComponentStatus(component.name(), component.system(), component.reactions(),
                    reactions.size(), lastObserved, !reactions.isEmpty()));
        }
        // Ignoring case, like the system parameter: a system some components report in capitals is not sorted apart,
        // so its components stay ordered by name whatever spelling they report
        result.sort(Comparator.comparing(ComponentStatus::system, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                .thenComparing(ComponentStatus::name)
                .thenComparing(ComponentStatus::system, Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    // ---------------------------------------------------------------------------------------------------------------

    static Predicate<Reaction> visible(boolean includeSuperseded) {
        return reaction -> includeSuperseded || reaction.status() != ReactionStatus.SUPERSEDED;
    }

    private static List<ReactionLink> links(List<Reaction> reactions) {
        return reactions.stream().map(ReactionLink::of).toList();
    }

    private static List<InterfaceRef> refs(Iterable<Interface> interfaces) {
        List<InterfaceRef> refs = new ArrayList<>();
        interfaces.forEach(iface -> refs.add(InterfaceRef.of(iface)));
        return refs;
    }

    private static List<String> components(List<Reaction> reactions) {
        return List.copyOf(new TreeSet<>(reactions.stream().map(Reaction::component).filter(Objects::nonNull)
                .toList()));
    }

    /** The nodes a walk has visited, and the interfaces it shows. */
    private static final class Walk {
        private final Map<Long, Interface> interfaces = new LinkedHashMap<>();
        private final Set<Long> reactions = new HashSet<>();
        private boolean truncated;

        boolean visit(Interface iface) {
            return interfaces.putIfAbsent(iface.id(), iface) == null;
        }

        void note(Interface iface) {
            interfaces.putIfAbsent(iface.id(), iface);
        }

        boolean visit(Reaction reaction) {
            return reactions.add(reaction.id());
        }

        boolean full() {
            return interfaces.size() + reactions.size() >= MAX_WALKED_NODES;
        }
    }
}
