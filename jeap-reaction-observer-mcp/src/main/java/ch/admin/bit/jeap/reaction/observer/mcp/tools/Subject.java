package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import java.util.List;

/**
 * What a parameter of a tool was resolved to, so that an agent sees which interfaces a message type stood for.
 *
 * @param kind       SYSTEM, COMPONENT, INTERFACE or REACTION
 * @param name       the system or the component
 * @param interfaces the interfaces, for an interface subject
 * @param reaction   the reaction, for a reaction subject
 */
public record Subject(String kind, String name, List<InterfaceRef> interfaces, ReactionRef reaction) {

    static Subject system(String name) {
        return new Subject("SYSTEM", name, null, null);
    }

    static Subject component(String name) {
        return new Subject("COMPONENT", name, null, null);
    }

    static Subject interfaces(List<InterfaceRef> interfaces) {
        return new Subject("INTERFACE", null, interfaces, null);
    }

    static Subject reaction(ReactionRef reaction) {
        return new Subject("REACTION", null, null, reaction);
    }
}
