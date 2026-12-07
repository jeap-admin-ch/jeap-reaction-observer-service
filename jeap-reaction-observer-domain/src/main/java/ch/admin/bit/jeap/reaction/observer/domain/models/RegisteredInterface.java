package ch.admin.bit.jeap.reaction.observer.domain.models;

/**
 * An interface the observer registered: what triggers and actions of {@link RegisteredReaction registered reactions}
 * were observed on. The observation type and stored FQN identify the registered interface.
 *
 * @param id   the id the observer gave the interface, which is the id of its node in the graph
 * @param type the observation type as it was reported, e.g. {@code event} or {@code http_request}
 * @param topic the topic decoded from the FQN; empty means unknown, null means the legacy FQN format
 * @param fqn  the stored FQN: the reported name before activation; afterwards, message FQNs have an escaped topic
 *             prefix followed by a colon and the reported name (an empty prefix means unknown)
 */
public record RegisteredInterface(long id, String type, String fqn, String topic) {
    public RegisteredInterface(long id, String type, String fqn) {
        this(id, type, fqn, null);
    }
}
