package ch.admin.bit.jeap.reaction.observer.domain.models;

/**
 * An interface the observer registered: what triggers and actions of {@link RegisteredReaction registered reactions}
 * were observed on, by its observation type and its name. Every observation of the same type and name refers to the
 * same registered interface.
 *
 * @param id   the id the observer gave the interface, which is the id of its node in the graph
 * @param type the observation type as it was reported, e.g. {@code event} or {@code http_request}
 * @param fqn  the fully qualified name of the interface as it was reported
 */
public record RegisteredInterface(long id, String type, String fqn) {
}
