package ch.admin.bit.jeap.reaction.observer.domain;

/**
 * Where the reaction graph of this instance can be read from, for readers besides the REST API. Implemented by the
 * holder of the graph, which replaces it with every refresh.
 */
public interface ReactionGraphSource {

    /** The graph as of now. Read it once per request and answer from that one object. */
    CurrentReactionGraph current();
}
