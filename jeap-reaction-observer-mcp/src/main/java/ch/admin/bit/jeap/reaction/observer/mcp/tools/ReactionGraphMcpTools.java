package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.GraphNavigator;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.DayRange;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.IdentifiedComponent;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.ReactionFrequencyRepository;
import ch.admin.bit.jeap.reaction.observer.domain.lineage.ObservationTypeCatalog;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Interface;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.CauseStep;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.Causes;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.ComponentStatus;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.DeadEnd;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.EffectStep;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.Effects;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.GraphReaction;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.InterfaceMatches;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.InterfaceUsage;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.GraphQueries.Subgraph;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * MCP tools answering questions about the reaction graph of the stage: which reactions a system or a component
 * has, what an interface is used by, what caused a reaction and what it causes, and what the observer knows at all.
 * They read the graph the service holds in memory; only {@code get_observer_status} reads the database.
 * Authorized like the other tools, see {@link McpToolAccess}.
 */
@Component
@McpToolAccess
public class ReactionGraphMcpTools {

    public static final String GET_REACTION_GRAPH = "get_reaction_graph";
    public static final String FIND_INTERFACES = "find_interfaces";
    public static final String FIND_CAUSES = "find_causes";
    public static final String FIND_REACTIONS = "find_reactions";
    public static final String GET_OBSERVER_STATUS = "get_observer_status";

    static final int GRAPH_DEFAULT_LIMIT = 100;
    static final int GRAPH_MAX_LIMIT = 500;
    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 200;
    static final int MAX_DEPTH = 5;

    private static final String SYSTEM_DESCRIPTION = """
            Name of a system as in the architecture repository, matched ignoring case, standing for all its \
            components. Several systems, comma-separated, stand for all of them (at most 50).""";
    private static final String COMPONENT_DESCRIPTION = """
            Name of a component (the service that reported the reactions), matched exactly. Several components, \
            comma-separated, stand for all of them (at most 50).""";
    private static final String INTERFACE_DESCRIPTION = """
            An interface: its id (I14), its FQN as reported (e.g. a message type with variant, or \
            '<provider> <METHOD> <path>' for an HTTP operation), matched ignoring case, or the name of a message \
            type, which stands for all its variants. A message sent on several Kafka topics is one interface per \
            topic; its FQN and its message type stand for all of them.""";
    private static final String INTERFACE_TYPE_DESCRIPTION = """
            The observation type of interfaceRef, e.g. event, command or http_request, when the name is ambiguous. \
            Only together with interfaceRef.""";
    private static final String INCLUDE_SUPERSEDED_DESCRIPTION = """
            Also return SUPERSEDED reactions, those presumably replaced by a reaction of a later reaction model \
            version. Default false.""";
    private static final String OFFSET_DESCRIPTION = "Number of entries to skip. Default 0.";
    private static final String PAGING = """
             The result is paginated: total is the number of all matching entries; while nextOffset is set, call \
            again with offset=nextOffset to get the next page.""";
    private static final String GRAPH_FACTS = """
             A reaction is what a component does in response to its trigger (an event, a command or an HTTP \
            request), with the interfaces it acts on; it is an observation of what ran on this stage within the \
            statistics window (source.graphWindowFrom), not a specification. Ids are ids of this stage. median is \
            the median of the daily counts within the window. source tells which stage this is and when the graph \
            was built; it is rebuilt once a day.""";

    private final GraphView graphView;
    private final SubjectResolver resolver;
    private final SourceProvider sources;
    private final ReactionFrequencyRepository frequencyRepository;
    private final ReadTransactions transactions;
    private final ToolClock clock;
    private final RawCountWindow rawCountWindow;

    ReactionGraphMcpTools(GraphView graphView, SubjectResolver resolver, SourceProvider sources,
                          ReactionFrequencyRepository frequencyRepository, ReadTransactions transactions,
                          ToolClock clock, RawCountWindow rawCountWindow) {
        this.graphView = graphView;
        this.resolver = resolver;
        this.sources = sources;
        this.frequencyRepository = frequencyRepository;
        this.transactions = transactions;
        this.clock = clock;
        this.rawCountWindow = rawCountWindow;
    }

    public record ReactionGraphResult(Source source, Subject subject, long total, int hiddenSuperseded,
                                      List<GraphReaction> reactions, List<InterfaceRef> interfaces,
                                      Long nextOffset) {
    }

    public record InterfaceSearchResult(Source source, long total, List<InterfaceUsage> interfaces,
                                        Long nextOffset) {
    }

    public record CausesResult(Source source, Subject subject, int depth, List<CauseStep> steps,
                               List<InterfaceRef> interfaces, String deadEnd, boolean truncated) {
    }

    public record EffectsResult(Source source, Subject subject, int depth, List<EffectStep> steps,
                                List<DeadEnd> deadEnds, List<InterfaceRef> interfaces, boolean truncated) {
    }

    public record ObserverStatusResult(Source source, int releasedReactionModelVersion, int reactionsInGraph,
                                       int interfacesInGraph, long total, List<ComponentStatus> components,
                                       Long nextOffset) {
    }

    @McpTool(name = GET_REACTION_GRAPH, title = "Get reaction graph",
            description = """
                    Returns the reactions of a system, of a component or around an interface, with their edges: \
                    the trigger and the actions of each reaction (interface ids, the interfaces are listed in \
                    interfaces) and its predecessors and successors, reactions of another reaction model version \
                    that presumably show the same behaviour. For an interface, the reactions it triggers and \
                    those that act on it are returned. SUPERSEDED reactions are left out unless \
                    includeSuperseded is true; hiddenSuperseded says how many were left out. Pass exactly one of \
                    system, component and interfaceRef.""" + GRAPH_FACTS + PAGING,
            annotations = @McpTool.McpAnnotations(title = "Get reaction graph", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    @SuppressWarnings("java:S107")
    public ReactionGraphResult getReactionGraph(
            @McpToolParam(required = false, description = SYSTEM_DESCRIPTION) String system,
            @McpToolParam(required = false, description = COMPONENT_DESCRIPTION) String component,
            @McpToolParam(required = false, description = INTERFACE_DESCRIPTION) String interfaceRef,
            @McpToolParam(required = false, description = INTERFACE_TYPE_DESCRIPTION) String interfaceType,
            @McpToolParam(required = false, description = INCLUDE_SUPERSEDED_DESCRIPTION) Boolean includeSuperseded,
            @McpToolParam(required = false, description = OFFSET_DESCRIPTION) Integer offset,
            @McpToolParam(required = false, description = "Maximum number of reactions to return, 1 to "
                    + GRAPH_MAX_LIMIT + ". Default " + GRAPH_DEFAULT_LIMIT + ".") Integer limit) {
        List<String> systems = ToolParameters.list("system", system);
        List<String> components = ToolParameters.list("component", component);
        String ifaceRef = ToolParameters.optional("interfaceRef", interfaceRef);
        String type = ToolParameters.optional("interfaceType", interfaceType);
        SubjectResolver.requireExactlyOne("Pass exactly one of 'system', 'component' and 'interfaceRef'.",
                SubjectResolver.joined(systems), SubjectResolver.joined(components), ifaceRef);
        SubjectResolver.requireInterfaceRefFor(type, ifaceRef);
        boolean superseded = ToolParameters.flag(includeSuperseded, false);
        long first = ToolParameters.offset(offset);
        int max = ToolParameters.limit(limit, GRAPH_DEFAULT_LIMIT, GRAPH_MAX_LIMIT);

        GraphView.Indexed current = graphView.current();
        GraphNavigator navigator = current.navigator();
        Subject subject;
        Set<Reaction> reactions;
        if (systems != null) {
            resolver.requireKnownSystems(navigator, systems);
            subject = Subject.system(SubjectResolver.joined(systems));
            reactions = select(navigator, SubjectResolver.ofSystems(systems));
        } else if (components != null) {
            resolver.requireKnownComponents(navigator, components);
            subject = Subject.component(SubjectResolver.joined(components));
            reactions = select(navigator, SubjectResolver.ofComponents(components));
        } else {
            List<Interface> interfaces = resolver.interfaces(navigator, ifaceRef, type);
            subject = Subject.interfaces(interfaces.stream().map(InterfaceRef::of).toList());
            reactions = SubjectResolver.reactionsOf(navigator, interfaces);
        }
        Subgraph subgraph = GraphQueries.subgraph(navigator, reactions, superseded, first, max);
        return new ReactionGraphResult(sources.of(current.graph()), subject, subgraph.total(),
                subgraph.hiddenSuperseded(), subgraph.reactions(), subgraph.interfaces(), subgraph.nextOffset());
    }

    @McpTool(name = FIND_INTERFACES, title = "Find interfaces",
            description = """
                    Searches the interfaces of the graph: events, commands, HTTP operations and interfaces of \
                    other observation types. query matches a part of the FQN, of the message type or of the topic, \
                    ignoring case; system and component keep the interfaces their reactions are triggered by or \
                    act on. A message sent on several Kafka topics is listed once per topic, with its topic. \
                    Without any filter all interfaces are listed. Every interface has its id, to pass to the other \
                    tools, and how it is used: the number of active reactions that act on it (emittedBy) and that \
                    it triggers (triggers), with their components. An HTTP operation with callerNamed true was \
                    named by the caller, because the called service did not report it; its provider is the \
                    address the call went to. Entries are ordered by FQN.""" + PAGING,
            annotations = @McpTool.McpAnnotations(title = "Find interfaces", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    @SuppressWarnings("java:S107")
    public InterfaceSearchResult findInterfaces(
            @McpToolParam(required = false, description = """
                    A part of the FQN, of the message type or of the Kafka topic of a message, ignoring case.""")
            String query,
            @McpToolParam(required = false, description = """
                    Only interfaces of this observation type, e.g. event, command or http_request.""")
            String interfaceType,
            @McpToolParam(required = false, description = SYSTEM_DESCRIPTION) String system,
            @McpToolParam(required = false, description = COMPONENT_DESCRIPTION) String component,
            @McpToolParam(required = false, description = OFFSET_DESCRIPTION) Integer offset,
            @McpToolParam(required = false, description = "Maximum number of interfaces to return, 1 to " + MAX_LIMIT
                    + ". Default " + DEFAULT_LIMIT + ".") Integer limit) {
        String text = ToolParameters.optional("query", query);
        String type = ToolParameters.optional("interfaceType", interfaceType);
        List<String> systems = ToolParameters.list("system", system);
        List<String> components = ToolParameters.list("component", component);
        long first = ToolParameters.offset(offset);
        int max = ToolParameters.limit(limit, DEFAULT_LIMIT, MAX_LIMIT);

        GraphView.Indexed current = graphView.current();
        GraphNavigator navigator = current.navigator();
        Predicate<Reaction> ofSubject = subjectFilter(navigator, systems, components);
        InterfaceMatches matches = GraphQueries.interfaces(navigator, text, type, ofSubject, first, max);
        return new InterfaceSearchResult(sources.of(current.graph()), matches.total(), matches.interfaces(),
                matches.nextOffset());
    }

    @McpTool(name = FIND_CAUSES, title = "Find causes",
            description = """
                    Walks back from a reaction or an interface to what caused it: step 1 is the trigger of the \
                    reaction (or the interface itself), with the reactions that emit it; step 2 the triggers of \
                    those reactions, with the reactions that emit them; and so on up to depth. Each step names an \
                    interface (its id, listed in interfaces) and its emitters. The walk ends at a deadEnd: \
                    NO_PRODUCER_OBSERVED (no reaction on this stage was observed to emit the interface: it comes \
                    from outside, from a component that does not report, or was not emitted within the window), \
                    ACTION_ONLY_REACTION (the emitting reaction has no trigger, e.g. a scheduled job) or \
                    DEPTH_LIMIT. truncated is true when the walk stopped at its size limit. Pass exactly one of \
                    reaction and interfaceRef.""" + GRAPH_FACTS,
            annotations = @McpTool.McpAnnotations(title = "Find causes", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CausesResult findCauses(
            @McpToolParam(required = false, description = "Id of a reaction, e.g. R201.") String reaction,
            @McpToolParam(required = false, description = INTERFACE_DESCRIPTION) String interfaceRef,
            @McpToolParam(required = false, description = INTERFACE_TYPE_DESCRIPTION) String interfaceType,
            @McpToolParam(required = false, description = "How many steps to walk back, 1 to " + MAX_DEPTH
                    + ". Default 2.") Integer depth,
            @McpToolParam(required = false, description = INCLUDE_SUPERSEDED_DESCRIPTION) Boolean includeSuperseded) {
        String reactionRef = ToolParameters.optional("reaction", reaction);
        String ifaceRef = ToolParameters.optional("interfaceRef", interfaceRef);
        String type = ToolParameters.optional("interfaceType", interfaceType);
        SubjectResolver.requireExactlyOne("Pass exactly one of 'reaction' and 'interfaceRef'.", reactionRef,
                ifaceRef);
        SubjectResolver.requireInterfaceRefFor(type, ifaceRef);
        int steps = ToolParameters.range("depth", depth, 2, 1, MAX_DEPTH);
        boolean superseded = ToolParameters.flag(includeSuperseded, false);

        GraphView.Indexed current = graphView.current();
        GraphNavigator navigator = current.navigator();
        Subject subject;
        Causes causes;
        if (reactionRef != null) {
            Reaction subjectReaction = resolver.reaction(navigator, reactionRef);
            subject = Subject.reaction(ReactionRef.of(subjectReaction));
            causes = GraphQueries.causesOf(navigator, subjectReaction, steps, superseded);
        } else {
            List<Interface> interfaces = resolver.interfaces(navigator, ifaceRef, type);
            subject = Subject.interfaces(interfaces.stream().map(InterfaceRef::of).toList());
            causes = GraphQueries.causes(navigator, interfaces, steps, superseded);
        }
        return new CausesResult(sources.of(current.graph()), subject, steps, causes.steps(), causes.interfaces(),
                causes.deadEnd(), causes.truncated());
    }

    @McpTool(name = FIND_REACTIONS, title = "Find reactions",
            description = """
                    Walks forward from an interface or a reaction to what it causes: step 1 are the reactions the \
                    interface triggers (for a reaction: those its actions trigger), with their actions; step 2 \
                    the reactions those actions trigger; and so on up to depth. Every step names the triggering \
                    interface and the reaction. deadEnds lists the interfaces the walk stops at: \
                    NO_CONSUMER_OBSERVED (no reaction on this stage was observed to be triggered by it: it is \
                    consumed outside, by a component that does not report, or not at all) or DEPTH_LIMIT. \
                    truncated is true when the walk stopped at its size limit. Pass exactly one of interfaceRef \
                    and reaction.""" + GRAPH_FACTS,
            annotations = @McpTool.McpAnnotations(title = "Find reactions", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public EffectsResult findReactions(
            @McpToolParam(required = false, description = INTERFACE_DESCRIPTION) String interfaceRef,
            @McpToolParam(required = false, description = "Id of a reaction, e.g. R201.") String reaction,
            @McpToolParam(required = false, description = INTERFACE_TYPE_DESCRIPTION) String interfaceType,
            @McpToolParam(required = false, description = "How many steps to walk forward, 1 to " + MAX_DEPTH
                    + ". Default 1.") Integer depth,
            @McpToolParam(required = false, description = INCLUDE_SUPERSEDED_DESCRIPTION) Boolean includeSuperseded) {
        String ifaceRef = ToolParameters.optional("interfaceRef", interfaceRef);
        String reactionRef = ToolParameters.optional("reaction", reaction);
        String type = ToolParameters.optional("interfaceType", interfaceType);
        SubjectResolver.requireExactlyOne("Pass exactly one of 'interfaceRef' and 'reaction'.", ifaceRef,
                reactionRef);
        SubjectResolver.requireInterfaceRefFor(type, ifaceRef);
        int steps = ToolParameters.range("depth", depth, 1, 1, MAX_DEPTH);
        boolean superseded = ToolParameters.flag(includeSuperseded, false);

        GraphView.Indexed current = graphView.current();
        GraphNavigator navigator = current.navigator();
        Subject subject;
        List<Interface> start;
        if (reactionRef != null) {
            Reaction subjectReaction = resolver.reaction(navigator, reactionRef);
            subject = Subject.reaction(ReactionRef.of(subjectReaction));
            start = navigator.actionsOf(subjectReaction);
        } else {
            start = resolver.interfaces(navigator, ifaceRef, type);
            subject = Subject.interfaces(start.stream().map(InterfaceRef::of).toList());
        }
        Effects effects = GraphQueries.effects(navigator, start, steps, superseded);
        return new EffectsResult(sources.of(current.graph()), subject, steps, effects.steps(), effects.deadEnds(),
                effects.interfaces(), effects.truncated());
    }

    @McpTool(name = GET_OBSERVER_STATUS, title = "Get observer status",
            description = """
                    Returns what the reaction observer of this stage knows: the components reactions were ever \
                    identified for, with their system, the number of their reactions, how many of them are in the \
                    graph (reported within the statistics window) and the last day one was counted. A component \
                    with inGraph false reported no reaction within the window - it may no longer run on this stage, \
                    or have stopped reporting. source tells the stage, when the graph was built, the days with \
                    daily counts (aggregatedDays) and from when the raw counts are complete (rawCountsFrom). \
                    releasedReactionModelVersion is the highest reaction model version this observer supports. \
                    Use it first to learn the system and component names and the windows the count tools accept. \
                    An unknown system or component fails with SYSTEM_NOT_FOUND or COMPONENT_NOT_FOUND. Components \
                    are ordered by system, ignoring case, and name.""" + PAGING,
            annotations = @McpTool.McpAnnotations(title = "Get observer status", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public ObserverStatusResult getObserverStatus(
            @McpToolParam(required = false, description = SYSTEM_DESCRIPTION) String system,
            @McpToolParam(required = false, description = COMPONENT_DESCRIPTION) String component,
            @McpToolParam(required = false, description = OFFSET_DESCRIPTION) Integer offset,
            @McpToolParam(required = false, description = "Maximum number of components to return, 1 to "
                    + MAX_LIMIT + ". Default " + DEFAULT_LIMIT + ".") Integer limit) {
        List<String> systems = ToolParameters.list("system", system);
        List<String> components = ToolParameters.list("component", component);
        long first = ToolParameters.offset(offset);
        int max = ToolParameters.limit(limit, DEFAULT_LIMIT, MAX_LIMIT);

        GraphView.Indexed current = graphView.current();
        GraphNavigator navigator = current.navigator();
        StatusData data = transactions.read(() -> new StatusData(frequencyRepository.identifiedComponents(),
                clock.daysOver(frequencyRepository.aggregatedDays()), frequencyRepository.firstRawCountDay()));
        requireKnown(data.components(), systems, components);
        List<ComponentStatus> all = GraphQueries.componentStatus(navigator, data.components(),
                filter(systems, components));
        List<ComponentStatus> page = ResultPage.slice(all, first, max);
        Source source = sources.of(current.graph(), data.aggregatedDays().orElse(null),
                clock.at(rawCountWindow.completeFrom(data.firstRawCountDay())));
        return new ObserverStatusResult(source, ObservationTypeCatalog.RELEASED.releasedModelVersion(),
                navigator.reactions().size(), navigator.interfaces().size(), all.size(), page,
                ResultPage.nextOffset(page.size(), all.size(), first));
    }

    // Like the other tools, rather than an empty list an agent cannot tell from a system without components
    private static void requireKnown(List<IdentifiedComponent> identified, List<String> systems,
                                     List<String> components) {
        for (String component : components == null ? List.<String>of() : components) {
            if (identified.stream().noneMatch(c -> component.equals(c.name()))) {
                throw SubjectResolver.componentNotFound(component);
            }
        }
        for (String system : systems == null ? List.<String>of() : systems) {
            if (identified.stream().noneMatch(c -> system.equalsIgnoreCase(c.system()))) {
                throw SubjectResolver.systemNotFound(system);
            }
        }
    }

    private record StatusData(List<IdentifiedComponent> components, Optional<DayRange> aggregatedDays,
                              Optional<LocalDate> firstRawCountDay) {
    }

    private Predicate<Reaction> subjectFilter(GraphNavigator navigator, List<String> systems,
                                              List<String> components) {
        if (systems != null) {
            resolver.requireKnownSystems(navigator, systems);
        }
        if (components != null) {
            resolver.requireKnownComponents(navigator, components);
        }
        return filter(systems, components);
    }

    /** Reactions of one of the systems and of one of the components; null when neither is given. */
    private static Predicate<Reaction> filter(List<String> systems, List<String> components) {
        Predicate<Reaction> filter = systems == null ? null : SubjectResolver.ofSystems(systems);
        if (components != null) {
            Predicate<Reaction> ofComponents = SubjectResolver.ofComponents(components);
            filter = filter == null ? ofComponents : filter.and(ofComponents);
        }
        return filter;
    }

    private static Set<Reaction> select(GraphNavigator navigator, Predicate<Reaction> filter) {
        Set<Reaction> reactions = new LinkedHashSet<>();
        navigator.reactions().stream().filter(filter).forEach(reactions::add);
        return reactions;
    }
}
