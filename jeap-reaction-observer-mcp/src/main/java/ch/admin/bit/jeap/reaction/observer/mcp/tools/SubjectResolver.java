package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.mcp.McpToolException;
import ch.admin.bit.jeap.reaction.observer.domain.ComponentRepository;
import ch.admin.bit.jeap.reaction.observer.domain.GraphNavigator;
import ch.admin.bit.jeap.reaction.observer.domain.SystemRepository;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Interface;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Message;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Predicate;

import static ch.admin.bit.jeap.reaction.observer.mcp.tools.ToolErrorCodes.COMPONENT_NOT_FOUND;
import static ch.admin.bit.jeap.reaction.observer.mcp.tools.ToolErrorCodes.INTERFACE_NOT_FOUND;
import static ch.admin.bit.jeap.reaction.observer.mcp.tools.ToolErrorCodes.REACTION_NOT_FOUND;
import static ch.admin.bit.jeap.reaction.observer.mcp.tools.ToolErrorCodes.SYSTEM_NOT_FOUND;

/**
 * Resolves the system, component, interface and reaction parameters of the tools, the same way in every tool.
 * <ul>
 *     <li>A system is matched ignoring case, as the REST API and the architecture repository do.</li>
 *     <li>A component is matched exactly, as the REST API does.</li>
 *     <li>An interface is given by its id ({@code I14}), by its FQN as reported, matched ignoring case, or by the
 *     name of a message type, which stands for all its variants.</li>
 * </ul>
 * A system or a component that is known, i.e. has an identified reaction, but has none within the statistics window,
 * is not an error: it has an empty answer.
 */
@Component
class SubjectResolver {

    private final SystemRepository systemRepository;
    private final ComponentRepository componentRepository;
    private final ReadTransactions transactions;

    SubjectResolver(SystemRepository systemRepository, ComponentRepository componentRepository,
                    ReadTransactions transactions) {
        this.systemRepository = systemRepository;
        this.componentRepository = componentRepository;
        this.transactions = transactions;
    }

    static Predicate<Reaction> ofSystem(String system) {
        return reaction -> reaction.system() != null && reaction.system().equalsIgnoreCase(system);
    }

    static Predicate<Reaction> ofComponent(String component) {
        return reaction -> component.equals(reaction.component());
    }

    /** Reactions of one of the systems. */
    static Predicate<Reaction> ofSystems(List<String> systems) {
        return reaction -> reaction.system() != null && systems.stream().anyMatch(reaction.system()::equalsIgnoreCase);
    }

    /** Reactions of one of the components. */
    static Predicate<Reaction> ofComponents(List<String> components) {
        return reaction -> components.contains(reaction.component());
    }

    /** Fails unless a reaction was ever identified for each of the systems, naming the first unknown one. */
    void requireKnownSystems(GraphNavigator navigator, List<String> systems) {
        List<String> notInGraph = systems.stream()
                .filter(system -> navigator.reactions().stream().noneMatch(ofSystem(system))).toList();
        if (notInGraph.isEmpty()) {
            return;
        }
        List<String> known = transactions.read(() -> systemRepository.getSystemNames().stream()
                .filter(Objects::nonNull).toList());
        for (String system : notInGraph) {
            if (known.stream().noneMatch(system::equalsIgnoreCase)) {
                throw systemNotFound(system);
            }
        }
    }

    /** Fails unless a reaction was ever identified for each of the components, naming the first unknown one. */
    void requireKnownComponents(GraphNavigator navigator, List<String> components) {
        List<String> notInGraph = components.stream()
                .filter(component -> navigator.reactions().stream().noneMatch(ofComponent(component))).toList();
        if (notInGraph.isEmpty()) {
            return;
        }
        Set<String> known = new HashSet<>(transactions.read(componentRepository::getComponentNames));
        for (String component : notInGraph) {
            if (!known.contains(component)) {
                throw componentNotFound(component);
            }
        }
    }

    static McpToolException systemNotFound(String system) {
        return new McpToolException(SYSTEM_NOT_FOUND, ("No reaction was ever observed for the system '%s'. Pass the "
                + "system name of the architecture repository, not an alias, or use get_observer_status without "
                + "filters to list the components and their systems.").formatted(system));
    }

    static McpToolException componentNotFound(String component) {
        return new McpToolException(COMPONENT_NOT_FOUND, ("No reaction was ever observed for the component '%s'. "
                + "Component names are matched exactly; use get_observer_status without filters to list the "
                + "components.").formatted(component));
    }

    /** The interfaces the parameter names, in the order of the graph; never empty. */
    List<Interface> interfaces(GraphNavigator navigator, String reference, String interfaceType) {
        Predicate<Interface> ofType = iface -> interfaceType == null || interfaceType.equalsIgnoreCase(iface.type());
        OptionalLong id = Ids.parseInterface(reference);
        List<Interface> found;
        if (id.isPresent()) {
            found = navigator.anInterface(id.getAsLong()).filter(ofType).stream().toList();
        } else {
            found = navigator.interfaces().stream()
                    .filter(ofType)
                    .filter(iface -> reference.equalsIgnoreCase(iface.fqn()))
                    .toList();
            if (found.isEmpty()) {
                found = navigator.interfaces().stream()
                        .filter(ofType)
                        .filter(iface -> iface instanceof Message message
                                && reference.equalsIgnoreCase(message.messageType()))
                        .toList();
            }
        }
        if (found.isEmpty()) {
            throw new McpToolException(INTERFACE_NOT_FOUND, ("The graph has no interface '%s'%s. Use find_interfaces "
                    + "to search the interfaces by a part of their name.").formatted(reference,
                    interfaceType == null ? "" : " of the type '" + interfaceType + "'"));
        }
        return found;
    }

    /** The reaction with the given id; it has to be in the graph. */
    Reaction reaction(GraphNavigator navigator, String reference) {
        OptionalLong id = Ids.parseReaction(reference);
        if (id.isEmpty()) {
            throw ToolParameters.invalid("Parameter 'reaction' must be a reaction id like R201.");
        }
        return navigator.reaction(id.getAsLong()).orElseThrow(() -> new McpToolException(REACTION_NOT_FOUND,
                ("The graph has no reaction %s. Reaction ids are ids of this stage, and a reaction leaves the graph "
                        + "when it was not reported within the statistics window.").formatted(reference)));
    }

    /** The reactions that have one of the interfaces as their trigger or as one of their actions. */
    static Set<Reaction> reactionsOf(GraphNavigator navigator, List<Interface> interfaces) {
        Set<Reaction> reactions = new LinkedHashSet<>();
        for (Interface iface : interfaces) {
            reactions.addAll(navigator.triggeredBy(iface));
            reactions.addAll(navigator.emittedBy(iface));
        }
        return reactions;
    }

    /**
     * Fails when interfaceType is given without interfaceRef: it narrows an ambiguous interfaceRef and filters
     * nothing on its own, so a call that relied on it as a filter would silently get an unfiltered answer.
     */
    static void requireInterfaceRefFor(String interfaceType, String interfaceRef) {
        if (interfaceType != null && interfaceRef == null) {
            throw ToolParameters.invalid("Parameter 'interfaceType' narrows 'interfaceRef' and needs it. To list "
                    + "the interfaces of a type, use find_interfaces.");
        }
    }

    /** The values of a list parameter as the result echoes them, or null. */
    static String joined(List<String> values) {
        return values == null ? null : String.join(",", values);
    }

    static void requireExactlyOne(String message, String... values) {
        long given = java.util.Arrays.stream(values).filter(Objects::nonNull).count();
        if (given != 1) {
            throw ToolParameters.invalid(message);
        }
    }
}
