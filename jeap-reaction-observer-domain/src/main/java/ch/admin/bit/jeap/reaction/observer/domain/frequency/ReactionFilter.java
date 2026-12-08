package ch.admin.bit.jeap.reaction.observer.domain.frequency;

import java.util.Collection;
import java.util.List;

/**
 * Which reactions a count query is about. All given criteria must match; a null criterion does not restrict.
 *
 * @param systems      systems of which a reaction has to belong to one, matched ignoring case
 * @param components   components of which a reaction has to belong to one, matched exactly
 * @param reactionIds  the reactions
 * @param interfaceIds interfaces of which a reaction has to have one as its trigger or as one of its actions
 */
public record ReactionFilter(Collection<String> systems, Collection<String> components, Collection<Long> reactionIds,
                             Collection<Long> interfaceIds) {

    public ReactionFilter {
        systems = systems == null ? null : List.copyOf(systems);
        components = components == null ? null : List.copyOf(components);
        reactionIds = reactionIds == null ? null : List.copyOf(reactionIds);
        interfaceIds = interfaceIds == null ? null : List.copyOf(interfaceIds);
    }

    public static ReactionFilter all() {
        return new ReactionFilter(null, null, null, null);
    }
}
