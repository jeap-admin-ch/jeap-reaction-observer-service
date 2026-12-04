package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;

/** Another reaction a reaction is linked with, and its status. */
public record ReactionLink(String id, String status) {

    static ReactionLink of(Reaction reaction) {
        return new ReactionLink(Ids.reaction(reaction.id()), reaction.status().name());
    }
}
